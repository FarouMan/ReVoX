package com.farouk.sys.core.root

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

@Singleton
class RootShellExecutor @Inject constructor() {

    private val commonSuPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/vendor/bin/su",
        "/su/bin/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/magisk/magisk"
    )

    fun hasSuBinary(): Boolean = commonSuPaths.any { File(it).exists() } || findSuInPath()

    private fun findSuInPath(): Boolean {
        val path = System.getenv("PATH") ?: return false
        return path.split(':').any { dir -> File(dir, "su").canExecute() }
    }

    suspend fun isRootGranted(): Boolean = withContext(Dispatchers.IO) {
        val res = execRoot("id -u", timeoutMs = 4_000L)
        res.isSuccess && res.stdout.trim() == "0"
    }

    suspend fun execRoot(command: String, timeoutMs: Long = 60_000L): ShellResult =
        withContext(Dispatchers.IO) {
            val result = withTimeoutOrNull(timeoutMs) {
                runCatching {
                    val process = ProcessBuilder("su", "-c", command).start()
                    val stdout = process.inputStream.bufferedReader().readText()
                    val stderr = process.errorStream.bufferedReader().readText()
                    val code = process.waitFor()
                    ShellResult(code, stdout.trim(), stderr.trim())
                }.getOrElse { err ->
                    ShellResult(-1, "", err.message ?: "su execution failed")
                }
            }
            result ?: ShellResult(-2, "", "Root command timed out after ${timeoutMs}ms")
        }

    suspend fun grantPermission(packageName: String, permission: String): Boolean {
        val res = execRoot("pm grant ${quote(packageName)} ${quote(permission)}")
        return res.isSuccess
    }

    suspend fun grantAllModulePermissions(packageName: String, permissions: List<String>): Map<String, Boolean> {
        val results = mutableMapOf<String, Boolean>()
        for (perm in permissions) {
            results[perm] = grantPermission(packageName, perm)
        }
        return results
    }

    fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"
}
