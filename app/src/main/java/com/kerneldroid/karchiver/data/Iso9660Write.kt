package com.kerneldroid.karchiver.data

import kotlinx.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * ISO 9660 (ECMA-119) level 2 writer: builds an image from a folder and verifies it
 * by reading it back with [Iso9660] before reporting success. An image that fails
 * verification is deleted — a corrupt ISO is never left on disk.
 *
 * Scope: plain ISO 9660 with 2048-byte logical blocks and ASCII d-characters. File and
 * folder names are upper-cased and stripped to `A-Z 0-9 _ .` (diacritics removed,
 * anything else becomes `_`), which is the level 2 interchange rule; collisions are
 * resolved with numeric suffixes. No Joliet/UDF supplementary descriptors and no
 * Rockridge extensions — the image is deliberately the portable baseline. Level 2
 * limits apply: a file may be at most 4 GiB minus 1 byte, and the image at most
 * 2^32-1 logical blocks.
 *
 * Layout: 16 system-use sectors, primary volume descriptor, volume descriptor set
 * terminator, type L and type M path tables, directory extents in breadth-first
 * order, then file data, each extent zero-padded to 2048 bytes.
 *
 * Directory records are emitted directories-first then files, each group sorted by
 * the iso name — a superset of the collation requirement, and exactly what the
 * bundled reader (and common desktop tools) expects.
 */
internal object Iso9660Write {

    private const val SECTOR = 2048
    private const val MAX_UINT32 = 0xFFFFFFFFL
    private const val MAX_ENTRIES = 200_000
    private const val COPY_BUFFER = 256 * 1024

    class WriteException(message: String) : Exception(message)

    private class Node(
        val rel: String,
        val isDir: Boolean,
        val abs: File,
        val size: Long,
        var iso: String = "",
        val children: MutableList<Node> = mutableListOf(),
        var parent: Node? = null
    )

