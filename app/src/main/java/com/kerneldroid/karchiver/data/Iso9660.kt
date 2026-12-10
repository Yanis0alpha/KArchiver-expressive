package com.kerneldroid.karchiver.data

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Minimal read-only ISO 9660 (ECMA-119) reader used for images the native engine cannot
 * touch — listing and copying entries without extracting, like a file manager browsing
 * an ISO instead of mounting it.
 *
 * Scope: plain ISO 9660 with 512/1024/2048/4096 logical blocks. Names come from the
 * primary volume descriptor (Joliet/SVD are not preferred), file version suffixes are
 * stripped. UDF-only images without a primary volume descriptor fail with a clear
 * "unsupported" error instead of garbage rows. Directory cycles in corrupt images are
 * bounded by a visited-extent set.
 */
internal object Iso9660 {

    private const val MAX_ENTRIES = 200_000
    private const val MAX_DIRS = 100_000
    private const val MAX_DIR_BYTES = 64L * 1024 * 1024
    private val SECTOR_SIZES = longArrayOf(2048, 1024, 4096, 512)

    data class IsoEntry(
        val path: String,
        val size: Long,
        val isDir: Boolean,
        val lba: Long,
        val extAttrBlocks: Long,
        val dataLength: Long,
        val modified: Long
    )

    private data class Pvd(val lbs: Long, val rootLba: Long, val rootDataLength: Long, val rootExtAttr: Long)

    /** Flat listing plus extents, for the writer's read-back verification pass. */
    internal fun inspect(file: File): Pair<Long, List<IsoEntry>> = walk(file)

    /** Flat listing of the whole image; directories carry a trailing '/'. */
    fun list(file: File): PreviewListing {
        val (_, entries) = walk(file)
        val mapped = entries.map { e ->
            PreviewEntry(
                name = if (e.isDir) e.path.trimEnd('/') + "/" else e.path,
                size = if (e.isDir) 0L else e.size,
                isDir = e.isDir,
                encrypted = false,
                modified = e.modified,
                mode = 0
            )
        }
        return PreviewListing(mapped, encrypted = false)
    }

    /** Copies [names] (full '/'-separated paths) out of the image into [destDir]. */
    fun extract(file: File, destDir: File, names: List<String>?) {
        val (lbs, entries) = walk(file)
        val byPath = HashMap<String, IsoEntry>(entries.size)
        for (e in entries) byPath[e.path.trimEnd('/')] = e
        RandomAccessFile(file, "r").use { raf ->
            val wanted = names ?: entries.map { it.path }
            for (raw in wanted) {
                val trimmed = raw.trim().trimStart('/')
                if (trimmed.isEmpty()) continue
                if (trimmed.split("/").any { it == ".." }) error("Invalid entry path")
                val key = trimmed.trimEnd('/')
                val entry = byPath[key] ?: error("Entry not found: $trimmed")
                val dest = File(destDir, key)
                if (entry.isDir) {
                    dest.mkdirs()
                    continue
                }
                dest.parentFile?.mkdirs()
                copyRange(raf, (entry.lba + entry.extAttrBlocks) * lbs, entry.dataLength, dest)
            }
        }
    }

    private fun walk(file: File): Pair<Long, List<IsoEntry>> {
        RandomAccessFile(file, "r").use { raf ->
            val pvd = readPvd(raf)
            val out = ArrayList<IsoEntry>()
            val visitedExtents = HashSet<Long>()
            var dirs = 0
            val queue = ArrayDeque<IsoEntry>()
            queue.add(IsoEntry("", 0, true, pvd.rootLba, pvd.rootExtAttr, pvd.rootDataLength, 0))
            while (queue.isNotEmpty()) {
                val ref = queue.removeFirst()
                if (!visitedExtents.add(ref.lba)) continue
                if (++dirs > MAX_DIRS) {
                    throw IllegalStateException("unsupported format: too many directories in image")
                }
                val before = out.size
                readDirectory(raf, pvd.lbs, ref.lba, ref.dataLength, ref.extAttrBlocks, ref.path, out)
                for (i in before until out.size) {
                    val e = out[i]
                    if (e.isDir) queue.add(e)
                }
            }
            return pvd.lbs to out
        }
    }

