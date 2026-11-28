package com.farouk.sys.data.destination

import com.farouk.sys.core.model.DestinationType
import java.io.File

data class RemoteArchiveFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedEpochMs: Long,
    val destinationType: DestinationType
)

interface BackupDestination {
    val type: DestinationType
    suspend fun isConfigured(): Boolean
    suspend fun uploadArchive(localZip: File, fileName: String): Result<RemoteArchiveFile>
    suspend fun listArchives(): Result<List<RemoteArchiveFile>>
    suspend fun downloadArchive(remoteId: String, targetFile: File): Result<File>
}
