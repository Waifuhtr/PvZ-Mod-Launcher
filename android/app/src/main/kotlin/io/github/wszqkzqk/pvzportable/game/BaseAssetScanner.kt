package io.github.wszqkzqk.pvzportable.game

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import java.io.File

enum class AssetSourceKind {
    LOCAL_DIR,
    LOCAL_ARCHIVE,
    DOC_DIR,
    DOC_ARCHIVE
}

data class DetectedAssetSource(
    val id: String,
    val label: String,
    val detail: String,
    val kind: AssetSourceKind,
    val localFile: File? = null,
    val docUri: Uri? = null,
    val docFile: DocumentFile? = null,
    val hasPropertiesSibling: Boolean = true
)

data class DeviceAssetScanResult(
    val candidates: List<DetectedAssetSource>,
    val notes: List<String>
)

/**
 * Policy-compliant automatic base-asset scanner using only official Android APIs
 * (app-scoped directories, PackageManager publicSourceDir, and user-approved SAF trees).
 */
object BaseAssetScanner {
    private val KNOWN_PVZ_PACKAGES = listOf(
        "io.github.wszqkzqk.pvzportable" to "PvZ-Portable",
        "com.ea.game.pvzfree_row" to "Plants vs. Zombies FREE (ROW)",
        "com.ea.game.pvzfree_na" to "Plants vs. Zombies FREE (NA)",
        "com.popcap.pvz_row" to "Plants vs. Zombies (PopCap ROW)",
        "com.popcap.pvz_na" to "Plants vs. Zombies (PopCap NA)",
        "com.ea.game.pvz2_row" to "Plants vs. Zombies 2 (ROW)",
        "com.ea.game.pvz2_na" to "Plants vs. Zombies 2 (NA)"
    )

    fun scanDeviceQuick(context: Context, storage: ModStorageManager): DeviceAssetScanResult {
        val found = mutableListOf<DetectedAssetSource>()
        val notes = mutableListOf<String>()
        val seenPaths = hashSetOf<String>()

        // 1. Check app-scoped directories where a user or companion export might have placed files
        val appRoots = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir
        ).distinct()

        for (root in appRoots) {
            scanLocalDirectoryShallow(root, storage.baseDir, maxDepth = 3, seenPaths, found)
        }

        // 2. Inspect installed known PvZ APKs via standard PackageManager API (only public APK paths)
        val pm = context.packageManager
        for ((pkg, display) in KNOWN_PVZ_PACKAGES) {
            if (pkg == context.packageName) continue
            val appInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            }.getOrNull() ?: continue

            val apkPaths = buildList {
                appInfo.publicSourceDir?.let { add(it) }
                appInfo.splitPublicSourceDirs?.forEach { add(it) }
            }.distinct()

