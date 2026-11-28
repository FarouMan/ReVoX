package com.farouk.sys.data.archive

import com.farouk.sys.core.model.BackupManifest
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.spec.SecretKeySpec

interface ArchiveEntryWriter {
    fun resetModuleChecksum()
    fun finishModuleChecksum(): String
    fun writeEntry(relativePath: String, bytes: ByteArray): Long
    fun writeStreamEntry(relativePath: String, writer: (OutputStream) -> Unit): Long
}

class ZipArchiveWriter(
    outputFile: File,
    private val cryptoManager: ArchiveCryptoManager,
    private val encryptionKey: SecretKeySpec?
) : ArchiveEntryWriter, AutoCloseable {

    private val zos = ZipOutputStream(BufferedOutputStream(FileOutputStream(outputFile)))
    private val digest = MessageDigest.getInstance("SHA-256")

    override fun resetModuleChecksum() {
        digest.reset()
    }

    override fun finishModuleChecksum(): String =
        digest.digest().joinToString("") { "%02x".format(it) }

    override fun writeEntry(relativePath: String, bytes: ByteArray): Long {
        digest.update(bytes)
        val actualPath = if (encryptionKey != null) "$relativePath.enc" else relativePath
        zos.putNextEntry(ZipEntry(actualPath))
        val payload = if (encryptionKey != null) cryptoManager.encryptBytes(bytes, encryptionKey) else bytes
        zos.write(payload)
        zos.closeEntry()
        return payload.size.toLong()
    }

    override fun writeStreamEntry(relativePath: String, writer: (OutputStream) -> Unit): Long {
        val actualPath = if (encryptionKey != null) "$relativePath.enc" else relativePath
        zos.putNextEntry(ZipEntry(actualPath))
        val countingOut = CountingOutputStream(zos)
        if (encryptionKey != null) {
            val encOut = cryptoManager.wrapEncryptStream(countingOut, encryptionKey)
            writer(DigestOutputStream(encOut, digest))
            encOut.flush()
            // Do NOT close ZipOutputStream via CipherOutputStream.close(); finish cipher cleanly:
            encOut.close()
        } else {
            val digestOut = DigestOutputStream(countingOut, digest)
            writer(digestOut)
            digestOut.flush()
        }
        zos.closeEntry()
        return countingOut.bytesWritten
    }

    fun writeManifest(manifest: BackupManifest, json: Json) {
        val raw = json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(Charsets.UTF_8)
        zos.putNextEntry(ZipEntry("manifest.json"))
        zos.write(raw)
        zos.closeEntry()
    }

    override fun close() {
        zos.close()
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()
        override fun close() { /* Keep ZipOutputStream open across entries */ }
    }

    private class DigestOutputStream(
        private val delegate: OutputStream,
        private val md: MessageDigest
    ) : OutputStream() {
        override fun write(b: Int) {
            md.update(b.toByte())
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            md.update(b, off, len)
            delegate.write(b, off, len)
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}

class ZipArchiveReader(
    archiveFile: File,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : AutoCloseable {

    private val zipFile = ZipFile(archiveFile)

    fun readManifest(): BackupManifest {
        val entry = zipFile.getEntry("manifest.json")
            ?: error("Archive invalid: manifest.json missing")
        val text = zipFile.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
        return json.decodeFromString(BackupManifest.serializer(), text)
    }

    fun readEntryBytes(relativePath: String, key: SecretKeySpec?): ByteArray {
        val target = if (key != null) "$relativePath.enc" else relativePath
        val entry = zipFile.getEntry(target)
            ?: zipFile.getEntry(relativePath)
            ?: error("Archive entry not found: $relativePath")
        val raw = zipFile.getInputStream(entry).readBytes()
        return if (key != null && entry.name.endsWith(".enc")) {
            cryptoManager.decryptBytes(raw, key)
        } else {
            raw
        }
    }

    fun openEntryStream(relativePath: String, key: SecretKeySpec?): InputStream {
        val target = if (key != null) "$relativePath.enc" else relativePath
        val entry = zipFile.getEntry(target)
            ?: zipFile.getEntry(relativePath)
            ?: error("Archive entry not found: $relativePath")
        val stream = BufferedInputStream(zipFile.getInputStream(entry))
        return if (key != null && entry.name.endsWith(".enc")) {
            cryptoManager.wrapDecryptStream(stream, key)
        } else {
            stream
        }
    }

    override fun close() {
        zipFile.close()
    }
}
