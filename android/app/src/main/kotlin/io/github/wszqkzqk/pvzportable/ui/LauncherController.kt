package io.github.wszqkzqk.pvzportable.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import io.github.wszqkzqk.pvzportable.game.AssetSourceKind
import io.github.wszqkzqk.pvzportable.game.BaseAssetScanner
import io.github.wszqkzqk.pvzportable.game.BuiltinModsInstaller
import io.github.wszqkzqk.pvzportable.game.DetectedAssetSource
import io.github.wszqkzqk.pvzportable.game.DeviceAssetScanResult
import io.github.wszqkzqk.pvzportable.game.UiAssetsExporter
import io.github.wszqkzqk.pvzportable.modcore.AssetConflict
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.ConfigSchema
import io.github.wszqkzqk.pvzportable.modcore.CrashGuardInfo
import io.github.wszqkzqk.pvzportable.modcore.DependencyResolver
import io.github.wszqkzqk.pvzportable.modcore.InstalledMod
import io.github.wszqkzqk.pvzportable.modcore.LogExportTools
import io.github.wszqkzqk.pvzportable.modcore.LogShareMetadata
import io.github.wszqkzqk.pvzportable.modcore.ModPreflightValidator
import io.github.wszqkzqk.pvzportable.modcore.ModProfile
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import io.github.wszqkzqk.pvzportable.modcore.ModUrlDownloader
import io.github.wszqkzqk.pvzportable.modcore.QuickModBuilder
import io.github.wszqkzqk.pvzportable.modcore.QuickModSpec
import io.github.wszqkzqk.pvzportable.modcore.ResolveReport
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import io.github.wszqkzqk.pvzportable.modcore.V4SaveSummary
import io.github.wszqkzqk.pvzportable.modcore.normalizeModId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    var lastScanResult by mutableStateOf<DeviceAssetScanResult?>(null)
    var preflightState by mutableStateOf(LaunchPreflightUiState())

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

    fun disableMods(uniqueIds: Collection<String>) {
        if (uniqueIds.isEmpty()) return
        val dropSet = uniqueIds.map { normalizeModId(it) }.toSet()
        val currentEnabled = if (activeProfile.enabledMods.isEmpty()) {
            installedMods.map { it.manifest.uniqueId }.toMutableList()
        } else {
            activeProfile.enabledMods.toMutableList()
        }
        currentEnabled.removeAll { normalizeModId(it) in dropSet }
        val updated = activeProfile.copy(enabledMods = currentEnabled)
        storage.saveProfile(updated)
        refreshAll(updated.profileId)
    }

    suspend fun startPreflightAndLaunch(
        safeMode: Boolean,
        vanillaMode: Boolean,
        onLaunchReady: (safeMode: Boolean, vanillaMode: Boolean, excludedModIds: List<String>) -> Unit
    ) {
        if (vanillaMode || safeMode || activeProfile.vanillaMode || activeProfile.safeMode) {
            preflightState = LaunchPreflightUiState(
                active = true,
                running = true,
                percent = 30,
                stageTitle = if (vanillaMode || activeProfile.vanillaMode) "Saf Vanilya başlatılıyor..." else "Güvenli Mod başlatılıyor...",
                logs = listOf("[SMAPI] Temel oyun dosyaları doğrulanıyor...")
            )
            val baseOk = withContext(Dispatchers.IO) { BaseAssetTools.hasValidBaseAssets(storage.baseDir) }
            if (!baseOk) {
                preflightState = preflightState.copy(
                    running = false,
                    percent = 100,
                    stageTitle = "Temel oyun dosyaları eksik!",
                    logs = preflightState.logs + "[ERROR] main.pak veya properties/ bulunamadı."
                )
                return
            }
            preflightState = preflightState.copy(
                percent = 100,
                stageTitle = "Hazır! Oyun açılıyor...",
                logs = preflightState.logs + "[OK] Doğrulama tamamlandı."
            )
            delay(280)
            preflightState = LaunchPreflightUiState()
            onLaunchReady(safeMode, vanillaMode, emptyList())
            return
        }

        preflightState = LaunchPreflightUiState(
            active = true,
            running = true,
            percent = 2,
            stageTitle = "SMAPI ön-denetim başlatılıyor...",
            logs = emptyList(),
            safeMode = safeMode,
            vanillaMode = vanillaMode
        )

        val capturedSteps = mutableListOf<io.github.wszqkzqk.pvzportable.modcore.PreflightProgress>()
        val report = withContext(Dispatchers.IO) {
            val r = ModPreflightValidator.runPreflight(storage, activeProfile) { step ->
                capturedSteps += step
            }
            // Persist latest preflight log next to smapi logs so diagnostic ZIP includes it
            runCatching {
                storage.logsDir.mkdirs()
                File(storage.logsDir, "smapi-preflight.log").writeText(r.logLines.joinToString("\n") + "\n")
            }
            r
        }

        // Stream progress smoothly so user sees "% — şu modlar yükleniyor..." like SMAPI
        val accLogs = mutableListOf<String>()
        val stepDelayMs = if (capturedSteps.size > 20) 45L else 75L
        for (step in capturedSteps) {
            accLogs += step.logLine
            preflightState = preflightState.copy(
                percent = step.percent,
                stageTitle = step.stageTitle,
                currentModName = step.currentModName,
                logs = accLogs.toList()
            )
            delay(stepDelayMs)
        }

        preflightState = preflightState.copy(
            running = false,
            percent = 100,
            currentModName = null,
            report = report,
            stageTitle = if (report.hasErrors) "Bazı modlarda hatalar ile karşılaşıldı" else "Tüm modlar doğrulandı!"
        )

        if (!report.hasErrors) {
            delay(480)
            preflightState = LaunchPreflightUiState()
            onLaunchReady(safeMode, vanillaMode, emptyList())
        }
    }

    fun continueLaunchWithoutBrokenMods(
        persistDisableInProfile: Boolean,
        onLaunchReady: (safeMode: Boolean, vanillaMode: Boolean, excludedModIds: List<String>) -> Unit
    ) {
        val state = preflightState
        val failedIds = state.report?.failedModIds.orEmpty()
        if (persistDisableInProfile && failedIds.isNotEmpty()) {
            disableMods(failedIds)
            snackbarMessage = "${failedIds.size} hatalı mod profilde devre dışı bırakıldı."
        }
        preflightState = LaunchPreflightUiState()
        onLaunchReady(state.safeMode, state.vanillaMode, failedIds)
    }

    fun dismissPreflight() {
        preflightState = LaunchPreflightUiState()
    }

    private fun buildLogMetadata(): LogShareMetadata {
        val appVer = runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            pi.versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
        return LogShareMetadata(
            appVersion = appVer,
            deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64"})",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    fun shareSingleLog(filteredLines: List<String>? = null) {
        runCatching {
            val shareDir = File(context.cacheDir, "shared_logs").apply { mkdirs() }
            val outFile = File(shareDir, "pvz-smapi-${LogExportTools.timestampSlug()}.log")
            LogExportTools.writeSingleLogTo(storage, outFile, filteredLines)
            launchAndroidShareSheet(outFile, "text/plain", "PvZ-SMAPI Logunu Paylaş")
        }.onFailure { err ->
            snackbarMessage = "Log paylaşılamadı: ${err.message}"
        }
    }

    fun shareLogsZip() {
        runCatching {
            val shareDir = File(context.cacheDir, "shared_logs").apply { mkdirs() }
            val outFile = File(shareDir, "pvz-smapi-logs-${LogExportTools.timestampSlug()}.zip")
            FileOutputStream(outFile).use { fos ->
                LogExportTools.writeDiagnosticsZip(storage, activeProfile, fos, buildLogMetadata())
            }
            launchAndroidShareSheet(outFile, "application/zip", "PvZ-SMAPI Log Paketini Paylaş (ZIP)")
        }.onFailure { err ->
            snackbarMessage = "ZIP log paketi paylaşılamadı: ${err.message}"
        }
    }

    suspend fun exportSingleLogUri(destUri: Uri, filteredLines: List<String>? = null) =
        runBusy("SMAPI log dosyası kaydediliyor...") {
            val tempFile = File(context.cacheDir, "shared_logs/export_single.log")
            LogExportTools.writeSingleLogTo(storage, tempFile, filteredLines)
            context.contentResolver.openOutputStream(destUri)?.use { os ->
                tempFile.inputStream().use { it.copyTo(os) }
            } ?: error("Dosya yazılamadı")
            snackbarMessage = "SMAPI log dosyası kaydedildi."
        }

    suspend fun exportLogsZipUri(destUri: Uri) =
        runBusy("SMAPI tanı ZIP paketi oluşturuluyor...") {
            var count = 0
            context.contentResolver.openOutputStream(destUri)?.use { os ->
                count = LogExportTools.writeDiagnosticsZip(storage, activeProfile, os, buildLogMetadata())
            } ?: error("ZIP dosyası yazılamadı")
            snackbarMessage = "$count dosyalı SMAPI log paketi (.zip) kaydedildi."
        }

    private fun launchAndroidShareSheet(file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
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

    suspend fun exportEditableUiAssetsTemplate(destUri: Uri, scope: UiAssetExportScope) =
        runBusy(
            when (scope) {
                UiAssetExportScope.PLANTS_ONLY -> "main.pak'tan bitki sprite parçaları ve AI şablonları dışa aktarılıyor..."
                UiAssetExportScope.PLANTS_AND_ZOMBIES -> "main.pak'tan bitki + zombi sprite parçaları dışa aktarılıyor..."
                else -> "main.pak'tan düzenlenebilir UI görselleri şeffaf PNG'ye çevriliyor..."
            }
        ) {
            val res = context.contentResolver.openOutputStream(destUri)?.use { os ->
                UiAssetsExporter.exportEditableUiAssetsModTemplate(context, storage.baseDir, os, scope)
            } ?: Result.failure(IllegalStateException("Çıktı dosyası oluşturulamadı"))
            res.onSuccess { report ->
                val plantNote = if (report.mappedPlantCount > 0) " (${report.mappedPlantCount} bitki haritalandı + AI rehberi eklendi)" else ""
                snackbarMessage = "${report.exportedPngCount} şeffaf PNG (${report.mergedAlphaCount} alpha birleştirildi)$plantNote dışa aktarıldı!"
            }.onFailure { err ->
                snackbarMessage = "Görseller dışa aktarılamadı: ${err.message}"
            }
        }

    suspend fun installModFromZipUri(uri: Uri) = runBusy("Mod paketi kuruluyor...") {
        val res = context.contentResolver.openInputStream(uri)?.use { input ->
            storage.installModsFromZip(input)
        } ?: Result.failure(IllegalStateException("Dosya açılamadı"))
        res.onSuccess { list ->
            list.forEach { toggleModEnabledInStorage(it.uniqueId, true) }
            snackbarMessage = "${list.size} mod kuruldu ve etkinleştirildi: ${list.joinToString { it.displayName() }}"
        }.onFailure { err ->
            snackbarMessage = "Mod kurulamadı: ${err.message}"
        }
    }

    suspend fun installModFromUrl(rawUrl: String) = runBusy("Bağlantı çözümleniyor...") {
        val tempDir = File(context.cacheDir, "mod_downloads")
        val res = ModUrlDownloader.downloadAndInstall(
            rawUrl = rawUrl,
            storage = storage,
            tempDir = tempDir,
            onStatus = { status -> busyMessage = status }
        )
        res.onSuccess { info ->
            info.installedManifests.forEach { toggleModEnabledInStorage(it.uniqueId, true) }
            val kb = (info.bytesDownloaded / 1024L).coerceAtLeast(1L)
            snackbarMessage = "${info.installedManifests.size} mod indirildi ($kb KB): " +
                info.installedManifests.joinToString { it.displayName() }
        }.onFailure { err ->
            snackbarMessage = "İndirme/kurulum hatası: ${err.message}"
        }
    }

    suspend fun scanDeviceForBaseAssets() = runBusy("Cihazda PvZ verileri taranıyor...") {
        lastScanResult = BaseAssetScanner.scanDeviceQuick(context, storage)
    }

    suspend fun scanFolderForBaseAssets(treeUri: Uri) = runBusy("Seçilen klasör derinlemesine taranıyor...") {
        val found = BaseAssetScanner.scanDocumentTree(context, treeUri, maxDepth = 3)
        if (found.size == 1) {
            lastScanResult = null
            importDetectedSourceInternal(found[0])
        } else if (found.isNotEmpty()) {
            lastScanResult = DeviceAssetScanResult(
                candidates = found,
                notes = listOf("${found.size} adet olası PvZ oyun kaynağı bulundu. İçe aktarmak istediğini seç:")
            )
        } else {
            lastScanResult = DeviceAssetScanResult(
                candidates = emptyList(),
                notes = listOf("Seçilen klasörde (ve 3 alt dizin içinde) geçerli PC GOTY main.pak veya PvZ arşivi bulunamadı.")
            )
        }
    }

    suspend fun importDetectedAssetSource(source: DetectedAssetSource) = runBusy("Seçilen kaynak içe aktarılıyor: ${source.label}...") {
        importDetectedSourceInternal(source)
        lastScanResult = null
    }

    private fun importDetectedSourceInternal(source: DetectedAssetSource) {
        val baseDir = storage.baseDir.apply { mkdirs() }
        when (source.kind) {
            AssetSourceKind.LOCAL_DIR -> {
                val srcDir = source.localFile ?: error("Kaynak klasör bulunamadı")
                copyLocalBaseDir(srcDir, baseDir)
                val compat = BaseAssetTools.generateCompatOverridesIfNeeded(baseDir, force = false).getOrDefault(0)
                snackbarMessage = if (compat > 0) "Oyun dosyaları aktarıldı ($compat GOTY uyumluluk yaması eklendi)!"
                else "Oyun dosyaları başarıyla aktarıldı!"
            }
            AssetSourceKind.LOCAL_ARCHIVE -> {
                val arc = source.localFile ?: error("Kaynak arşiv bulunamadı")
                val report = BaseAssetTools.extractBaseAssetsFromArchiveFile(arc, baseDir).getOrThrow()
                snackbarMessage = "Arşivden ${report.extractedFiles} dosya aktarıldı" +
                    if (report.compatOverridesGenerated > 0) " (+${report.compatOverridesGenerated} uyumluluk yaması)!" else "!"
            }
            AssetSourceKind.DOC_DIR -> {
                val doc = source.docFile
                    ?: source.docUri?.let { DocumentFile.fromTreeUri(context, it) }
                    ?: error("Klasör açılamadı")
                copyDocTree(doc, baseDir)
                val compat = BaseAssetTools.generateCompatOverridesIfNeeded(baseDir, force = false).getOrDefault(0)
                snackbarMessage = if (compat > 0) "Klasörden oyun dosyaları aktarıldı ($compat uyumluluk yaması)!"
                else "Klasörden oyun dosyaları aktarıldı!"
            }
            AssetSourceKind.DOC_ARCHIVE -> {
                val uri = source.docUri ?: error("Arşiv URI'si eksik")
                val tempDir = File(context.cacheDir, "base_import")
                val report = context.contentResolver.openInputStream(uri)?.use { input ->
                    BaseAssetTools.extractBaseAssetsFromStream(input, baseDir, tempDir)
                }?.getOrThrow() ?: error("Arşiv açılamadı")
                snackbarMessage = "Arşivden ${report.extractedFiles} dosya aktarıldı" +
                    if (report.compatOverridesGenerated > 0) " (+${report.compatOverridesGenerated} uyumluluk yaması)!" else "!"
            }
        }
    }

    private fun toggleModEnabledInStorage(uniqueId: String, enabled: Boolean) {
        val prof = storage.loadProfile(activeProfile.profileId)
        val norm = normalizeModId(uniqueId)
        if (prof.enabledMods.isEmpty()) return // Empty means "all mods enabled"
        val updatedList = prof.enabledMods.toMutableList()
        updatedList.removeAll { normalizeModId(it) == norm }
        if (enabled) updatedList.add(uniqueId)
        storage.saveProfile(prof.copy(enabledMods = updatedList))
    }

    private fun copyLocalBaseDir(srcDir: File, destDir: File) {
        val allowed = setOf("main.pak", "properties", "data", "images", "particles", "reanim", "sounds", "compiled")
        srcDir.listFiles()?.forEach { child ->
            val low = child.name.lowercase()
            if (low !in allowed) return@forEach
            val targetName = if (low == "properties") "properties" else if (low == "main.pak") "main.pak" else child.name
            val dest = File(destDir, targetName)
            if (child.isDirectory) {
                child.copyRecursively(dest, overwrite = true)
            } else {
                dest.parentFile?.mkdirs()
                child.copyTo(dest, overwrite = true)
            }
        }
    }

    suspend fun importBaseAssetsFromZip(uri: Uri) = runBusy("Oyun dosyaları (ZIP/APK/OBB) doğrulanıyor ve aktarılıyor...") {
        val baseDir = storage.baseDir.apply { mkdirs() }
        val tempDir = File(context.cacheDir, "base_import")
        val res = context.contentResolver.openInputStream(uri)?.use { input ->
            BaseAssetTools.extractBaseAssetsFromStream(input, baseDir, tempDir)
        } ?: Result.failure(IllegalStateException("Dosya açılamadı"))

        res.onSuccess { report ->
            snackbarMessage = if (report.compatOverridesGenerated > 0) {
                "${report.extractedFiles} oyun dosyası aktarıldı (${report.compatOverridesGenerated} GOTY uyumluluk yaması otomatik oluşturuldu)!"
            } else {
                "${report.extractedFiles} oyun dosyası başarıyla aktarıldı!"
            }
        }.onFailure { err ->
            snackbarMessage = "İçe aktarılamadı: ${err.message}"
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

    private fun copyDocTree(src: DocumentFile, destDir: File) {
        destDir.mkdirs()
        val buf = ByteArray(16384)
        for (child in src.listFiles()) {
            val rawName = child.name ?: continue
            val name = when {
                rawName.equals("properties", ignoreCase = true) -> "properties"
                rawName.equals("main.pak", ignoreCase = true) -> "main.pak"
                else -> rawName
            }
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
