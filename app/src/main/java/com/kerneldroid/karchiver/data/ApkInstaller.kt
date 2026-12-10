package com.kerneldroid.karchiver.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.kerneldroid.karchiver.R
import java.io.File
import java.util.zip.ZipFile

/**
 * In-app APK installer. Plain `.apk` files are committed straight from disk;
 * `.apks` / `.xapk` / `.apkm` containers are unzipped to a scratch dir and their
 * APKs are committed as base + splits of one [PackageInstaller] session. The
 * system still shows its confirmation UI — no app can install without the
 * user's explicit approval.
 */
object ApkInstaller {
    const val ACTION_INSTALL_RESULT = "com.kerneldroid.karchiver.action.INSTALL_RESULT"

    /** The user must enable "install unknown apps" for KArchiver first. */
    class NotGrantedException : IllegalStateException("unknown_sources")

    /** The file extension cannot be installed on this device. */
    class UnsupportedException : IllegalArgumentException("unsupported")

    /** An `.apks`/`.xapk`/`.apkm` container that holds no APKs. */
    class NoApkInsideException : IllegalStateException("no_apk_inside")

    /**
     * Returns true when the app may commit an install session, i.e. always on
     * API < 26 or when the user has granted "install unknown apps". Otherwise
     * opens the system settings screen for that toggle and returns false.
     */
    fun ensureUnknownSources(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        if (context.packageManager.canRequestPackageInstalls()) return true
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        return false
    }

    /**
     * Install any supported package file: a plain `.apk`, or a split-bundle
     * container (`.apks` / `.xapk` / `.apkm`) whose APKs are staged and committed
     * together. `.aab` is not installable directly and is rejected.
     */
    fun installAny(context: Context, file: File): Result<Unit> = runCatching {
        if (!ensureUnknownSources(context)) throw NotGrantedException()
        when (file.extension.lowercase()) {
            "apk" -> installApks(context, listOf(file)).getOrThrow()
            "apks", "xapk", "apkm" -> {
                val dir = File(context.cacheDir, "apk-install-" + System.nanoTime())
                if (!dir.mkdirs()) throw java.io.IOException("Cannot create temp dir")
                try {
                    val apks = unpackSplits(dir, file)
                    if (apks.isEmpty()) throw NoApkInsideException()
                    installApks(context, apks).getOrThrow()
                } finally {
                    runCatching { dir.deleteRecursively() }
                }
            }
            else -> throw UnsupportedException()
        }
    }

    private fun unpackSplits(dir: File, container: File): List<File> {
        val apks = mutableListOf<File>()
        ZipFile(container).use { zip ->
            val entries = zip.entries().toList().filter { entry ->
                !entry.isDirectory && entry.name.lowercase().endsWith(".apk")
            }
            var index = 0
            for (entry in entries) {
                // Flatten: entry names may contain paths; write as plain split parts.
                val out = File(dir, "part-" + (index++) + ".apk")
                zip.getInputStream(entry).use { ins ->
                    out.outputStream().use { outs -> ins.copyTo(outs) }
                }
                apks.add(out)
            }
        }
        return apks
    }

    /** Commit base + split APKs of one app in a single install session. */
    fun installApks(context: Context, apks: List<File>): Result<Unit> = runCatching {
        require(apks.isNotEmpty()) { "no apks" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            throw NotGrantedException()
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                for (apk in apks) {
                    val name = apk.name
                    apk.inputStream().buffered().use { ins ->
                        session.openWrite(name, 0, apk.length()).use { out ->
                            ins.copyTo(out)
                            session.fsync(out)
                        }
                    }
                }
                // FLAG_MUTABLE: the system fills EXTRA_STATUS in via fillIn.
                val intent = Intent(ACTION_INSTALL_RESULT).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
        } catch (t: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw t
        }
    }
}

/** Reports the outcome of an install session with a toast. */
class ApkInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_RESULT) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)) {
            PackageInstaller.STATUS_SUCCESS ->
                Toast.makeText(context.applicationContext, R.string.apk_installed, Toast.LENGTH_SHORT).show()
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit // System shows its own confirmation UI.
            else ->
                Toast.makeText(context.applicationContext, R.string.apk_install_failed, Toast.LENGTH_LONG).show()
        }
    }
}