    /**
     * Creates [destIso] from [sourceDir] and verifies it by reading it back through
     * the ISO reader: the listing must match (paths, sizes) and every file extent
     * must compare byte-for-byte. On any failure — including cancellation — the
     * partial or corrupt image is deleted and the exception propagates.
     */
    suspend fun createIso(
        sourceDir: File,
        destIso: File,
        volumeId: String,
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> }
    ) {
        if (!sourceDir.isDirectory) throw WriteException("Not a folder: ${sourceDir.name}")
        if (destIso.exists()) throw WriteException("File exists: ${destIso.name}")
        try {
            doCreate(sourceDir, destIso, volumeId, onProgress)
        } catch (t: Throwable) {
            try {
                destIso.delete()
            } catch (_: Exception) {
            }
            throw t
        }
    }

    private suspend fun doCreate(
        sourceDir: File,
        destIso: File,
        volumeId: String,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        val now = Instant.now()
        val (root, totalFileBytes) = scanTree(sourceDir, now)

        val bfs = bfsDirs(root)
        val extentSizes = HashMap<Node, Long>(bfs.size * 2)
        for (d in bfs) extentSizes[d] = dirExtentSize(d)

        val ptSize = pathTableSize(bfs)
        val ptSectors = (ptSize + SECTOR - 1) / SECTOR
        var lba = 18L + 2 * ptSectors
        val dirLbas = HashMap<Node, Long>(bfs.size * 2)
        for (d in bfs) {
            dirLbas[d] = lba
            lba += extentSizes.getValue(d) / SECTOR
        }
        val fileLbas = HashMap<Node, Long>()
        for (d in bfs) {
            for (c in childrenOrder(d)) {
                if (c.isDir) continue
                fileLbas[c] = lba
                lba += (c.size + SECTOR - 1) / SECTOR
                if (lba - 1 > MAX_UINT32) {
                    throw WriteException("ISO 9660 image exceeds the 32-bit logical block limit")
                }
            }
        }
        val totalSectors = lba
        if (totalSectors > MAX_UINT32) {
            throw WriteException("ISO 9660 image exceeds the 32-bit logical block limit")
        }

        val grandTotal = if (totalFileBytes == 0L) 1L else 2L * totalFileBytes
        onProgress(0L, grandTotal)

        val isoPaths = HashMap<Node, String>(bfs.size * 4)
        isoPaths[root] = ""
        for (d in bfs) {
            val base = isoPaths.getValue(d)
            for (c in childrenOrder(d)) {
                isoPaths[c] = if (base.isEmpty()) c.iso else "$base/${c.iso}"
            }
        }

        var written = 0L
        FileOutputStream(destIso).use { out ->
            out.write(ByteArray(16 * SECTOR))
            out.write(buildPvd(totalSectors, ptSize, ptSectors, dirLbas.getValue(root), extentSizes.getValue(root), volumeId, now))
            val terminator = ByteArray(SECTOR)
            terminator[0] = 255.toByte()
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(terminator, 1)
            terminator[6] = 1
            out.write(terminator)
            val lt = pathTableBytes(bfs, dirLbas, bigEndian = false)
            val mt = pathTableBytes(bfs, dirLbas, bigEndian = true)
            out.write(lt); padTo(out, ptSectors * SECTOR - lt.size)
            out.write(mt); padTo(out, ptSectors * SECTOR - mt.size)

            for (d in bfs) {
                coroutineContext.ensureActive()
                val parent = d.parent
                val parentLba = if (parent == null) dirLbas.getValue(d) else dirLbas.getValue(parent)
                val parentExtent = if (parent == null) extentSizes.getValue(d) else extentSizes.getValue(parent)
                out.write(layoutDirRecords(d, dirLbas, fileLbas, extentSizes, now, parentLba, parentExtent))
            }

            for (d in bfs) {
                for (c in childrenOrder(d)) {
                    if (c.isDir) continue
                    coroutineContext.ensureActive()
                    copyFile(c, out) { n ->
                        written += n
                        onProgress(written.coerceAtMost(totalFileBytes), grandTotal)
                    }
                    val rem = c.size % SECTOR
                    if (rem != 0L) padTo(out, (SECTOR - rem).toInt())
                }
            }
        }

        verifyWithReader(destIso, totalFileBytes, grandTotal, bfs, root, isoPaths, onProgress)
        onProgress(grandTotal, grandTotal)
    }

    // region tree scan

    private fun scanTree(sourceDir: File, now: Instant): Pair<Node, Long> {
        var entries = 0
        var totalBytes = 0L
        val rootNode = Node("", true, sourceDir, 0)

        fun walk(dir: File, rel: String, node: Node) {
            val children = try {
                dir.listFiles()
            } catch (e: Exception) {
                throw WriteException("Cannot read folder: ${rel.ifEmpty { dir.name }}")
            } ?: throw WriteException("Cannot read folder: ${rel.ifEmpty { dir.name }}")
            val nodes = ArrayList<Node>(children.size)
            for (f in children) {
                if (isSymbolicLink(f)) continue
                val childRel = if (rel.isEmpty()) f.name else "$rel/${f.name}"
                when {
                    f.isDirectory -> {
                        val child = Node(childRel, true, f, 0)
                        child.parent = node
                        nodes += child
                    }
                    f.isFile -> {
                        if (++entries > MAX_ENTRIES) {
                            throw WriteException("Too many entries in image (>$MAX_ENTRIES)")
                        }
                        val sz = f.length()
                        if (sz > MAX_UINT32) throw WriteException("File larger than 4 GiB: ${f.name}")
                        if (!f.canRead()) throw WriteException("Cannot read file: ${f.name}")
                        totalBytes += sz
                        val child = Node(childRel, false, f, sz)
                        child.parent = node
                        nodes += child
                    }
                    else -> throw WriteException("Cannot read entry: $childRel")
                }
            }
            nodes.sortWith(compareBy({ if (it.isDir) 0 else 1 }, { it.rel.lowercase(Locale.ROOT) }))
            assignIsoNames(nodes)
            node.children.addAll(nodes)
            for (child in nodes) {
                if (child.isDir) walk(child.abs, child.rel, child)
            }
        }

        walk(sourceDir, "", rootNode)
        return rootNode to totalBytes
    }

    private fun isSymbolicLink(f: File): Boolean = try {
        java.nio.file.Files.isSymbolicLink(f.toPath())
    } catch (_: Exception) {
        false
    }

    // endregion

    // region iso name mangling

    private fun isMark(ch: Char): Boolean {
        val type = Character.getType(ch)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }

    private fun mangle(name: String): String {
        val src = Normalizer.normalize(name, Normalizer.Form.NFKD)
        val sb = StringBuilder(src.length)
        for (ch in src) {
            if (isMark(ch)) continue
            when {
                ch == ' ' -> sb.append('_')
                ch in 'a'..'z' -> sb.append(ch.uppercaseChar())
                ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '.' -> sb.append(ch)
                else -> sb.append('_')
            }
        }
        return sb.toString()
    }

    private fun mangleLeaf(name: String, isDir: Boolean): String {
        val m = mangle(name)
        if (m.isEmpty() || m.all { it == '.' || it == '_' }) return if (isDir) "DIR" else "FILE"
        return m
    }

    private fun assignIsoNames(siblings: List<Node>) {
        val used = HashSet<String>(siblings.size * 2)
        for (child in siblings) {
            val base = mangleLeaf(child.rel.substringAfterLast('/'), child.isDir)
            if (child.isDir) {
                var cand = base.take(31)
                var n = 2
                while (cand in used) {
                    val suffix = "_$n"
                    cand = base.take(31 - suffix.length) + suffix
                    n++
                }
                used += cand
                child.iso = cand
            } else {
                val dot = base.lastIndexOf('.')
                val bInitial: String
                val eInitial: String
                if (dot >= 0) {
                    bInitial = base.substring(0, dot)
                    eInitial = base.substring(dot + 1)
                } else {
                    bInitial = base
                    eInitial = ""
                }
                // Keep the identifier within the level 2 budget from the start
                // (name portion + '.'+ext + ';1' <= 29 bytes), so fileIdentifier()
                // re-encodes exactly this candidate.
                val e = eInitial.replace('.', '_').take(8)
                val maxBase = 29 - (if (e.isEmpty()) 0 else e.length + 1) - 2
                val b = bInitial.replace('.', '_').take(maxBase).ifEmpty { "FILE" }
                var cand = if (e.isEmpty()) b else "$b.$e"
                var n = 2
                while ("$cand;1" in used) {
                    val suffix = "_$n"
                    val maxBase = 29 - (if (e.isEmpty()) 0 else e.length + 1) - 2
                    val bTrunc = (b + suffix).take(maxBase)
                    cand = if (e.isEmpty()) bTrunc else "$bTrunc.$e"
                    n++
                }
                used += "$cand;1"
                child.iso = cand
            }
        }
    }

    private fun fileIdentifier(iso: String): ByteArray {
        val dot = iso.lastIndexOf('.')
        val baseInitial: String
        val extInitial: String
        if (dot >= 0) {
            baseInitial = iso.substring(0, dot)
            extInitial = iso.substring(dot + 1)
        } else {
            baseInitial = iso
            extInitial = ""
        }
        val base0 = baseInitial.replace('.', '_')
        val ext = extInitial.replace('.', '_').take(8)
        val maxBase = 29 - (if (ext.isEmpty()) 0 else ext.length + 1) - 2
        val base = base0.take(maxBase).ifEmpty { "FILE" }
        val name = if (ext.isEmpty()) base else "$base.$ext"
        return (name + ";1").toByteArray(Charsets.US_ASCII)
    }

    private fun dirIdentifier(iso: String): ByteArray = iso.take(31).toByteArray(Charsets.US_ASCII)

    private fun childIdentifier(child: Node): ByteArray =
        if (child.isDir) dirIdentifier(child.iso) else fileIdentifier(child.iso)

    private fun recordLength(idLen: Int): Int = 33 + idLen + if (idLen % 2 == 0) 1 else 0

    // endregion

    // region layout

    private fun childrenOrder(d: Node): List<Node> =
        d.children.sortedWith(compareBy({ if (it.isDir) 0 else 1 }, { it.iso }))

    private fun bfsDirs(root: Node): List<Node> {
        val out = ArrayList<Node>()
        val queue = ArrayDeque<Node>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val d = queue.removeFirst()
            out += d
            for (c in childrenOrder(d)) {
                if (c.isDir) queue.addLast(c)
            }
        }
        return out
    }

    private fun dirExtentSize(d: Node): Long {
        var sectors = 0
        var used = 0
        fun add(len: Int) {
            if (used + len > SECTOR) {
                sectors++
                used = 0
            }
            used += len
        }
        add(recordLength(1))
        add(recordLength(1))
        for (c in childrenOrder(d)) add(recordLength(childIdentifier(c).size))
        sectors++
        return sectors.toLong() * SECTOR
    }

    private fun pathTableSize(bfs: List<Node>): Int {
        var size = 0
        for ((i, d) in bfs.withIndex()) {
            val idLen = if (i == 0) 1 else dirIdentifier(d.iso).size
            size += 8 + idLen + if (idLen % 2 == 1) 1 else 0
        }
        return size
    }

    private fun pathTableBytes(bfs: List<Node>, dirLbas: Map<Node, Long>, bigEndian: Boolean): ByteArray {
        val parentIndex = HashMap<Node, Int>()
        for ((i, d) in bfs.withIndex()) {
            for (c in childrenOrder(d)) {
                if (c.isDir) parentIndex[c] = i + 1
            }
        }
        val out = java.io.ByteArrayOutputStream()
        for ((i, d) in bfs.withIndex()) {
            val id = if (i == 0) byteArrayOf(0) else dirIdentifier(d.iso)
            val parent = if (i == 0) 1 else parentIndex.getValue(d)
            val extent = dirLbas.getValue(d)
            out.write(id.size)
            out.write(0)
            if (bigEndian) {
                writeBe32(out, extent)
                writeBe16(out, parent)
            } else {
                writeLe32(out, extent)
                writeLe16(out, parent)
            }
            out.write(id)
            if (id.size % 2 == 1) out.write(0)
        }
        return out.toByteArray()
    }

    private suspend fun verifyWithReader(
        destIso: File,
        totalFileBytes: Long,
        grandTotal: Long,
        bfs: List<Node>,
        root: Node,
        isoPaths: Map<Node, String>,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        val (lbs, entries) = Iso9660.inspect(destIso)
        val fileEntries = HashMap<String, Iso9660.IsoEntry>(entries.size)
        val dirEntries = HashSet<String>(entries.size)
        for (e in entries) {
            if (e.isDir) dirEntries += e.path else fileEntries[e.path] = e
        }

        val modelFiles = ArrayList<Pair<String, Node>>()
        val modelDirs = ArrayList<String>()
        for (d in bfs) {
            if (d !== root) modelDirs += isoPaths.getValue(d) + "/"
            for (c in childrenOrder(d)) {
                if (!c.isDir) modelFiles += isoPaths.getValue(c) to c
            }
        }
        if (fileEntries.size != modelFiles.size) {
            throw WriteException("verification failed: reader sees ${fileEntries.size} files, expected ${modelFiles.size}")
        }
        for (dir in modelDirs) {
            if (dir !in dirEntries) throw WriteException("verification failed: missing directory $dir")
        }
        for ((key, node) in modelFiles) {
            val e = fileEntries[key]
                ?: throw WriteException("verification failed: missing entry $key")
            if (e.dataLength != node.size) {
                throw WriteException("verification failed: size mismatch for $key")
            }
        }

        var verified = 0L
        RandomAccessFile(destIso, "r").use { raf ->
            val srcBuf = ByteArray(COPY_BUFFER)
            val isoBuf = ByteArray(COPY_BUFFER)
            for ((key, node) in modelFiles) {
                coroutineContext.ensureActive()
                val e = fileEntries.getValue(key)
                raf.seek((e.lba + e.extAttrBlocks) * lbs)
                FileInputStream(node.abs).use { input ->
                    var remaining = e.dataLength
                    while (remaining > 0) {
                        coroutineContext.ensureActive()
                        val want = minOf(COPY_BUFFER.toLong(), remaining).toInt()
                        var off = 0
                        while (off < want) {
                            val n = input.read(srcBuf, off, want - off)
                            if (n <= 0) throw WriteException("source changed while verifying: $key")
                            off += n
                        }
                        raf.readFully(isoBuf, 0, want)
                        for (i in 0 until want) {
                            if (srcBuf[i] != isoBuf[i]) {
                                throw WriteException("verification failed: content mismatch for $key")
                            }
                        }
                        remaining -= want
                        verified += want
                        onProgress((totalFileBytes + verified).coerceAtMost(grandTotal), grandTotal)
                    }
                }
            }
        }
    }

    // endregion

    // region byte emission

    private fun layoutDirRecords(
        d: Node,
        dirLbas: Map<Node, Long>,
        fileLbas: Map<Node, Long>,
        extentSizes: Map<Node, Long>,
        now: Instant,
        parentLba: Long,
        parentExtent: Long
    ): ByteArray {
        val ownLba = dirLbas.getValue(d)
        val ownExtent = extentSizes.getValue(d)
        val records = ArrayList<ByteArray>()
        records += dirRecord(ownLba, ownExtent, 0x02, byteArrayOf(0), now)
        records += dirRecord(parentLba, parentExtent, 0x02, byteArrayOf(1), now)
        for (c in childrenOrder(d)) {
            val id = childIdentifier(c)
            if (c.isDir) {
                records += dirRecord(dirLbas.getValue(c), extentSizes.getValue(c), 0x02, id, now)
            } else {
                records += dirRecord(fileLbas.getValue(c), c.size, 0x00, id, now)
            }
        }
        val out = ByteArray(ownExtent.toInt())
        var pos = 0
        for (rec in records) {
            val inSector = pos % SECTOR
            if (inSector + rec.size > SECTOR) {
                pos += SECTOR - inSector
            }
            System.arraycopy(rec, 0, out, pos, rec.size)
            pos += rec.size
        }
        return out
    }

    private fun dirRecord(
        extent: Long,
        dataLength: Long,
        flags: Int,
        id: ByteArray,
        t: Instant
    ): ByteArray {
        val recLen = 33 + id.size + if (id.size % 2 == 0) 1 else 0
        val r = ByteArray(recLen)
        r[0] = recLen.toByte()
        r[1] = 0
        putLe32(r, 2, extent)
        putBe32(r, 6, extent)
        putLe32(r, 10, dataLength)
        putBe32(r, 14, dataLength)
        putDate7(r, 18, t)
        r[25] = flags.toByte()
        r[26] = 0
        r[27] = 0
        putLe16(r, 28, 1)
        putBe16(r, 30, 1)
        r[32] = id.size.toByte()
        System.arraycopy(id, 0, r, 33, id.size)
        return r
    }

    private fun buildPvd(
        totalSectors: Long,
        ptSize: Int,
        ptSectors: Int,
        rootLba: Long,
        rootExtent: Long,
        volumeId: String,
        now: Instant
    ): ByteArray {
        val pvd = ByteArray(SECTOR)
        val t = LocalDateTime.ofInstant(now, ZoneOffset.UTC)

        fun putPaddedString(off: Int, len: Int, s: String) {
            for (i in 0 until len) pvd[off + i] = ' '.code.toByte()
            val b = s.toByteArray(Charsets.US_ASCII)
            System.arraycopy(b, 0, pvd, off, minOf(b.size, len))
        }

        pvd[0] = 1
        "CD001".toByteArray(Charsets.US_ASCII).copyInto(pvd, 1)
        pvd[6] = 1                               // version
        pvd[7] = 0                               // flags
        putPaddedString(8, 32, "KARCHIVER_EXPRESSIVE")   // system id
        putPaddedString(40, 32, sanitizeVolumeId(volumeId))
        putLe32(pvd, 72, 0); putBe32(pvd, 76, 0)        // unused, both-endian
        putLe32(pvd, 80, totalSectors); putBe32(pvd, 84, totalSectors)
        for (i in 88 until 120) pvd[i] = ' '.code.toByte()  // escape sequences: none (spaces)
        putLe16(pvd, 120, 1); putBe16(pvd, 122, 1)          // volume set size
        putLe16(pvd, 124, 1); putBe16(pvd, 126, 1)          // volume sequence number
        putLe16(pvd, 128, SECTOR.toLong()); putBe16(pvd, 130, SECTOR.toLong())
        putLe32(pvd, 132, ptSize.toLong()); putBe32(pvd, 136, ptSize.toLong())
        putLe32(pvd, 140, 18); putLe32(pvd, 144, 0)         // L path table, optional (LE)
        putBe32(pvd, 148, 18L + ptSectors); putBe32(pvd, 152, 0) // M path table, optional (BE)
        val rootRec = dirRecord(rootLba, rootExtent, 0x02, byteArrayOf(0), now)
        System.arraycopy(rootRec, 0, pvd, 156, rootRec.size)
        putPaddedString(190, 128, "KARCHIVER_EXPRESSIVE")   // volume set id
        putPaddedString(318, 128, "KARCHIVER")              // publisher id
        putPaddedString(446, 128, "KARCHIVER")              // preparer id
        putPaddedString(574, 128, "KARCHIVER")              // application id
        for (off in intArrayOf(702, 739, 776)) {            // copyright/abstract/biblio, 37 spaces
            for (i in off until off + 37) pvd[i] = ' '.code.toByte()
        }
        val date17 = dateTime17(t)
        var off = 813
        repeat(4) {
            System.arraycopy(date17, 0, pvd, off, 17)       // creation/modification/expiration/effective
            off += 17
        }
        pvd[881] = 1                             // file structure version
        pvd[882] = 0                             // reserved
        return pvd
    }

    private fun sanitizeVolumeId(raw: String): String {
        val m = mangle(raw)
        if (m.isEmpty() || m.all { it == '.' || it == '_' }) return "KARCHIVER"
        return m.take(32)
    }

    private fun dateTime17(t: LocalDateTime): ByteArray {
        val s = String.format(
            Locale.US,
            "%04d%02d%02d%02d%02d%02d00",
            t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second
        )
        return s.toByteArray(Charsets.US_ASCII) + byteArrayOf(0)
    }

    private fun putDate7(b: ByteArray, off: Int, t: Instant) {
        val lt = LocalDateTime.ofInstant(t, ZoneOffset.UTC)
        b[off] = (lt.year - 1900).toByte()
        b[off + 1] = lt.monthValue.toByte()
        b[off + 2] = lt.dayOfMonth.toByte()
        b[off + 3] = lt.hour.toByte()
        b[off + 4] = lt.minute.toByte()
        b[off + 5] = lt.second.toByte()
        b[off + 6] = 0                           // GMT offset in 15-minute units: 0 = UTC
    }

    private fun putLe16(b: ByteArray, off: Int, v: Long) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
    }

    private fun putBe16(b: ByteArray, off: Int, v: Long) {
        b[off] = ((v shr 8) and 0xFF).toByte()
        b[off + 1] = (v and 0xFF).toByte()
    }

    private fun putLe32(b: ByteArray, off: Int, v: Long) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun putBe32(b: ByteArray, off: Int, v: Long) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    private fun writeLe16(out: java.io.ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }

    private fun writeBe16(out: java.io.ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeLe32(out: java.io.ByteArrayOutputStream, v: Long) {
        out.write((v and 0xFF).toInt())
        out.write(((v shr 8) and 0xFF).toInt())
        out.write(((v shr 16) and 0xFF).toInt())
        out.write(((v shr 24) and 0xFF).toInt())
    }

    private fun writeBe32(out: java.io.ByteArrayOutputStream, v: Long) {
        out.write(((v shr 24) and 0xFF).toInt())
        out.write(((v shr 16) and 0xFF).toInt())
        out.write(((v shr 8) and 0xFF).toInt())
        out.write((v and 0xFF).toInt())
    }

    private suspend fun copyFile(node: Node, out: OutputStream, onBytes: suspend (Long) -> Unit) {
        FileInputStream(node.abs).use { input ->
            val buf = ByteArray(COPY_BUFFER)
            var remaining = node.size
            while (remaining > 0) {
                coroutineContext.ensureActive()
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("Unexpected end of file: ${node.rel}")
                out.write(buf, 0, n)
                remaining -= n
                onBytes(n.toLong())
            }
        }
    }

    private fun padTo(out: OutputStream, bytes: Int) {
        if (bytes <= 0) return
        out.write(ByteArray(bytes))
    }

    // endregion
}
