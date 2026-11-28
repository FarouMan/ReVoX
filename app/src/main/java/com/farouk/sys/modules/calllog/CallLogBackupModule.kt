package com.farouk.sys.modules.calllog

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.contract.ExportContext
import com.farouk.sys.core.contract.RestoreContext
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleExportResult
import com.farouk.sys.core.model.ModuleProgress
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.local.db.RestoreCheckpointEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CallLogRecord(
    val number: String,
    val cachedName: String? = null,
    val type: Int,
    val dateEpochMs: Long,
    val durationSec: Long,
    val presentation: Int = CallLog.Calls.PRESENTATION_ALLOWED
)

@Singleton
class CallLogBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.CALL_LOG

    override val requiredRuntimePermissions: List<String> = listOf(
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG
    )

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val missing = privilegeDetector.hasPermissions(requiredRuntimePermissions)
        val rootActive = priv.effectiveMode == PrivilegeMode.ROOT_SU
        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = if (rootActive) emptyList() else missing,
            specialAccessMissing = emptyList(),
            canBackup = rootActive || Manifest.permission.READ_CALL_LOG !in missing,
            canRestore = rootActive || Manifest.permission.WRITE_CALL_LOG !in missing,
            rootEnhancements = listOf("Octroi automatique READ/WRITE_CALL_LOG via `su`"),
            limitations = listOf(
                "Google Play : READ_CALL_LOG / WRITE_CALL_LOG exigent le formulaire de déclaration (hors distribution sideload/root)."
            )
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = withContext(Dispatchers.IO) {
        if (privilegeDetector.hasPermissions(listOf(Manifest.permission.READ_CALL_LOG)).isNotEmpty()) return@withContext 0L
        var count = 0
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID), null, null, null)?.use {
            count = it.count
        }
        count * 256L
    }

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }
        val records = queryCallLogs(context.appContext) { idx, total, number ->
            onProgress(ModuleProgress(type, idx, total, idx * 256L, number))
        }

        context.writer.resetModuleChecksum()
        val jsonPath = "${type.folderName}/call_log.json"
        val csvPath = "${type.folderName}/call_log.csv"

        val jsonBytes = json.encodeToString(ListSerializer(CallLogRecord.serializer()), records)
            .toByteArray(Charsets.UTF_8)
        val csvBytes = encodeCsv(records).toByteArray(Charsets.UTF_8)

        val bytes1 = context.writer.writeEntry(jsonPath, jsonBytes)
        val bytes2 = context.writer.writeEntry(csvPath, csvBytes)
        val checksum = context.writer.finishModuleChecksum()

        ModuleExportResult(type, records.size, bytes1 + bytes2, listOf(jsonPath, csvPath), checksum)
    }

    override suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }
        val key = context.manifest.encryption.let { enc ->
            if (enc.enabled && context.password != null) cryptoManager.unlockSession(context.password, enc) else null
        }

        val raw = context.reader.readEntryBytes("${type.folderName}/call_log.json", key)
        val records = json.decodeFromString(ListSerializer(CallLogRecord.serializer()), raw.decodeToString())

        val existingKeys = queryCallLogs(context.appContext) { _, _, _ -> }
            .map { "${it.number}|${it.dateEpochMs}|${it.type}" }
            .toHashSet()

        var startIdx = 0
        if (context.resumeFromKey != null) {
            val found = records.indexOfFirst { "${it.number}|${it.dateEpochMs}" == context.resumeFromKey }
            if (found >= 0) startIdx = found + 1
        }

        var restored = 0
        var skipped = 0
        var failed = 0
        val resolver = context.appContext.contentResolver

        for (i in startIdx until records.size) {
            if (context.isCancelled()) break
            val rec = records[i]
            onProgress(ModuleProgress(type, i + 1, records.size, 0L, rec.cachedName ?: rec.number))

            val keyStr = "${rec.number}|${rec.dateEpochMs}|${rec.type}"
            if (keyStr in existingKeys && context.strategy == RestoreConflictStrategy.SKIP_DUPLICATES) {
                skipped++
            } else {
                val ok = runCatching {
                    val cv = ContentValues().apply {
                        put(CallLog.Calls.NUMBER, rec.number)
                        put(CallLog.Calls.CACHED_NAME, rec.cachedName)
                        put(CallLog.Calls.TYPE, rec.type)
                        put(CallLog.Calls.DATE, rec.dateEpochMs)
                        put(CallLog.Calls.DURATION, rec.durationSec)
                        put(CallLog.Calls.NUMBER_PRESENTATION, rec.presentation)
                        put(CallLog.Calls.NEW, 0)
                    }
                    resolver.insert(CallLog.Calls.CONTENT_URI, cv) != null
                }.getOrDefault(false)
                if (ok) restored++ else failed++
            }

            if ((i + 1) % 25 == 0 || i == records.lastIndex) {
                context.dao.upsertRestoreCheckpoint(
                    RestoreCheckpointEntity(
                        backupId = context.backupId,
                        moduleType = type,
                        lastProcessedKey = "${rec.number}|${rec.dateEpochMs}",
                        processedCount = i + 1,
                        totalCount = records.size,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }

        if (!context.isCancelled() && failed == 0) {
            context.dao.clearRestoreCheckpoint(context.backupId, type)
        }
        ModuleRestoreResult(type, restored, skipped, failed)
    }

    private suspend fun queryCallLogs(
        appContext: Context,
        onItem: suspend (Int, Int, String) -> Unit
    ): List<CallLogRecord> {
        val out = mutableListOf<CallLogRecord>()
        val projection = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION
        )
        appContext.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { c ->
            val total = c.count
            var idx = 0
            while (c.moveToNext()) {
                idx++
                val num = c.getString(0) ?: ""
                val name = c.getString(1)
                onItem(idx, total, name ?: num)
                out += CallLogRecord(
                    number = num,
                    cachedName = name,
                    type = c.getInt(2),
                    dateEpochMs = c.getLong(3),
                    durationSec = c.getLong(4),
                    presentation = c.getInt(5)
                )
            }
        }
        return out
    }

    private fun encodeCsv(records: List<CallLogRecord>): String = buildString {
        appendLine("number,cachedName,type,dateEpochMs,durationSec")
        for (r in records) {
            val safeNum = r.number.replace("\"", "\"\"")
            val safeName = (r.cachedName ?: "").replace("\"", "\"\"")
            appendLine("\"$safeNum\",\"$safeName\",${r.type},${r.dateEpochMs},${r.durationSec}")
        }
    }
}
