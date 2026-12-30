package io.github.wszqkzqk.pvzportable.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import io.github.wszqkzqk.pvzportable.game.BuiltinModsInstaller
import io.github.wszqkzqk.pvzportable.modcore.AssetConflict
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.ConfigSchema
import io.github.wszqkzqk.pvzportable.modcore.CrashGuardInfo
import io.github.wszqkzqk.pvzportable.modcore.DependencyResolver
import io.github.wszqkzqk.pvzportable.modcore.InstalledMod
import io.github.wszqkzqk.pvzportable.modcore.ModProfile
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import io.github.wszqkzqk.pvzportable.modcore.QuickModBuilder
import io.github.wszqkzqk.pvzportable.modcore.QuickModSpec
import io.github.wszqkzqk.pvzportable.modcore.ResolveReport
import io.github.wszqkzqk.pvzportable.modcore.V4SaveSummary
import io.github.wszqkzqk.pvzportable.modcore.normalizeModId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class LauncherController(private val context: Context) {
    private val rootDir: File = context.getExternalFilesDir(null) ?: context.filesDir
    val storage = ModStorageManager(rootDir)

    var isBusy by mutableStateOf(false)
    var busyMessage by mutableStateOf("")
    var snackbarMessage by mutableStateOf<String?>(null)

    var hasBaseAssets by mutableStateOf(false)
    var profiles by mutableStateOf<List<ModProfile>>(emptyList())
    var activeProfile by mutableStateOf(ModProfile())
    var installedMods by mutableStateOf<List<InstalledMod>>(emptyList())
    var resolveReport by mutableStateOf(ResolveReport(emptyList(), emptyList(), emptyList()))
    var conflicts by mutableStateOf<List<AssetConflict>>(emptyList())
    var lastCrash by mutableStateOf<CrashGuardInfo?>(null)
    var logLines by mutableStateOf<List<String>>(emptyList())
    var saveSummaries by mutableStateOf<List<V4SaveSummary>>(emptyList())
    var showInGameOverlay by mutableStateOf(true)

    fun initAndRefresh() {
        storage.ensureLayout()
        BuiltinModsInstaller.installIfMissing(context, storage, overwrite = false)
        refreshAll()
    }

    fun refreshAll(selectedProfileId: String? = null) {
        storage.ensureLayout()
        hasBaseAssets = BaseAssetTools.hasValidBaseAssets(storage.baseDir)
        profiles = storage.listProfiles()
        val targetId = selectedProfileId ?: activeProfile.profileId
        activeProfile = profiles.firstOrNull { it.profileId == targetId }
            ?: profiles.firstOrNull()
            ?: storage.loadProfile("default")
        installedMods = storage.scanInstalledMods()
        resolveReport = DependencyResolver.resolve(installedMods, activeProfile)
        conflicts = DependencyResolver.detectAssetConflicts(resolveReport.orderedLoaded)
        lastCrash = storage.analyzeLastCrash()
        logLines = storage.readLatestLog(400)
        val userDir = File(storage.profileDir(activeProfile.profileId), "userdata")
        saveSummaries = userDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".v4", ignoreCase = true) }
            ?.mapNotNull { BaseAssetTools.inspectV4Save(it) }
            ?.sortedBy { it.fileName }
            ?: emptyList()
    }

    fun selectProfile(profileId: String) {
        refreshAll(profileId)
    }

    fun toggleModEnabled(uniqueId: String, enabled: Boolean) {
        val norm = normalizeModId(uniqueId)
        val currentEnabled = if (activeProfile.enabledMods.isEmpty()) {
            installedMods.map { it.manifest.uniqueId }.toMutableList()
        } else {
            activeProfile.enabledMods.toMutableList()
        }
        currentEnabled.removeAll { normalizeModId(it) == norm }
        if (enabled) currentEnabled.add(uniqueId)

        val updated = activeProfile.copy(enabledMods = currentEnabled)
        storage.saveProfile(updated)
        refreshAll(updated.profileId)
    }

    fun moveModOrder(uniqueId: String, delta: Int) {
        val currentOrder = if (activeProfile.loadOrder.isEmpty()) {
            installedMods.map { it.manifest.uniqueId }.toMutableList()
        } else {
            val base = activeProfile.loadOrder.toMutableList()
            for (m in installedMods) {
                if (base.none { normalizeModId(it) == normalizeModId(m.manifest.uniqueId) }) {
                    base.add(m.manifest.uniqueId)
                }
            }
            base
        }
        val idx = currentOrder.indexOfFirst { normalizeModId(it) == normalizeModId(uniqueId) }
        if (idx < 0) return
        val newIdx = (idx + delta).coerceIn(0, currentOrder.lastIndex)
        if (newIdx == idx) return
        val item = currentOrder.removeAt(idx)
        currentOrder.add(newIdx, item)
        val updated = activeProfile.copy(loadOrder = currentOrder)
        storage.saveProfile(updated)
        refreshAll(updated.profileId)
    }

    fun deleteMod(uniqueId: String) {
        if (storage.deleteMod(uniqueId)) {
            snackbarMessage = "$uniqueId silindi."
            refreshAll()
        }
    }

    fun restoreBuiltinMods() {
        val n = BuiltinModsInstaller.installIfMissing(context, storage, overwrite = true)
        snackbarMessage = "$n yerleşik mod geri yüklendi."
        refreshAll()
    }

    fun disableCrashCulpritAndDismiss() {
        val culprit = lastCrash?.activeMod
        if (!culprit.isNullOrBlank() && culprit != "SMAPI" && culprit != "LuaVM") {
            toggleModEnabled(culprit, false)
            snackbarMessage = "Sorunlu mod ($culprit) devre dışı bırakıldı."
        }
        storage.dismissLastCrash()
        refreshAll()
    }

    fun dismissCrashBanner() {
        storage.dismissLastCrash()
        refreshAll()
    }

    fun loadConfigSchema(mod: InstalledMod): ConfigSchema? = storage.loadConfigSchema(mod)
    fun loadModConfig(modId: String): JsonObject = storage.loadModConfig(activeProfile.profileId, modId)
    fun saveModConfig(modId: String, cfg: JsonObject) {
        storage.saveModConfig(activeProfile.profileId, modId, cfg)
        snackbarMessage = "$modId ayarları kaydedildi."
    }

    fun createProfile(name: String, cloneFromCurrent: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val created = if (cloneFromCurrent) {
            storage.cloneProfile(activeProfile.profileId, clean)
        } else {
            val id = ModStorageManager.sanitizeId(clean).ifBlank { "profile_${System.currentTimeMillis()}" }
            ModProfile(profileId = id, displayName = clean).also { storage.saveProfile(it) }
        }
        snackbarMessage = "Profil oluşturuldu: ${created.displayName}"
        refreshAll(created.profileId)
    }

    fun deleteProfile(profileId: String) {
        if (storage.deleteProfile(profileId)) {
            snackbarMessage = "Profil silindi."
            refreshAll("default")
        } else {
            snackbarMessage = "Varsayılan veya vanilya profil silinemez."
        }
    }

    fun installStudioMod(spec: QuickModSpec) {
        QuickModBuilder.installDirectly(storage, spec)
        toggleModEnabled(ModStorageManager.sanitizeId(spec.uniqueId), true)
        snackbarMessage = "Mod kuruldu ve etkinleştirildi: ${spec.name}"
    }

    suspend fun exportStudioModZip(spec: QuickModSpec, destUri: Uri) = runBusy("Mod paketi dışa aktarılıyor...") {
        context.contentResolver.openOutputStream(destUri)?.use { os ->
            QuickModBuilder.exportToPvzModZip(spec, os)
        }
        snackbarMessage = "${spec.name}.pvzmod kaydedildi!"
    }

    suspend fun installModFromZipUri(uri: Uri) = runBusy("Mod paketi kuruluyor...") {
        val res = context.contentResolver.openInputStream(uri)?.use { input ->
            storage.installModsFromZip(input)
        } ?: Result.failure(IllegalStateException("Dosya açılamadı"))
        res.onSuccess { list ->
            snackbarMessage = "${list.size} mod kuruldu: ${list.joinToString { it.displayName() }}"
        }.onFailure { err ->
            snackbarMessage = "Mod kurulamadı: ${err.message}"
        }
    }

    suspend fun importBaseAssetsFromZip(uri: Uri) = runBusy("Oyun dosyaları (ZIP) içe aktarılıyor...") {
        val baseDir = storage.baseDir.apply { mkdirs() }
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                val buf = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val stripped = stripBasePrefix(entry.name)
                        if (stripped != null && ModStorageManager.isSafeRelativePath(stripped)) {
                            val outFile = File(baseDir, stripped)
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                                while (true) {
                                    val len = zis.read(buf)
                                    if (len <= 0) break
                                    bos.write(buf, 0, len)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        val compat = BaseAssetTools.generateCompatOverridesIfNeeded(baseDir, force = false).getOrDefault(0)
        snackbarMessage = if (compat > 0) {
            "Oyun dosyaları içe aktarıldı ($compat GOTY metin uyumluluk yaması otomatik oluşturuldu)!"
        } else {
            "Oyun dosyaları başarıyla içe aktarıldı!"
        }
    }

    suspend fun importBaseAssetsFromDir(treeUri: Uri) = runBusy("Oyun klasörü içe aktarılıyor...") {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Klasör açılamadı")
        var src = root
        if (root.findFile("main.pak") == null) {
            for (child in root.listFiles()) {
                if (child.isDirectory && child.findFile("main.pak") != null) {
                    src = child
                    break
                }
            }
        }
        copyDocTree(src, storage.baseDir)
        val compat = BaseAssetTools.generateCompatOverridesIfNeeded(storage.baseDir, force = false).getOrDefault(0)
        snackbarMessage = if (compat > 0) {
            "Klasör içe aktarıldı ($compat uyumluluk yaması oluşturuldu)!"
        } else {
            "Oyun klasörü içe aktarıldı!"
        }
    }

    suspend fun runCompatGenerator() = runBusy("Uyumluluk yaması oluşturuluyor...") {
        BaseAssetTools.generateCompatOverridesIfNeeded(storage.baseDir, force = true)
            .onSuccess { count ->
                snackbarMessage = if (count > 0) "$count uyumluluk anahtarı pvz-portable.xml'e yazıldı."
                else "Bu main.pak zaten 1.2.0.1073 uyumlu, ekstra yama gerekmedi."
            }
            .onFailure { snackbarMessage = "Hata: ${it.message}" }
    }

    suspend fun exportProfileSavesZip(destUri: Uri) = runBusy("Kayıtlar yedekleniyor...") {
        val saveDir = File(storage.profileDir(activeProfile.profileId), "userdata")
        if (!saveDir.isDirectory || saveDir.list().isNullOrEmpty()) {
            snackbarMessage = "Bu profilde dışa aktarılacak kayıt yok."
            return@runBusy
        }
        context.contentResolver.openOutputStream(destUri)?.use { os ->
            ZipOutputStream(os).use { zos ->
                addDirToZip(zos, saveDir, "userdata/")
            }
        }
        snackbarMessage = "Kayıt yedeği oluşturuldu."
    }

    suspend fun importProfileSavesZip(uri: Uri) = runBusy("Kayıtlar geri yükleniyor...") {
        val destProfile = storage.profileDir(activeProfile.profileId)
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                val buf = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        var name = entry.name.replace('\\', '/').trimStart('/')
                        if (!name.startsWith("userdata/")) name = "userdata/$name"
                        if (ModStorageManager.isSafeRelativePath(name)) {
                            val outFile = File(destProfile, name)
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                                while (true) {
                                    val len = zis.read(buf)
                                    if (len <= 0) break
                                    bos.write(buf, 0, len)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        snackbarMessage = "Kayıtlar profile aktarıldı!"
    }

    private suspend fun runBusy(msg: String, block: suspend () -> Unit) {
        isBusy = true
        busyMessage = msg
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (t: Throwable) {
            snackbarMessage = "İşlem hatası: ${t.message}"
        } finally {
            isBusy = false
            busyMessage = ""
            refreshAll()
        }
    }

    private fun stripBasePrefix(raw: String): String? {
        val name = raw.replace('\\', '/').trimStart('/')
        val known = listOf("main.pak", "properties/", "Properties/", "data/", "images/", "particles/", "reanim/", "sounds/", "compiled/")
        if (known.any { name.startsWith(it) }) return name
        val slash = name.indexOf('/')
        return if (slash > 0 && slash < name.length - 1) name.substring(slash + 1) else name
    }

    private fun copyDocTree(src: DocumentFile, destDir: File) {
        destDir.mkdirs()
        val buf = ByteArray(8192)
        for (child in src.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                copyDocTree(child, File(destDir, name))
            } else {
                val outFile = File(destDir, name)
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                        while (true) {
                            val len = input.read(buf)
                            if (len <= 0) break
                            bos.write(buf, 0, len)
                        }
                    }
                }
            }
        }
    }

    private fun addDirToZip(zos: ZipOutputStream, dir: File, prefix: String) {
        val buf = ByteArray(8192)
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) {
                addDirToZip(zos, f, "$prefix${f.name}/")
            } else {
                zos.putNextEntry(ZipEntry("$prefix${f.name}"))
                FileInputStream(f).use { fis ->
                    while (true) {
                        val len = fis.read(buf)
                        if (len <= 0) break
                        zos.write(buf, 0, len)
                    }
                }
                zos.closeEntry()
            }
        }
    }
}
