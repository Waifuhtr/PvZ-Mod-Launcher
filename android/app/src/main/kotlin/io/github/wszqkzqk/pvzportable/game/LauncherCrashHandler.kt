package io.github.wszqkzqk.pvzportable.game

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs a persistent JVM/Kotlin UncaughtExceptionHandler so any Launcher, Preflight, or Overlay crash
 * writes its full stack trace to `files/logs/launcher-crash.log` (visible on Dashboard and included in ZIP logs).
 */
object LauncherCrashHandler {
    private const val TAG = "PvzCrashGuard"
    @Volatile
    private var installed = false

    fun crashLogFile(context: Context): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        return File(File(root, "logs"), "launcher-crash.log")
    }

    fun install(context: Context) {
        if (installed) return
        val appCtx = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                writeCrash(appCtx, thread.name, throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
        installed = true
    }

    fun recordNonFatal(context: Context, stage: String, throwable: Throwable) {
        runCatching {
            writeCrash(context.applicationContext, stage, throwable)
        }
    }

    fun readLastCrash(context: Context): String? {
        val f = crashLogFile(context)
        if (!f.isFile || f.length() == 0L) return null
        return runCatching { f.readText().trim().take(2400) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun clearLastCrash(context: Context) {
        runCatching { crashLogFile(context).delete() }
    }

    private fun writeCrash(context: Context, source: String, throwable: Throwable) {
        val file = crashLogFile(context)
        file.parentFile?.mkdirs()
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val body = buildString {
            appendLine("=== PvZ Mod Launcher Crash Report ===")
            appendLine("Time: $ts")
            appendLine("Source: $source")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Error: ${throwable.javaClass.name}: ${throwable.message}")
            appendLine()
            append(sw.toString())
        }
        file.writeText(body)
        Log.e(TAG, "Captured crash in $source", throwable)
    }
}
