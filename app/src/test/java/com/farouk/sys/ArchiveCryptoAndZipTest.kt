package com.farouk.sys

import com.farouk.sys.core.model.BackupManifest
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DeviceMetadata
import com.farouk.sys.core.model.ModuleManifestEntry
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.data.archive.ZipArchiveReader
import com.farouk.sys.data.archive.ZipArchiveWriter
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.crypto.AEADBadTagException

class ArchiveCryptoAndZipTest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
    private val crypto = ArchiveCryptoManager()

    @Test
    fun `encrypted zip archive round-trip succeeds with right password and fails with wrong password`() {
        val tempZip = File.createTempFile("backup6_test_", ".zip")
        try {
            val session = crypto.createSession("SuperSecret#2026".toCharArray())
            val payload = "BEGIN:VCARD\nFN:Backup6\nEND:VCARD".toByteArray(Charsets.UTF_8)

            ZipArchiveWriter(tempZip, crypto, session.secretKey).use { writer ->
                writer.resetModuleChecksum()
                val written = writer.writeEntry("contacts/contacts.vcf", payload)
                val sha = writer.finishModuleChecksum()
                val manifest = BackupManifest(
                    backupId = "b-1",
                    createdAtEpochMs = 1700000000000L,
                    device = DeviceMetadata("Google", "Pixel", "15", 35, true),
                    privilegeModeUsed = PrivilegeMode.ROOT_SU,
                    encryption = session.metadata,
                    modules = listOf(
                        ModuleManifestEntry(
                            type = BackupModuleType.CONTACTS,
                            itemCount = 1,
                            totalBytes = written,
                            entryPaths = listOf("contacts/contacts.vcf"),
                            sha256Checksum = sha
                        )
                    )
                )
                writer.writeManifest(manifest, json)
            }

            ZipArchiveReader(tempZip, crypto, json).use { reader ->
                val readManifest = reader.readManifest()
                assertTrue(readManifest.encryption.enabled)
                assertEquals(PrivilegeMode.ROOT_SU, readManifest.privilegeModeUsed)

                val key = crypto.unlockSession("SuperSecret#2026".toCharArray(), readManifest.encryption)
                val decrypted = reader.readEntryBytes("contacts/contacts.vcf", key)
                assertArrayEquals(payload, decrypted)

                assertThrows(AEADBadTagException::class.java) {
                    crypto.unlockSession("WrongPassword".toCharArray(), readManifest.encryption)
                }
            }
        } finally {
            tempZip.delete()
        }
    }
}
