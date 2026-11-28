package com.farouk.sys.modules.media

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.contract.ExportContext
import com.farouk.sys.core.contract.RestoreContext
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleExportResult
import com.farouk.sys.core.model.ModuleProgress
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.core.util.Sha256Hasher
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.local.db.MediaHashEntity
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
data class MediaIndexItem(
    val mediaStoreId: Long,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val sha256: String,
    val archiveEntryPath: String?,
    val incrementalSkipped: Boolean
)

@Singleton
class MediaBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.MEDIA

    override val requiredRuntimePermissions: List<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> listOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        else -> listOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val missing = privilegeDetector.hasPermissions(requiredRuntimePermissions)
        val rootActive = priv.effectiveMode == PrivilegeMode.ROOT_SU
        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = if (rootActive) emptyList() else missing,
            specialAccessMissing = emptyList(),
            canBackup = rootActive || missing.isEmpty(),
            canRestore = true,
            rootEnhancements = listOf(
                "Octroi automatique READ_MEDIA_IMAGES/VIDEO via `su`",
                "Préservation directe des métadonnées / dossiers .nomedia si besoin"
            ),
            limitations = listOf(
                "Android 14+ : l'accès partiel (READ_MEDIA_VISUAL_USER_SELECTED) limite aux médias sélectionnés ; accordez Tout autoriser ou Root."
            )
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = withContext(Dispatchers.IO) {
        if (privilegeDetector.hasPermissions(requiredRuntimePermissions).isNotEmpty()) return@withContext 0L
        var total = 0L
        queryMediaItems(false).forEach { total += it.sizeBytes }
        queryMediaItems(true).forEach { total += it.sizeBytes }
        total
    }

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }

        val allItems = queryMediaItems(false) + queryMediaItems(true)
        context.writer.resetModuleChecksum()
        val entryPaths = mutableListOf<String>()
        val indexItems = mutableListOf<MediaIndexItem>()
        var totalBytes = 0L
        var skippedIncremental = 0

        for ((idx, item) in allItems.withIndex()) {
            if (context.isCancelled()) break
            onProgress(ModuleProgress(type, idx + 1, allItems.size, totalBytes, item.displayName))

            val hashResult = context.appContext.contentResolver.openInputStream(item.contentUri)?.use { stream ->
                Sha256Hasher.hashStream(stream)
            } ?: continue

            val (sha256, _) = hashResult
            val cached = context.dao.getMediaHash(item.mediaStoreId)
            val unchanged = cached != null &&
                cached.sha256 == sha256 &&
                cached.sizeBytes == item.sizeBytes &&
                cached.dateModifiedSec == item.dateModifiedSec

            if (unchanged) {
                skippedIncremental++
                indexItems += MediaIndexItem(
                    mediaStoreId = item.mediaStoreId,
                    displayName = item.displayName,
                    relativePath = item.relativePath,
                    mimeType = item.mimeType,
                    isVideo = item.isVideo,
                    sizeBytes = item.sizeBytes,
                    dateModifiedSec = item.dateModifiedSec,
                    sha256 = sha256,
                    archiveEntryPath = null,
                    incrementalSkipped = true
                )
            } else {
                val entryPath = "${type.folderName}/files/${item.mediaStoreId}_${item.displayName}"
                val written = context.writer.writeStreamEntry(entryPath) { out ->
                    context.appContext.contentResolver.openInputStream(item.contentUri)?.use { input ->
                        input.copyTo(out, 16 * 1024)
                    }
                }
                totalBytes += written
                entryPaths += entryPath
                context.dao.upsertMediaHash(
                    MediaHashEntity(
                        mediaStoreId = item.mediaStoreId,
                        relativePath = item.relativePath,
                        displayName = item.displayName,
                        sizeBytes = item.sizeBytes,
                        dateModifiedSec = item.dateModifiedSec,
                        sha256 = sha256,
                        lastBackedUpRunId = context.backupId
                    )
                )
                indexItems += MediaIndexItem(
                    mediaStoreId = item.mediaStoreId,
                    displayName = item.displayName,
                    relativePath = item.relativePath,
                    mimeType = item.mimeType,
                    isVideo = item.isVideo,
                    sizeBytes = item.sizeBytes,
                    dateModifiedSec = item.dateModifiedSec,
                    sha256 = sha256,
                    archiveEntryPath = entryPath,
                    incrementalSkipped = false
                )
            }
        }

        val indexPath = "${type.folderName}/media_index.json"
        val indexBytes = json.encodeToString(ListSerializer(MediaIndexItem.serializer()), indexItems)
            .toByteArray(Charsets.UTF_8)
        totalBytes += context.writer.writeEntry(indexPath, indexBytes)
        entryPaths += indexPath
        val checksum = context.writer.finishModuleChecksum()

        val warnings = if (skippedIncremental > 0) {
            listOf("$skippedIncremental média(s) inchangés ignorés (sauvegarde incrémentale SHA-256)")
        } else emptyList()

        ModuleExportResult(
            moduleType = type,
            itemCount = indexItems.size,
            totalBytes = totalBytes,
            entryPaths = entryPaths,
            sha256Checksum = checksum,
            warnings = warnings
        )
    }

    override suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult = withContext(Dispatchers.IO) {
        val key = context.manifest.encryption.let { enc ->
            if (enc.enabled && context.password != null) cryptoManager.unlockSession(context.password, enc) else null
        }

        val indexBytes = context.reader.readEntryBytes("${type.folderName}/media_index.json", key)
        val items = json.decodeFromString(ListSerializer(MediaIndexItem.serializer()), indexBytes.decodeToString())
            .filter { it.archiveEntryPath != null }

        var startIdx = 0
        if (context.resumeFromKey != null) {
            val idx = items.indexOfFirst { it.mediaStoreId.toString() == context.resumeFromKey }
            if (idx >= 0) startIdx = idx + 1
        }

        var restored = 0
        var failed = 0
        val resolver = context.appContext.contentResolver

        for (i in startIdx until items.size) {
            if (context.isCancelled()) break
            val item = items[i]
            val path = item.archiveEntryPath ?: continue
            onProgress(ModuleProgress(type, i + 1, items.size, 0L, item.displayName))

            val ok = runCatching {
                val collection = if (item.isVideo) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, item.relativePath.ifBlank { "Pictures/Backup6" })
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val destUri = resolver.insert(collection, values) ?: error("MediaStore insert failed")
                resolver.openOutputStream(destUri)?.use { out ->
                    context.reader.openEntryStream(path, key).use { input ->
                        input.copyTo(out, 16 * 1024)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val clearPending = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(destUri, clearPending, null, null)
                }
                true
            }.getOrDefault(false)

            if (ok) restored++ else failed++
            context.dao.upsertRestoreCheckpoint(
                RestoreCheckpointEntity(
                    backupId = context.backupId,
                    moduleType = type,
                    lastProcessedKey = item.mediaStoreId.toString(),
                    processedCount = i + 1,
                    totalCount = items.size,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }

        if (!context.isCancelled() && failed == 0) {
            context.dao.clearRestoreCheckpoint(context.backupId, type)
        }

        ModuleRestoreResult(type, restored, skippedDuplicates = 0, failedCount = failed)
    }

    private data class LocalMediaItem(
        val mediaStoreId: Long,
        val contentUri: Uri,
        val displayName: String,
        val relativePath: String,
        val mimeType: String,
        val isVideo: Boolean,
        val sizeBytes: Long,
        val dateModifiedSec: Long
    )

    private fun queryMediaItems(isVideo: Boolean): List<LocalMediaItem> {
        val out = mutableListOf<LocalMediaItem>()
        val uri = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relColName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaStore.MediaColumns.DATA
        }
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            relColName,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val relCol = c.getColumnIndexOrThrow(relColName)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val modCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val size = c.getLong(sizeCol)
                if (size <= 0L) continue
                out += LocalMediaItem(
                    mediaStoreId = id,
                    contentUri = ContentUris.withAppendedId(uri, id),
                    displayName = c.getString(nameCol) ?: "media_$id",
                    relativePath = c.getString(relCol) ?: "DCIM/",
                    mimeType = c.getString(mimeCol) ?: if (isVideo) "video/mp4" else "image/jpeg",
                    isVideo = isVideo,
                    sizeBytes = size,
                    dateModifiedSec = c.getLong(modCol)
                )
            }
        }
        return out
    }
}
