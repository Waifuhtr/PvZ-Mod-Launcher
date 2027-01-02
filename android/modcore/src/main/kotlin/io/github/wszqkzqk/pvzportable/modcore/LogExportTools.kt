package io.github.wszqkzqk.pvzportable.modcore

import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class LogShareMetadata(
    val appVersion: String = "1.0.0",
    val deviceSummary: String = "Android",
    val androidVersion: String = ""
)

/**
 * Pure-JVM helpers to prepare single SMAPI log files or full diagnostic ZIP bundles
 * containing latest/previous logs, crash guard, active profile config, mod roster and device info.
 */
object LogExportTools {
    fun timestampSlug(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun writeSingleLogTo(storage: ModStorageManager, destFile: File, filteredLines: List<String>? = null): File {
        destFile.parentFile?.mkdirs()
        val latest = File(storage.logsDir, "smapi-latest.log")
        val content = when {
            filteredLines != null && filteredLines.isNotEmpty() -> filteredLines.joinToString("\n") + "\n"
            latest.isFile -> latest.readText()
            else -> "Henüz SMAPI log kaydı oluşmadı.\n"
        }
        destFile.writeText(content)
        return destFile
    }

    fun writeDiagnosticsZip(
        storage: ModStorageManager,
        activeProfile: ModProfile,
        outputStream: OutputStream,
        metadata: LogShareMetadata = LogShareMetadata()
    ): Int {
        var addedFiles = 0
        val installedMods = storage.scanInstalledMods()
        val resolveReport = DependencyResolver.resolve(installedMods, activeProfile)
        val conflicts = DependencyResolver.detectAssetConflicts(resolveReport.orderedLoaded)

        ZipOutputStream(outputStream).use { zos ->
            fun addFileIfExists(file: File, entryName: String) {
                if (!file.isFile) return
                zos.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
                addedFiles++
            }

            fun addTextEntry(entryName: String, text: String) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                addedFiles++
            }

            addFileIfExists(File(storage.logsDir, "smapi-latest.log"), "smapi-latest.log")
            addFileIfExists(File(storage.logsDir, "smapi-prev.log"), "smapi-prev.log")
            addFileIfExists(File(storage.logsDir, "smapi-preflight.log"), "smapi-preflight.log")
            addFileIfExists(File(storage.logsDir, "launcher-crash.log"), "launcher-crash.log")
            addFileIfExists(File(storage.logsDir, "crash-guard.lock"), "crash-guard.lock")
            addFileIfExists(File(storage.profileDir(activeProfile.profileId), "profile.json"), "profile.json")

            val sysInfo = buildString {
                appendLine("=== PvZ-SMAPI Diagnostic Info ===")
                appendLine("Generated: ${Date()}")
                appendLine("AppVersion: ${metadata.appVersion}")
                appendLine("Device: ${metadata.deviceSummary}")
                if (metadata.androidVersion.isNotBlank()) appendLine("Android: ${metadata.androidVersion}")
                appendLine("ActiveProfile: ${activeProfile.displayName} (${activeProfile.profileId})")
                appendLine("VanillaMode: ${activeProfile.vanillaMode} | SafeMode: ${activeProfile.safeMode}")
                appendLine("BaseAssetsValid: ${BaseAssetTools.hasValidBaseAssets(storage.baseDir)}")
            }
            addTextEntry("system-info.txt", sysInfo)

            val modsSummary = buildString {
                appendLine("=== Installed Mods (${installedMods.size}) ===")
                appendLine("Loaded (${resolveReport.orderedLoaded.size}):")
                resolveReport.orderedLoaded.forEachIndexed { i, e ->
                    val m = e.mod.manifest
                    appendLine("  ${i + 1}. ${m.displayName()} [${m.uniqueId}] v${m.version} by ${m.author}")
                }
                if (resolveReport.skipped.isNotEmpty()) {
                    appendLine()
                    appendLine("Skipped / Disabled (${resolveReport.skipped.size}):")
                    resolveReport.skipped.forEach { e ->
                        val m = e.mod.manifest
                        appendLine("  - ${m.displayName()} [${m.uniqueId}] v${m.version} -> ${e.status}: ${e.reason}")
                    }
                }
                if (conflicts.isNotEmpty()) {
                    appendLine()
                    appendLine("Asset Overlaps (${conflicts.size}):")
                    conflicts.forEach { c ->
                        appendLine("  * ${c.virtualPath} -> winner=${c.winnerModId} (all: ${c.allModIds.joinToString()})")
                    }
                }
            }
            addTextEntry("mods-summary.txt", modsSummary)
        }
        return addedFiles
    }
}
