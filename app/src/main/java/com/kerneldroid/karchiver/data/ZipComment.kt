package com.kerneldroid.karchiver.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Reads and rewrites the *archive-global* ZIP comment — the free text stored at
 * the end of the archive in the End Of Central Directory record (`PK\x05\x06`),
 * which is what WinRAR / ZArchiver display and edit.
 *
 * The central directory is never touched: rewriting means truncating the file
 * at the EOCD and appending a new EOCD with the new comment, so entry offsets
 * stay valid. Works for ZIP64 archives too (the ZIP64 locator points at the
 * *ZIP64* EOCD, which lives before the regular EOCD).
 *
 * Never expose this for signed packages (.apk/.jar/.aar): editing their tail
 * invalidates the signature. Write support is limited to plain .zip/.cbz.
 */
object ZipComment {

    private val EOCD = byteArrayOf(0x50, 0x4B, 0x05, 0x06) // "PK\x05\x06"
    private const val MIN_EOCD = 22
    private const val MAX_COMMENT = 65535
    private const val SCAN_WINDOW = MAX_COMMENT + MIN_EOCD

    /** Extensions whose comment is safe to edit (unsigned containers). */
    fun isEditable(ext: String): Boolean = ext.lowercase() in setOf("zip", "cbz")

    /** The global comment, or null when the archive carries none. */
    suspend fun read(file: File): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            locateEocd(file)?.let { (_, record) ->
                record.copyOfRange(MIN_EOCD, record.size).decodeToString().takeIf { it.isNotBlank() }
            }
        }
    }

    /** Replaces the comment; empty text removes it. */
    suspend fun write(file: File, comment: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = comment.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_COMMENT) throw IOException("comment_too_long")
            RandomAccessFile(file, "rw").use { raf ->
                val eocd = locateEocdIn(raf) ?: throw IOException("not_zip")
                val eocdAbs = eocd.first
                val head = eocd.second // full EOCD (header + old comment) as found
                raf.seek(eocdAbs)
                // Header: signature+disks+entry counts+cd size/offset = first 20 bytes;
                // byte 20..21 = comment length; then comment bytes.
                val newEocd = ByteArray(MIN_EOCD + bytes.size)
                System.arraycopy(head, 0, newEocd, 0, 20)
                newEocd[20] = (bytes.size and 0xFF).toByte()
                newEocd[21] = ((bytes.size shr 8) and 0xFF).toByte()
                System.arraycopy(bytes, 0, newEocd, MIN_EOCD, bytes.size)
                raf.write(newEocd)
                raf.setLength(eocdAbs + newEocd.size)
                raf.fd.sync()
            }
        }
    }

    /** @return (absolute offset of the EOCD record, the record bytes incl. old comment) */
    private fun locateEocd(file: File): Pair<Long, ByteArray>? =
        RandomAccessFile(file, "r").use { raf -> locateEocdIn(raf) }

    private fun locateEocdIn(raf: RandomAccessFile): Pair<Long, ByteArray>? {
        val len = raf.length()
        if (len < MIN_EOCD) return null
        val tailSize = minOf(len, SCAN_WINDOW.toLong()).toInt()
        raf.seek(len - tailSize)
        val buf = ByteArray(tailSize)
        raf.readFully(buf)
        for (i in buf.size - MIN_EOCD downTo 0) {
            if (buf[i] == EOCD[0] && buf[i + 1] == EOCD[1] && buf[i + 2] == EOCD[2] && buf[i + 3] == EOCD[3]) {
                val commentLen = le16(buf, i + 20)
                if (i + MIN_EOCD + commentLen <= buf.size) {
                    val record = buf.copyOfRange(i, i + MIN_EOCD + commentLen)
                    val comment = buf.copyOfRange(i + MIN_EOCD, i + MIN_EOCD + commentLen)
                    return (len - tailSize + i) to record
                }
            }
        }
        return null
    }

    private fun le16(buf: ByteArray, at: Int): Int =
        (buf[at].toInt() and 0xFF) or ((buf[at + 1].toInt() and 0xFF) shl 8)
}
