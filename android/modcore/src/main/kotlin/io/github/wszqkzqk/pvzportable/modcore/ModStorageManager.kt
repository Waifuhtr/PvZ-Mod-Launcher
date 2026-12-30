package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

class ModStorageManager(val rootDir: File) {
    val baseDir: File get() = File(rootDir, "base")
    val modsDir: File get() = File(rootDir, "mods")
    val profilesDir: File get() = File(rootDir, "profiles")
    val logsDir: File get() = File(rootDir, "logs")

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
        isLenient = true
    }

    fun ensureLayout() {
        baseDir.mkdirs()
        modsDir.mkdirs()
        profilesDir.mkdirs()
        logsDir.mkdirs()

        // Seamless migration if user previously imported base assets directly into rootDir
        val legacyPak = File(rootDir, "main.pak")
        val legacyProps = File(rootDir, "properties")
        if (legacyPak.exists() && !File(baseDir, "main.pak").exists()) {
            legacyPak.renameTo(File(baseDir, "main.pak"))
        }
        if (legacyProps.isDirectory && !File(baseDir, "properties").exists()) {
            legacyProps.renameTo(File(baseDir, "properties"))
        }

        if (!File(profilesDir, "default/profile.json").exists()) {
            saveProfile(ModProfile(profileId = "default", displayName = "Varsayılan (Modlu)"))
        }
        if (!File(profilesDir, "vanilla/profile.json").exists()) {
            saveProfile(ModProfile(profileId = "vanilla", displayName = "Saf Vanilya", vanillaMode = true))
        }
    }

    fun profileDir(profileId: String): File = File(profilesDir, sanitizeId(profileId))

    fun listProfiles(): List<ModProfile> {
        ensureLayout()
        return profilesDir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val pf = File(dir, "profile.json")
                if (pf.isFile) runCatching { json.decodeFromString<ModProfile>(pf.readText()) }.getOrNull()
                else ModProfile(profileId = dir.name, displayName = dir.name)
            }
            ?.sortedBy { if (it.profileId == "default") "0" else if (it.profileId == "vanilla") "1" else it.displayName }
            ?: emptyList()
    }

    fun loadProfile(profileId: String): ModProfile {
        ensureLayout()
        val pf = File(profileDir(profileId), "profile.json")
        if (pf.isFile) {
            runCatching { return json.decodeFromString<ModProfile>(pf.readText()) }
        }
        return ModProfile(profileId = sanitizeId(profileId), displayName = profileId)
    }

    fun saveProfile(profile: ModProfile) {
        val dir = profileDir(profile.profileId)
        dir.mkdirs()
        File(dir, "configs").mkdirs()
        File(dir, "moddata").mkdirs()
        File(dir, "userdata").mkdirs()
        File(dir, "profile.json").writeText(json.encodeToString(profile))
    }

    fun cloneProfile(sourceId: String, newName: String): ModProfile {
        val src = loadProfile(sourceId)
        val newId = sanitizeId(newName).ifBlank { "profile_${System.currentTimeMillis()}" }
        val cloned = src.copy(profileId = newId, displayName = newName.trim().ifBlank { newId })
        saveProfile(cloned)
        // Copy configs too
        val srcCfg = File(profileDir(sourceId), "configs")
        val dstCfg = File(profileDir(newId), "configs")
        if (srcCfg.isDirectory) srcCfg.copyRecursively(dstCfg, overwrite = true)
        return cloned
    }

    fun deleteProfile(profileId: String): Boolean {
        if (profileId == "default" || profileId == "vanilla") return false
        return profileDir(profileId).deleteRecursively()
    }

    fun scanInstalledMods(): List<InstalledMod> {
        ensureLayout()
        val results = mutableListOf<InstalledMod>()
        modsDir.listFiles()?.forEach { child ->
            if (child.name.startsWith(".")) return@forEach
            if (child.isDirectory) {
                val manifestFile = File(child, "manifest.json")
                if (!manifestFile.isFile) return@forEach
                val manifest = runCatching {
                    json.decodeFromString<ModManifest>(manifestFile.readText())
                }.getOrNull() ?: return@forEach

                val schemaName = manifest.configSchema.ifBlank { "config_schema.json" }
                val hasSchema = File(child, schemaName).isFile
                val assetsDir = File(child, "assets")
                val assets = if (assetsDir.isDirectory) {
                    assetsDir.walkTopDown()
                        .filter { it.isFile }
                        .map { it.relativeTo(assetsDir).invariantSeparatorsPath.lowercase() }
                        .sorted()
                        .toList()
                } else emptyList()

                results += InstalledMod(
                    manifest = manifest,
                    rootPath = child.absolutePath,
                    isArchive = false,
                    hasConfigSchema = hasSchema,
                    assetPaths = assets
                )
            }
        }
        return results.sortedBy { it.manifest.displayName().lowercase() }
    }

    fun deleteMod(uniqueId: String): Boolean {
        val target = scanInstalledMods().firstOrNull {
            normalizeModId(it.manifest.uniqueId) == normalizeModId(uniqueId)
        } ?: return false
        return File(target.rootPath).deleteRecursively()
    }

    fun loadConfigSchema(mod: InstalledMod): ConfigSchema? {
        val schemaName = mod.manifest.configSchema.ifBlank { "config_schema.json" }
        val f = File(mod.rootPath, schemaName)
        if (!f.isFile) return null
        return runCatching { json.decodeFromString<ConfigSchema>(f.readText()) }.getOrNull()
    }

    fun loadModConfig(profileId: String, modId: String): JsonObject {
        val f = File(profileDir(profileId), "configs/${normalizeModId(modId)}.json")
        if (!f.isFile) return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(f.readText()).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    }

    fun saveModConfig(profileId: String, modId: String, config: JsonObject) {
        val dir = File(profileDir(profileId), "configs")
        dir.mkdirs()
        File(dir, "${normalizeModId(modId)}.json").writeText(json.encodeToString(JsonObject.serializer(), config))
    }

    fun readLatestLog(maxLines: Int = 500): List<String> {
        val f = File(logsDir, "smapi-latest.log")
        if (!f.isFile) return emptyList()
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        return if (lines.size > maxLines) lines.takeLast(maxLines) else lines
    }

    fun analyzeLastCrash(): CrashGuardInfo? {
        val lock = File(logsDir, "crash-guard.lock")
        if (!lock.isFile) return null
        return runCatching { json.decodeFromString<CrashGuardInfo>(lock.readText()) }.getOrNull()
    }

    fun dismissLastCrash() {
        File(logsDir, "crash-guard.lock").delete()
    }

    /**
     * Safely installs one or more mods from a ZIP/.pvzmod stream.
     * Strictly rejects ZIP-Slip path traversal ("..", rooted paths, drive letters).
     */
    fun installModsFromZip(input: InputStream, maxTotalBytes: Long = 200L * 1024 * 1024): Result<List<ModManifest>> {
        ensureLayout()
        val staging = File(rootDir, ".staging_${System.currentTimeMillis()}")
        staging.mkdirs()
        try {
            var totalWritten = 0L
            ZipInputStream(input).use { zis ->
                val buf = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    val raw = entry.name.replace('\\', '/')
                    if (!isSafeRelativePath(raw)) {
                        return Result.failure(SecurityException("Güvensiz ZIP dosya yolu reddedildi: $raw"))
                    }
                    if (!entry.isDirectory) {
                        val outFile = File(staging, raw).canonicalFile
                        val stagingCanonical = staging.canonicalFile
                        if (!outFile.path.startsWith(stagingCanonical.path + File.separator)) {
                            return Result.failure(SecurityException("ZIP-Slip girişimi engellendi: $raw"))
                        }
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { os ->
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                totalWritten += read
                                if (totalWritten > maxTotalBytes) {
                                    return Result.failure(IllegalStateException("ZIP paketi boyut sınırını aşıyor."))
                                }
                                os.write(buf, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            // Locate every manifest.json inside staging (supports single mod, wrapper dir, or multi-mod bundles)
            val manifestFiles = staging.walkTopDown()
                .filter { it.isFile && it.name.equals("manifest.json", ignoreCase = true) }
                .toList()
            if (manifestFiles.isEmpty()) {
                return Result.failure(IllegalArgumentException("ZIP arşivinde geçerli bir manifest.json bulunamadı."))
            }

            val installed = mutableListOf<ModManifest>()
            for (mf in manifestFiles) {
                val manifest = runCatching {
                    json.decodeFromString<ModManifest>(mf.readText())
                }.getOrElse {
                    return Result.failure(IllegalArgumentException("Bozuk manifest.json (${mf.parentFile.name}): ${it.message}"))
                }
                val modSourceDir = mf.parentFile
                val targetDir = File(modsDir, sanitizeId(manifest.uniqueId))
                if (targetDir.exists()) targetDir.deleteRecursively()
                modSourceDir.copyRecursively(targetDir, overwrite = true)
                installed += manifest
            }
            return Result.success(installed)
        } catch (t: Throwable) {
            return Result.failure(t)
        } finally {
            staging.deleteRecursively()
        }
    }

    companion object {
        fun isSafeRelativePath(raw: String): Boolean {
            if (raw.isEmpty()) return false
            if (raw.startsWith("/") || raw.startsWith("\\")) return false
            if (raw.length >= 2 && raw[1] == ':') return false
            val segments = raw.replace('\\', '/').split('/')
            for (seg in segments) {
                if (seg == ".." || seg.contains('\u0000')) return false
            }
            return true
        }

        fun sanitizeId(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_")
    }
}
