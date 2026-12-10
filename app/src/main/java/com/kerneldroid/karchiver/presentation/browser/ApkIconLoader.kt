package com.kerneldroid.karchiver.presentation.browser

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Loads and caches the launcher icons of APK packages for list/grid rendering.
 * IO-bound work — always call from a background dispatcher.
 *
 * - `.apk`: parsed directly with [PackageManager.getPackageArchiveInfo].
 * - `.apks` / `.xapk` / `.apkm`: the base split (largest non-config `.apk` entry)
 *   is staged to a scratch file, parsed, then deleted.
 * Results are cached in memory keyed on path + size + lastModified, including
 * negative results for packages that fail to parse.
 */
internal object ApkIconLoader {

    private const val MAX_SCRATCH_BYTES = 300L * 1024 * 1024
    private const val ICON_SIZE_PX = 96

    /** Wraps the nullable result so negative lookups are cached too. */
    private class Entry(val bitmap: ImageBitmap?)

    private val cache = object : LruCache<String, Entry>(64) {}

    /** IO-bound; returns null when no icon is available (callers fall back to the generic icon). */
    fun get(context: Context, file: File): ImageBitmap? {
        val key = file.absolutePath + ":" + file.length() + ":" + file.lastModified()
        cache.get(key)?.let { return it.bitmap }
        val decoded = runCatching { decode(context, file) }.getOrNull()
        cache.put(key, Entry(decoded))
        return decoded
    }

    private fun decode(context: Context, file: File): ImageBitmap? =
        when (file.extension.lowercase()) {
            "apk" -> decodeApk(context.packageManager, file.absolutePath)
            "apks", "xapk", "apkm" -> decodeContainer(context, file)
            else -> null
        }

    private fun decodeApk(pm: PackageManager, apkPath: String): ImageBitmap? {
        val info = pm.getPackageArchiveInfo(apkPath, 0) ?: return null
        val app = info.applicationInfo ?: return null
        // Required for loadIcon to resolve the archive's resources.
        app.sourceDir = apkPath
        app.publicSourceDir = apkPath
        val drawable = app.loadIcon(pm)
        return drawable.toBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun decodeContainer(context: Context, container: File): ImageBitmap? {
        ZipFile(container).use { zip ->
            val base: ZipEntry? = zip.entries().toList()
                .filter { it.isApkEntry() }
                .filter {
                    // config.<abi|density|lang>.apk are splits; the main APK is the biggest one.
                    !it.name.substringAfterLast('/').startsWith("config.", ignoreCase = true)
                }
                .maxByOrNull { it.size }
            if (base == null || base.size > MAX_SCRATCH_BYTES) return null
            val scratch = File(context.cacheDir, "apk-icon-" + System.nanoTime() + ".apk")
            try {
                zip.getInputStream(base).use { ins ->
                    scratch.outputStream().use { outs -> ins.copyTo(outs) }
                }
                return decodeApk(context.packageManager, scratch.absolutePath)
            } finally {
                runCatching { scratch.delete() }
            }
        }
    }

    private fun ZipEntry.isApkEntry(): Boolean =
        !isDirectory && name.lowercase().endsWith(".apk")
}
