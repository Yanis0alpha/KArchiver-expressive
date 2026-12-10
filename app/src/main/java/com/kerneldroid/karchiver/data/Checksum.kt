package com.kerneldroid.karchiver.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class ChecksumResult(
    val md5: String,
    val sha1: String,
    val sha256: String,
    val bytes: Long
)

object Checksum {
    /**
     * One streaming pass over the file feeding three digests at once.
     * IO-bound; report progress via [onProgress] (bytes read, total bytes).
     */
    suspend fun compute(file: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): ChecksumResult =
        withContext(Dispatchers.IO) {
            val md5 = MessageDigest.getInstance("MD5")
            val sha1 = MessageDigest.getInstance("SHA-1")
            val sha256 = MessageDigest.getInstance("SHA-256")
            val total = file.length()
            var read = 0L
            var lastReport = -1L
            val buffer = ByteArray(64 * 1024)
            file.inputStream().buffered().use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    md5.update(buffer, 0, n)
                    sha1.update(buffer, 0, n)
                    sha256.update(buffer, 0, n)
                    read += n
                    if (read - lastReport >= 512 * 1024 || read == total) {
                        lastReport = read
                        onProgress(read, total)
                    }
                }
            }
            ChecksumResult(md5.hex(), sha1.hex(), sha256.hex(), total)
        }

    private fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }
}
