package com.farouk.sys.modules.sms

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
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
data class SmsRecord(
    val address: String,
    val body: String,
    val dateEpochMs: Long,
    val dateSentEpochMs: Long,
    val type: Int,
    val read: Int,
    val seen: Int
)

@Singleton
class SmsBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.SMS
    override val requiredRuntimePermissions: List<String> = listOf(Manifest.permission.READ_SMS)

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val missing = privilegeDetector.hasPermissions(requiredRuntimePermissions)
        val rootActive = priv.effectiveMode == PrivilegeMode.ROOT_SU
        val specialMissing = if (!rootActive && !priv.isDefaultSmsApp) listOf("ROLE_SMS (App SMS par défaut pour restaurer)") else emptyList()

        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = if (rootActive) emptyList() else missing,
            specialAccessMissing = specialMissing,
            canBackup = rootActive || missing.isEmpty(),
            canRestore = rootActive || priv.isDefaultSmsApp,
            rootEnhancements = listOf(
                "Attribution automatique temporaire du rôle SMS / écriture via `su` sans dialogue utilisateur"
            ),
            limitations = listOf(
                "Google Play : READ_SMS est soumis au formulaire de déclaration.",
                "Sans root, la restauration exige que Backup6 soit temporairement l'application SMS par défaut."
            )
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = withContext(Dispatchers.IO) {
        if (privilegeDetector.hasPermissions(requiredRuntimePermissions).isNotEmpty()) return@withContext 0L
        var count = 0
        context.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, null)?.use {
            count = it.count
        }
        count * 512L
    }

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }
        val records = querySms(context.appContext) { idx, total, addr ->
            onProgress(ModuleProgress(type, idx, total, idx * 512L, addr))
        }

        context.writer.resetModuleChecksum()
        val jsonPath = "${type.folderName}/sms.json"
        val xmlPath = "${type.folderName}/sms.xml"

        val jsonBytes = json.encodeToString(ListSerializer(SmsRecord.serializer()), records)
            .toByteArray(Charsets.UTF_8)
        val xmlBytes = encodeXml(records).toByteArray(Charsets.UTF_8)

        val b1 = context.writer.writeEntry(jsonPath, jsonBytes)
        val b2 = context.writer.writeEntry(xmlPath, xmlBytes)
        val checksum = context.writer.finishModuleChecksum()

        ModuleExportResult(type, records.size, b1 + b2, listOf(jsonPath, xmlPath), checksum)
    }

    override suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult = withContext(Dispatchers.IO) {
        val key = context.manifest.encryption.let { enc ->
            if (enc.enabled && context.password != null) cryptoManager.unlockSession(context.password, enc) else null
        }

        val priv = privilegeDetector.detect()
        var tempRoleSwitched = false
        var previousSmsPackage: String? = null

        if (!priv.isDefaultSmsApp) {
            if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
                previousSmsPackage = Telephony.Sms.getDefaultSmsPackage(context.appContext)
                val qPkg = context.rootShell.quote(context.appContext.packageName)
                val roleRes = context.rootShell.execRoot("cmd role add-role-holder android.app.role.SMS $qPkg")
                tempRoleSwitched = roleRes.isSuccess
            } else {
                return@withContext ModuleRestoreResult(
                    type,
                    0,
                    0,
                    0,
                    listOf("Restauration SMS impossible : définissez Backup6 comme application SMS par défaut (ou activez le mode Root).")
                )
            }
        }

        try {
            val raw = context.reader.readEntryBytes("${type.folderName}/sms.json", key)
            val records = json.decodeFromString(ListSerializer(SmsRecord.serializer()), raw.decodeToString())
            val existingKeys = querySms(context.appContext) { _, _, _ -> }
                .map { "${it.address}|${it.dateEpochMs}|${it.type}" }
                .toHashSet()

            var startIdx = 0
            if (context.resumeFromKey != null) {
                val idx = records.indexOfFirst { "${it.address}|${it.dateEpochMs}" == context.resumeFromKey }
                if (idx >= 0) startIdx = idx + 1
            }

            var restored = 0
            var skipped = 0
            var failed = 0
            val resolver = context.appContext.contentResolver

            for (i in startIdx until records.size) {
                if (context.isCancelled()) break
                val sms = records[i]
                onProgress(ModuleProgress(type, i + 1, records.size, 0L, sms.address))

                val dupKey = "${sms.address}|${sms.dateEpochMs}|${sms.type}"
                if (dupKey in existingKeys && context.strategy == RestoreConflictStrategy.SKIP_DUPLICATES) {
                    skipped++
                } else {
                    val ok = runCatching {
                        val cv = ContentValues().apply {
                            put(Telephony.Sms.ADDRESS, sms.address)
                            put(Telephony.Sms.BODY, sms.body)
                            put(Telephony.Sms.DATE, sms.dateEpochMs)
                            put(Telephony.Sms.DATE_SENT, sms.dateSentEpochMs)
                            put(Telephony.Sms.TYPE, sms.type)
                            put(Telephony.Sms.READ, sms.read)
                            put(Telephony.Sms.SEEN, sms.seen)
                        }
                        resolver.insert(Telephony.Sms.CONTENT_URI, cv) != null
                    }.getOrDefault(false)
                    if (ok) restored++ else failed++
                }

                if ((i + 1) % 30 == 0 || i == records.lastIndex) {
                    context.dao.upsertRestoreCheckpoint(
                        RestoreCheckpointEntity(
                            backupId = context.backupId,
                            moduleType = type,
                            lastProcessedKey = "${sms.address}|${sms.dateEpochMs}",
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
        } finally {
            if (tempRoleSwitched && !previousSmsPackage.isNullOrBlank()) {
                val qPrev = context.rootShell.quote(previousSmsPackage)
                context.rootShell.execRoot("cmd role add-role-holder android.app.role.SMS $qPrev")
            }
        }
    }

    private suspend fun querySms(
        appContext: Context,
        onItem: suspend (Int, Int, String) -> Unit
    ): List<SmsRecord> {
        val out = mutableListOf<SmsRecord>()
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.SEEN
        )
        appContext.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )?.use { c ->
            val total = c.count
            var idx = 0
            while (c.moveToNext()) {
                idx++
                val addr = c.getString(0) ?: ""
                onItem(idx, total, addr)
                out += SmsRecord(
                    address = addr,
                    body = c.getString(1) ?: "",
                    dateEpochMs = c.getLong(2),
                    dateSentEpochMs = c.getLong(3),
                    type = c.getInt(4),
                    read = c.getInt(5),
                    seen = c.getInt(6)
                )
            }
        }
        return out
    }

    private fun encodeXml(records: List<SmsRecord>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<smses count="${records.size}">""")
        for (s in records) {
            append("""  <sms address="${xmlEsc(s.address)}" date="${s.dateEpochMs}" date_sent="${s.dateSentEpochMs}" """)
            appendLine("""type="${s.type}" read="${s.read}" seen="${s.seen}" body="${xmlEsc(s.body)}" />""")
        }
        appendLine("</smses>")
    }

    private fun xmlEsc(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