            var matchedGoty = false
            for (apkPath in apkPaths) {
                val apkFile = File(apkPath)
                if (apkFile.isFile && apkFile.canRead() && BaseAssetTools.archiveContainsValidGotyPak(apkFile)) {
                    val canon = runCatching { apkFile.canonicalPath }.getOrDefault(apkFile.absolutePath)
                    if (seenPaths.add(canon)) {
                        found += DetectedAssetSource(
                            id = "apk:$pkg:${apkFile.name}",
                            label = "$display (Kurulu Uygulama)",
                            detail = "${apkFile.name} • Geçerli PC GOTY main.pak bulundu",
                            kind = AssetSourceKind.LOCAL_ARCHIVE,
                            localFile = apkFile,
                            hasPropertiesSibling = true
                        )
                        matchedGoty = true
                    }
                }
            }
            if (!matchedGoty) {
                notes += "$display ($pkg) cihazda kurulu ancak PC GOTY Edition (XOR-0xF7) main.pak formatında değil. GOTY ZIP veya klasörünü aşağıdan seçebilirsin."
            }
        }

        if (found.isEmpty() && notes.isEmpty()) {
            notes += "Uygulama dizininde veya kurulu paketlerde hazır GOTY main.pak bulunamadı. 'Klasör Seç & Derin Tara' ile İndirilenler (Download) klasörünü seçebilirsin."
        }

        return DeviceAssetScanResult(found, notes)
    }

    private fun scanLocalDirectoryShallow(
        dir: File,
        skipDir: File,
        maxDepth: Int,
        seenPaths: MutableSet<String>,
        out: MutableList<DetectedAssetSource>
    ) {
        if (maxDepth < 0 || !dir.isDirectory || !dir.canRead()) return
        val dirCanon = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        val skipCanon = runCatching { skipDir.canonicalPath }.getOrDefault(skipDir.absolutePath)
        if (dirCanon == skipCanon) return

        val pak = File(dir, "main.pak")
        if (BaseAssetTools.isValidGotyPakFile(pak) && seenPaths.add(dirCanon)) {
            val hasProps = File(dir, "properties").isDirectory || File(dir, "Properties").isDirectory
            out += DetectedAssetSource(
                id = "dir:$dirCanon",
                label = "Klasör: ${dir.name}",
                detail = if (hasProps) "main.pak + properties/ doğrulandı (${pak.length() / (1024 * 1024)} MB)"
                else "main.pak doğrulandı (${pak.length() / (1024 * 1024)} MB)",
                kind = AssetSourceKind.LOCAL_DIR,
                localFile = dir,
                hasPropertiesSibling = hasProps
            )
            return
        }

        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                if (child.name == "mods" || child.name == "profiles" || child.name == "logs" || child.name == "cache64") continue
                scanLocalDirectoryShallow(child, skipDir, maxDepth - 1, seenPaths, out)
            } else if (child.isFile) {
                val lower = child.name.lowercase()
                if ((lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".obb")) &&
                    child.length() in (10L * 1024 * 1024)..(400L * 1024 * 1024)
                ) {
                    val cPath = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                    if (seenPaths.add(cPath) && BaseAssetTools.archiveContainsValidGotyPak(child)) {
                        out += DetectedAssetSource(
                            id = "zip:$cPath",
                            label = "Arşiv: ${child.name}",
                            detail = "Geçerli GOTY main.pak arşivi (${child.length() / (1024 * 1024)} MB)",
                            kind = AssetSourceKind.LOCAL_ARCHIVE,
                            localFile = child,
                            hasPropertiesSibling = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Recursively scans a user-chosen SAF directory (e.g. Downloads) up to maxDepth levels
     * looking for valid PC GOTY main.pak folders or candidate ZIP/APK/OBB archives.
     */
    fun scanDocumentTree(context: Context, treeUri: Uri, maxDepth: Int = 3): List<DetectedAssetSource> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val results = mutableListOf<DetectedAssetSource>()
        scanDocDirRecursive(context, root, root.name ?: "Seçilen Klasör", maxDepth, results)
        return results
    }

    private fun scanDocDirRecursive(
        context: Context,
        dir: DocumentFile,
        displayPath: String,
        depthLeft: Int,
        out: MutableList<DetectedAssetSource>
    ) {
        if (depthLeft < 0 || out.size >= 25) return
        val files = runCatching { dir.listFiles() }.getOrDefault(emptyArray())

        // Check if this directory directly contains main.pak
        val pakDoc = files.firstOrNull { it.isFile && it.name.equals("main.pak", ignoreCase = true) }
        if (pakDoc != null && verifyDocPakHeader(context, pakDoc)) {
            val hasProps = files.any { it.isDirectory && it.name.equals("properties", ignoreCase = true) }
            val sizeMb = (pakDoc.length() / (1024L * 1024L)).coerceAtLeast(1L)
            out += DetectedAssetSource(
                id = "docdir:${dir.uri}",
                label = "Klasör: $displayPath",
                detail = if (hasProps) "main.pak + properties/ doğrulandı (~$sizeMb MB)"
                else "main.pak doğrulandı (~$sizeMb MB)",
                kind = AssetSourceKind.DOC_DIR,
                docUri = dir.uri,
                docFile = dir,
                hasPropertiesSibling = hasProps
            )
            return
        }

        for (child in files) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                scanDocDirRecursive(context, child, "$displayPath/$name", depthLeft - 1, out)
            } else if (child.isFile) {
                val lower = name.lowercase()
                val isArchive = lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".obb")
                val size = child.length()
                val looksLikePvz = lower.contains("pvz") || lower.contains("plant") ||
                    lower.contains("zombie") || lower.contains("goty") || lower.contains("portable") ||
                    lower.contains("main") || lower.contains("base")
                if (isArchive && (looksLikePvz || size in (20L * 1024 * 1024)..(300L * 1024 * 1024))) {
                    val sizeMb = (size / (1024L * 1024L)).coerceAtLeast(1L)
                    out += DetectedAssetSource(
                        id = "doczip:${child.uri}",
                        label = "Arşiv: $name",
                        detail = "$displayPath • ~$sizeMb MB (içe aktarırken GOTY imzası doğrulanır)",
                        kind = AssetSourceKind.DOC_ARCHIVE,
                        docUri = child.uri,
                        hasPropertiesSibling = true
                    )
                }
            }
        }
    }

    private fun verifyDocPakHeader(context: Context, pakDoc: DocumentFile): Boolean {
        val hdr = ByteArray(8)
        return runCatching {
            context.contentResolver.openInputStream(pakDoc.uri)?.use { it.read(hdr) == 8 } == true &&
                BaseAssetTools.isValidGotyPakHeader(hdr)
        }.getOrDefault(false)
    }
}
