package io.github.wszqkzqk.pvzportable.game

import android.content.Context
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import java.io.File

object BuiltinModsInstaller {
    private const val ASSET_ROOT = "builtin_mods"

    /**
     * Copies bundled starter/QoL mods from APK assets/builtin_mods/ into files/mods/
     * if they do not already exist (preserves any user edits or deletions when overwrite=false).
     */
    fun installIfMissing(context: Context, storage: ModStorageManager, overwrite: Boolean = false): Int {
        storage.ensureLayout()
        val am = context.assets
        val modFolders = runCatching { am.list(ASSET_ROOT)?.toList().orEmpty() }.getOrDefault(emptyList())
        var count = 0
        for (modFolder in modFolders) {
            val destDir = File(storage.modsDir, modFolder)
            if (destDir.exists() && !overwrite) continue
            copyAssetTree(context, "$ASSET_ROOT/$modFolder", destDir)
            count++
        }
        return count
    }

    private fun copyAssetTree(context: Context, assetPath: String, dest: File) {
        val am = context.assets
        val children = runCatching { am.list(assetPath) }.getOrNull()
        if (children != null && children.isNotEmpty()) {
            dest.mkdirs()
            for (child in children) {
                copyAssetTree(context, "$assetPath/$child", File(dest, child))
            }
        } else {
            dest.parentFile?.mkdirs()
            am.open(assetPath).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}
