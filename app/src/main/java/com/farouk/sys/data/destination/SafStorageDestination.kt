package com.farouk.sys.data.destination

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class SafStorageDestination @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: BackupPreferencesDataStore,
    override val type: DestinationType
) : BackupDestination {

    private suspend fun getConfiguredTreeUri(): Uri? {
        val p = prefs.preferences.first()
        val raw = when (type) {
            DestinationType.LOCAL_SAF -> p.safTreeUri
            DestinationType.USB_SD_SAF -> p.usbTreeUri
            DestinationType.GOOGLE_DRIVE -> null
        }
        return raw?.let(Uri::parse)
    }

    override suspend fun isConfigured(): Boolean = when (type) {
        DestinationType.LOCAL_SAF -> true // Falls back to app-private backups/ if SAF folder not picked yet
        DestinationType.USB_SD_SAF -> getConfiguredTreeUri() != null
        DestinationType.GOOGLE_DRIVE -> false
    }

    override suspend fun uploadArchive(localZip: File, fileName: String): Result<RemoteArchiveFile> =
        withContext(Dispatchers.IO) {
            runCatching {
                val treeUri = getConfiguredTreeUri()
                if (treeUri != null) {
                    val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                        ?: error("Selected SAF directory is no longer accessible")
                    val doc = rootDir.findFile(fileName)
                        ?: rootDir.createFile("application/zip", fileName)
                        ?: error("Unable to create archive in SAF folder")
                    context.contentResolver.openOutputStream(doc.uri, "wt")?.use { out ->
                        localZip.inputStream().use { it.copyTo(out) }
                    } ?: error("Cannot open SAF output stream")
                    RemoteArchiveFile(
                        id = doc.uri.toString(),
                        name = doc.name ?: fileName,
                        sizeBytes = localZip.length(),
                        modifiedEpochMs = System.currentTimeMillis(),
                        destinationType = type
                    )
                } else {
                    if (type == DestinationType.USB_SD_SAF) {
                        error("Veuillez d'abord sélectionner le dossier de la carte SD ou clé USB via SAF.")
                    }
                    val localDir = File(context.filesDir, "backups").apply { mkdirs() }
                    val target = File(localDir, fileName)
                    localZip.copyTo(target, overwrite = true)
                    RemoteArchiveFile(
                        id = Uri.fromFile(target).toString(),
                        name = target.name,
                        sizeBytes = target.length(),
                        modifiedEpochMs = target.lastModified(),
                        destinationType = type
                    )
                }
            }
        }

    override suspend fun listArchives(): Result<List<RemoteArchiveFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val treeUri = getConfiguredTreeUri()
                if (treeUri != null) {
                    val rootDir = DocumentFile.fromTreeUri(context, treeUri) ?: return@runCatching emptyList()
                    rootDir.listFiles()
                        .filter { it.isFile && (it.name?.endsWith(".zip", ignoreCase = true) == true) }
                        .sortedByDescending { it.lastModified() }
                        .map { doc ->
                            RemoteArchiveFile(
                                id = doc.uri.toString(),
                                name = doc.name ?: "backup.zip",
                                sizeBytes = doc.length(),
                                modifiedEpochMs = doc.lastModified(),
                                destinationType = type
                            )
                        }
                } else if (type == DestinationType.LOCAL_SAF) {
                    val localDir = File(context.filesDir, "backups")
                    if (!localDir.exists()) return@runCatching emptyList()
                    localDir.listFiles { f -> f.isFile && f.extension.equals("zip", ignoreCase = true) }
                        ?.sortedByDescending { it.lastModified() }
                        ?.map { file ->
                            RemoteArchiveFile(
                                id = Uri.fromFile(file).toString(),
                                name = file.name,
                                sizeBytes = file.length(),
                                modifiedEpochMs = file.lastModified(),
                                destinationType = type
                            )
                        } ?: emptyList()
                } else {
                    emptyList()
                }
            }
        }

    override suspend fun downloadArchive(remoteId: String, targetFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(remoteId)
                if (uri.scheme == "file") {
                    File(requireNotNull(uri.path)).copyTo(targetFile, overwrite = true)
                } else {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        targetFile.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Unable to read SAF archive URI: $remoteId")
                }
                targetFile
            }
        }
}
