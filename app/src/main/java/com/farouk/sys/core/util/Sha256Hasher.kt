package com.farouk.sys.core.util

import java.io.InputStream
import java.security.MessageDigest

object Sha256Hasher {
    fun hashBytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun hashStream(inputStream: InputStream): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
            total += read
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return hex to total
    }
}