    private fun readDirectory(
        raf: RandomAccessFile,
        lbs: Long,
        extentLba: Long,
        dataLength: Long,
        extAttrBlocks: Long,
        prefix: String,
        out: MutableList<IsoEntry>
    ) {
        if (dataLength <= 0 || dataLength > MAX_DIR_BYTES) return
        raf.seek((extentLba + extAttrBlocks) * lbs)
        val buf = ByteArray(dataLength.toInt())
        raf.readFully(buf)
        var pos = 0
        while (pos < buf.size) {
            val len = buf[pos].toInt() and 0xFF
            if (len == 0) {
                val next = ((pos.toLong() / lbs) + 1) * lbs
                pos = if (next > pos) next.toInt() else buf.size
                continue
            }
            if (len < 33 || pos + len > buf.size) break
            val flags = buf[pos + 25].toInt() and 0xFF
            val isDir = (flags and 0x02) != 0
            val extAttr = (buf[pos + 1].toInt() and 0xFF).toLong()
            val lba = le32(buf, pos + 2)
            val entryDataLength = le32(buf, pos + 10)
            val modified = modifiedMillis(buf, pos + 18)
            val idLen = buf[pos + 32].toInt() and 0xFF
            val idStart = pos + 33
            if (idStart + idLen > buf.size) break
            val idBytes = buf.copyOfRange(idStart, idStart + idLen)
            val isDot = idBytes.size == 1 && (idBytes[0].toInt() == 0 || idBytes[0].toInt() == 1)
            if (!isDot) {
                var name = String(idBytes, Charsets.ISO_8859_1)
                if (!isDir) {
                    val semi = name.lastIndexOf(';')
                    if (semi >= 0) name = name.substring(0, semi)
                    name = name.trimEnd('.')
                }
                if (name.isNotEmpty()) {
                    val path = prefix + name + if (isDir) "/" else ""
                    if (out.size >= MAX_ENTRIES) {
                        throw IllegalStateException("unsupported format: too many entries in image (>$MAX_ENTRIES)")
                    }
                    out += IsoEntry(path, entryDataLength, isDir, lba, extAttr, entryDataLength, modified)
                }
            }
            pos += len
        }
    }

    private fun readPvd(raf: RandomAccessFile): Pvd {
        for (bs in SECTOR_SIZES) {
            val base = 16 * bs
            val head = ByteArray(7)
            raf.seek(base)
            if (raf.read(head) < 7) continue
            if (head[0].toInt() != 1 || String(head, 1, 5, Charsets.US_ASCII) != "CD001") continue
            val pvd = ByteArray(512)
            raf.seek(base)
            raf.readFully(pvd)
            // Logical block size: 16-bit both-endian at BP 129 (ECMA-119 8.4.12)
            val lbs = (pvd[128].toLong() and 0xFF) or ((pvd[129].toLong() and 0xFF) shl 8)
            if (lbs != 512L && lbs != 1024L && lbs != 2048L && lbs != 4096L) {
                throw IllegalStateException("unsupported format: logical block size $lbs")
            }
            // Root directory record at BP 157 (ECMA-119 8.4.16), follows the two
            // location fields and the optional path-table locations.
            val rootRecord = 156
            val rootLba = le32(pvd, rootRecord + 2)
            val rootDataLength = le32(pvd, rootRecord + 10)
            val rootExtAttr = (pvd[rootRecord + 1].toInt() and 0xFF).toLong()
            return Pvd(lbs, rootLba, rootDataLength, rootExtAttr)
        }
        throw IllegalStateException("unsupported format: no ISO 9660 primary volume descriptor (UDF-only images are not supported)")
    }

    private fun le32(buf: ByteArray, offset: Int): Long =
        (buf[offset].toLong() and 0xFF) or
            ((buf[offset + 1].toLong() and 0xFF) shl 8) or
            ((buf[offset + 2].toLong() and 0xFF) shl 16) or
            ((buf[offset + 3].toLong() and 0xFF) shl 24)

    private fun modifiedMillis(buf: ByteArray, offset: Int): Long {
        val year = (buf[offset].toInt() and 0xFF) + 1900
        val month = buf[offset + 1].toInt() and 0xFF
        val day = buf[offset + 2].toInt() and 0xFF
        val hour = buf[offset + 3].toInt() and 0xFF
        val minute = buf[offset + 4].toInt() and 0xFF
        val second = buf[offset + 5].toInt() and 0xFF
        val gmtOffset15 = buf[offset + 6].toInt() // signed, 15-minute units
        if (month !in 1..12 || day !in 1..31 || hour > 23 || minute > 59 || second > 59) return 0L
        return try {
            LocalDateTime.of(year, month, day, hour, minute, second)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli() - gmtOffset15.toLong() * 15L * 60L * 1000L
        } catch (_: Exception) {
            0L
        }
    }

    private fun copyRange(raf: RandomAccessFile, start: Long, length: Long, dest: File) {
        FileOutputStream(dest).use { out ->
            raf.seek(start)
            var remaining = length
            val buf = ByteArray(64 * 1024)
            while (remaining > 0) {
                val n = raf.read(buf, 0, remaining.coerceAtMost(buf.size.toLong()).toInt())
                if (n <= 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
        }
    }
}
