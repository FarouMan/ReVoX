package com.farouk.sys.data.destination

import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GoogleDriveDestination @Inject constructor(
    private val prefs: BackupPreferencesDataStore,
    private val okHttpClient: OkHttpClient,
    private val json: Json
) : BackupDestination {

    override val type: DestinationType = DestinationType.GOOGLE_DRIVE

    override suspend fun isConfigured(): Boolean =
        !prefs.preferences.first().driveAccessToken.isNullOrBlank()

    override suspend fun uploadArchive(localZip: File, fileName: String): Result<RemoteArchiveFile> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = prefs.preferences.first().driveAccessToken
                    ?.takeIf { it.isNotBlank() }
                    ?: error("Google Drive non connecté : configurez le jeton OAuth Drive dans Réglages.")

                val metadataJson = """{"name":"$fileName","mimeType":"application/zip"}"""
                val body = MultipartBody.Builder()
                    .setType("multipart/related".toMediaType())
                    .addPart(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .addPart(localZip.asRequestBody("application/zip".toMediaType()))
                    .build()

                val request = Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,size,modifiedTime")
                    .header("Authorization", "Bearer $token")
                    .post(body)
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("Google Drive upload HTTP ${resp.code}: $raw")
                    }
                    val parsed = json.decodeFromString(DriveFileDto.serializer(), raw)
                    RemoteArchiveFile(
                        id = parsed.id,
                        name = parsed.name,
                        sizeBytes = parsed.size?.toLongOrNull() ?: localZip.length(),
                        modifiedEpochMs = System.currentTimeMillis(),
                        destinationType = DestinationType.GOOGLE_DRIVE
                    )
                }
            }
        }

    override suspend fun listArchives(): Result<List<RemoteArchiveFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = prefs.preferences.first().driveAccessToken
                    ?.takeIf { it.isNotBlank() }
                    ?: return@runCatching emptyList()

                val query = "name contains 'backup6_' and mimeType='application/zip' and trashed=false"
                val url = "https://www.googleapis.com/drive/v3/files?q=${java.net.URLEncoder.encode(query, "UTF-8")}" +
                    "&orderBy=modifiedTime desc&fields=files(id,name,size,modifiedTime)"
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("Google Drive list HTTP ${resp.code}: $raw")
                    val list = json.decodeFromString(DriveFileListDto.serializer(), raw)
                    list.files.map { f ->
                        RemoteArchiveFile(
                            id = f.id,
                            name = f.name,
                            sizeBytes = f.size?.toLongOrNull() ?: 0L,
                            modifiedEpochMs = System.currentTimeMillis(),
                            destinationType = DestinationType.GOOGLE_DRIVE
                        )
                    }
                }
            }
        }

    override suspend fun downloadArchive(remoteId: String, targetFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = prefs.preferences.first().driveAccessToken
                    ?.takeIf { it.isNotBlank() }
                    ?: error("Google Drive OAuth token missing")
                val request = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$remoteId?alt=media")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) error("Google Drive download HTTP ${resp.code}")
                    resp.body?.byteStream()?.use { input ->
                        targetFile.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Empty Google Drive response body")
                }
                targetFile
            }
        }

    @Serializable
    private data class DriveFileDto(
        val id: String,
        val name: String,
        val size: String? = null,
        val modifiedTime: String? = null
    )

    @Serializable
    private data class DriveFileListDto(
        val files: List<DriveFileDto> = emptyList()
    )
}
