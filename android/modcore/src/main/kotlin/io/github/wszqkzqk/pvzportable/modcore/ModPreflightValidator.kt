package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

enum class PreflightSeverity {
    INFO,
    WARNING,
    ERROR
}

data class PreflightIssue(
    val modId: String,
    val modName: String,
    val file: String,
    val severity: PreflightSeverity,
    val message: String
)

data class ModPreflightResult(
    val mod: InstalledMod?,
    val modId: String,
    val modName: String,
    val version: String,
    val ok: Boolean,
    val issues: List<PreflightIssue>
) {
    val errorCount: Int get() = issues.count { it.severity == PreflightSeverity.ERROR }
    val warningCount: Int get() = issues.count { it.severity == PreflightSeverity.WARNING }
}

data class PreflightProgress(
    val percent: Int,
    val stageTitle: String,
    val currentModName: String? = null,
    val logLine: String
)

data class PreflightReport(
    val baseAssetsOk: Boolean,
    val passedMods: List<InstalledMod>,
    val failedMods: List<ModPreflightResult>,
    val warningMods: List<ModPreflightResult>,
    val conflicts: List<AssetConflict>,
    val logLines: List<String>,
    val totalCheckedCount: Int
) {
    val hasErrors: Boolean get() = !baseAssetsOk || failedMods.isNotEmpty()
    val failedModIds: List<String> get() = failedMods.map { it.modId }.distinct()
}

/**
 * SMAPI-style pre-launch mod verifier.
 * Validates base assets, broken mod folders, dependencies/conflicts, JSON packs,
 * config schemas, referenced assets, and Lua syntax / known bad API calls before :game launches.
 */
object ModPreflightValidator {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val validPatchActions = setOf("load", "editimage", "editdata", "editstrings")

    fun runPreflight(
        storage: ModStorageManager,
        profile: ModProfile,
        onProgress: (PreflightProgress) -> Unit = {}
    ): PreflightReport {
        val logs = mutableListOf<String>()
        val failed = mutableListOf<ModPreflightResult>()
        val warned = mutableListOf<ModPreflightResult>()
        val passed = mutableListOf<InstalledMod>()

        fun emit(percent: Int, stage: String, modName: String?, msg: String) {
            logs += msg
            onProgress(PreflightProgress(percent.coerceIn(0, 100), stage, modName, msg))
        }

        emit(3, "Temel oyun dosyaları denetleniyor...", null, "[SMAPI] PvZ-SMAPI başlatma öncesi denetim başlatıldı (Profil: ${profile.displayName})")
        storage.ensureLayout()

        val baseOk = BaseAssetTools.hasValidBaseAssets(storage.baseDir)
        if (!baseOk) {
            emit(100, "Temel oyun dosyaları eksik!", null, "[ERROR] main.pak veya properties/ bulunamadı!")
            return PreflightReport(
                baseAssetsOk = false,
                passedMods = emptyList(),
                failedMods = emptyList(),
                warningMods = emptyList(),
                conflicts = emptyList(),
                logLines = logs,
                totalCheckedCount = 0
            )
        }
        emit(10, "Temel oyun dosyaları hazır", null, "[INFO] Temel oyun dosyaları doğrulandı (main.pak + properties/).")

        // Detect broken mod directories whose manifest.json fails to parse
        emit(16, "Mod klasörleri taranıyor...", null, "[INFO] Kurulu mod klasörleri taranıyor...")
        val brokenFolderIssues = scanBrokenManifestFolders(storage.modsDir)
        for (res in brokenFolderIssues) {
            failed += res
            res.issues.forEach { issue ->
                emit(20, "Bozuk manifest tespit edildi", res.modName, "[ERROR] ${res.modName}: ${issue.file} -> ${issue.message}")
            }
        }

        val installed = storage.scanInstalledMods()
        emit(25, "Bağımlılık ve çakışmalar çözülüyor...", null, "[INFO] ${installed.size} geçerli manifest bulundu, bağımlılıklar çözülüyor...")

        val resolveReport = DependencyResolver.resolve(installed, profile)
        for (entry in resolveReport.skipped) {
            if (entry.status != ResolveStatus.DISABLED) {
                val mod = entry.mod
                val issue = PreflightIssue(
                    modId = mod.manifest.uniqueId,
                    modName = mod.manifest.displayName(),
                    file = "manifest.json",
                    severity = PreflightSeverity.ERROR,
                    message = entry.reason.ifBlank { "Bağımlılık veya çakışma hatası (${entry.status})" }
                )
                failed += ModPreflightResult(
                    mod = mod,
                    modId = mod.manifest.uniqueId,
                    modName = mod.manifest.displayName(),
                    version = mod.manifest.version,
                    ok = false,
                    issues = listOf(issue)
                )
                emit(30, "Bağımlılık/Çakışma uyarısı", mod.manifest.displayName(), "[ERROR] ${mod.manifest.displayName()}: ${issue.message}")
            }
        }

        val candidates = resolveReport.orderedLoaded.map { it.mod }
        if (candidates.isEmpty()) {
            emit(100, "Denetim tamamlandı", null, "[INFO] Aktif mod yok veya tümü atlandı.")
            return PreflightReport(
                baseAssetsOk = true,
                passedMods = emptyList(),
                failedMods = failed,
                warningMods = warned,
                conflicts = emptyList(),
                logLines = logs,
                totalCheckedCount = brokenFolderIssues.size + resolveReport.skipped.count { it.status != ResolveStatus.DISABLED }
            )
        }

        val total = candidates.size
        candidates.forEachIndexed { idx, mod ->
            val pct = 32 + ((idx + 1) * 60 / total)
            val displayName = mod.manifest.displayName()
            emit(pct - 1, "Modlar kontrol ediliyor (${idx + 1}/$total)...", displayName, "[INFO] Denetleniyor: $displayName v${mod.manifest.version} (${mod.manifest.uniqueId})")

            val issues = validateSingleMod(mod, storage, profile.profileId)
            val hasErr = issues.any { it.severity == PreflightSeverity.ERROR }
            val hasWarn = issues.any { it.severity == PreflightSeverity.WARNING }

            if (hasErr) {
                failed += ModPreflightResult(
                    mod = mod,
                    modId = mod.manifest.uniqueId,
                    modName = displayName,
                    version = mod.manifest.version,
                    ok = false,
                    issues = issues
                )
                issues.filter { it.severity == PreflightSeverity.ERROR }.forEach { iss ->
                    emit(pct, "Hata tespit edildi: $displayName", displayName, "[ERROR] $displayName (${iss.file}): ${iss.message}")
                }
            } else {
                passed += mod
                if (hasWarn) {
                    warned += ModPreflightResult(
                        mod = mod,
                        modId = mod.manifest.uniqueId,
                        modName = displayName,
                        version = mod.manifest.version,
                        ok = true,
                        issues = issues
                    )
                    issues.filter { it.severity == PreflightSeverity.WARNING }.forEach { iss ->
                        emit(pct, "Uyarı: $displayName", displayName, "[WARN] $displayName (${iss.file}): ${iss.message}")
                    }
                } else {
                    emit(pct, "Doğrulandı: $displayName", displayName, "[OK] $displayName hazır.")
                }
            }
        }

        emit(96, "Varlık çakışmaları kontrol ediliyor...", null, "[INFO] Aktif modlar arası dosya çakışmaları denetleniyor...")
        val passedEntries = resolveReport.orderedLoaded.filter { e -> passed.any { it.manifest.uniqueId == e.mod.manifest.uniqueId } }
        val conflicts = DependencyResolver.detectAssetConflicts(passedEntries)
        for (c in conflicts) {
            emit(98, "Dosya örtüşmesi", c.winnerModId, "[WARN] Örtüşme: ${c.virtualPath} (kazanan: ${c.winnerModId})")
        }

        val finalMsg = if (failed.isEmpty()) {
            "[SMAPI] Tüm denetimler temiz! ${passed.size} mod yüklenmeye hazır."
        } else {
            "[WARN] Bazı modlarda hatalar ile karşılaşıldı: ${failed.size} hatalı, ${passed.size} sağlam mod."
        }
        emit(100, if (failed.isEmpty()) "Başlatmaya hazır!" else "Bazı modlarda hatalar ile karşılaşıldı", null, finalMsg)

        return PreflightReport(
            baseAssetsOk = true,
            passedMods = passed,
            failedMods = failed,
            warningMods = warned,
            conflicts = conflicts,
            logLines = logs,
            totalCheckedCount = total + brokenFolderIssues.size + resolveReport.skipped.count { it.status != ResolveStatus.DISABLED }
        )
    }

    private fun scanBrokenManifestFolders(modsDir: File): List<ModPreflightResult> {
        val broken = mutableListOf<ModPreflightResult>()
        modsDir.listFiles()?.forEach { child ->
            if (!child.isDirectory || child.name.startsWith(".")) return@forEach
            val mf = File(child, "manifest.json")
            if (!mf.isFile) return@forEach
            val parsed = runCatching { json.decodeFromString<ModManifest>(mf.readText()) }
            parsed.onFailure { ex ->
                val msg = ex.message?.lineSequence()?.firstOrNull()?.take(180) ?: "JSON ayrıştırma hatası"
                broken += ModPreflightResult(
                    mod = null,
                    modId = child.name,
                    modName = child.name,
                    version = "?",
                    ok = false,
                    issues = listOf(
                        PreflightIssue(
                            modId = child.name,
                            modName = child.name,
                            file = "manifest.json",
                            severity = PreflightSeverity.ERROR,
                            message = "Bozuk manifest.json: $msg"
                        )
                    )
                )
            }
        }
        return broken
    }

    internal fun validateSingleMod(
        mod: InstalledMod,
        storage: ModStorageManager,
        profileId: String
    ): List<PreflightIssue> {
        val issues = mutableListOf<PreflightIssue>()
        val modDir = File(mod.rootPath)
        val modId = mod.manifest.uniqueId
        val modName = mod.manifest.displayName()

        if (!modDir.isDirectory) {
            issues += PreflightIssue(modId, modName, "klasör", PreflightSeverity.ERROR, "Mod klasörü diskte bulunamadı.")
            return issues
        }

        if (modId.isBlank()) {
            issues += PreflightIssue(modId, modName, "manifest.json", PreflightSeverity.ERROR, "UniqueID alanı boş olamaz.")
        }
        if (SemVer.parse(mod.manifest.version) == null) {
            issues += PreflightIssue(modId, modName, "manifest.json", PreflightSeverity.WARNING, "Geçersiz SemVer sürümü: '${mod.manifest.version}'")
        }

        // 1. Validate config_schema.json & saved profile config
        val schemaName = mod.manifest.configSchema.ifBlank { "config_schema.json" }
        val schemaFile = File(modDir, schemaName)
        if (mod.manifest.configSchema.isNotBlank() && !schemaFile.isFile) {
            issues += PreflightIssue(modId, modName, schemaName, PreflightSeverity.ERROR, "Manifest'te belirtilen ayar şeması dosyası bulunamadı.")
        } else if (schemaFile.isFile) {
            runCatching { json.decodeFromString<ConfigSchema>(schemaFile.readText()) }.onFailure { ex ->
                issues += PreflightIssue(modId, modName, schemaName, PreflightSeverity.ERROR, "Ayar şeması JSON hatası: ${shortErr(ex)}")
            }
        }

        val savedCfg = File(storage.profileDir(profileId), "configs/${normalizeModId(modId)}.json")
        if (savedCfg.isFile) {
            runCatching { json.parseToJsonElement(savedCfg.readText()) }.onFailure { ex ->
                issues += PreflightIssue(modId, modName, savedCfg.name, PreflightSeverity.WARNING, "Kayıtlı profil ayarı bozuk (varsayılana döner): ${shortErr(ex)}")
            }
        }

        // 2. Validate i18n JSON files if present
        val i18nDir = File(modDir, "i18n")
        if (i18nDir.isDirectory) {
            i18nDir.listFiles { f -> f.isFile && f.name.endsWith(".json", ignoreCase = true) }?.forEach { lf ->
                runCatching { json.parseToJsonElement(lf.readText()) }.onFailure { ex ->
                    issues += PreflightIssue(modId, modName, "i18n/${lf.name}", PreflightSeverity.ERROR, "Dil dosyası JSON hatası: ${shortErr(ex)}")
                }
            }
        }

        // 3. Validate content.json if specified or present
        val contentName = mod.manifest.contentFile.ifBlank { "content.json" }
        val contentFile = File(modDir, contentName)
        if (mod.manifest.contentFile.isNotBlank() && !contentFile.isFile) {
            issues += PreflightIssue(modId, modName, contentName, PreflightSeverity.ERROR, "Manifest'te belirtilen içerik paketi bulunamadı.")
        } else if (contentFile.isFile) {
            validateContentJson(modId, modName, modDir, contentFile, issues)
        }

        // 4. Validate EntryLua / main.lua
        val luaName = mod.manifest.entryLua.ifBlank { "main.lua" }
        val luaFile = File(modDir, luaName)
        if (mod.manifest.entryLua.isNotBlank() && !luaFile.isFile) {
            issues += PreflightIssue(modId, modName, luaName, PreflightSeverity.ERROR, "Manifest'te belirtilen Lua dosyası bulunamadı.")
        } else if (luaFile.isFile) {
            validateLuaScript(modId, modName, luaName, luaFile.readText(), issues)
        }

        return issues
    }

    private fun validateContentJson(
        modId: String,
        modName: String,
        modDir: File,
        contentFile: File,
        issues: MutableList<PreflightIssue>
    ) {
        val root = runCatching { json.parseToJsonElement(contentFile.readText()) }.getOrElse { ex ->
            issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "JSON sözdizimi hatası: ${shortErr(ex)}")
            return
        }
        val obj = root as? JsonObject
        if (obj == null) {
            issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "content.json kök öğesi bir JSON nesnesi ({...}) olmalıdır.")
            return
        }

        val changes = obj["Changes"]
        if (changes == null) return
        val arr = changes as? JsonArray
        if (arr == null) {
            issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "'Changes' alanı bir dizi ([...]) olmalıdır.")
            return
        }

        arr.forEachIndexed { idx, el ->
            val ch = el as? JsonObject
            if (ch == null) {
                issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "Changes[$idx] geçerli bir JSON nesnesi değil.")
                return@forEachIndexed
            }
            val action = ch["Action"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val target = ch["Target"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (action.isBlank() || action.lowercase() !in validPatchActions) {
                issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "Changes[$idx] geçersiz Action: '$action'")
            }
            if (target.isBlank()) {
                issues += PreflightIssue(modId, modName, contentFile.name, PreflightSeverity.ERROR, "Changes[$idx] Target alanı eksik.")
            }

            // Check FromFile existence for Load / EditImage
            val fromFile = ch["FromFile"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if ((action.equals("Load", ignoreCase = true) || action.equals("EditImage", ignoreCase = true)) && fromFile.isNotBlank() && !fromFile.contains("{{")) {
                if (!modLocalAssetExists(modDir, fromFile)) {
                    issues += PreflightIssue(
                        modId,
                        modName,
                        contentFile.name,
                        PreflightSeverity.ERROR,
                        "Changes[$idx] kaynak dosyası eksik: '$fromFile'"
                    )
                }
            }

            // Check custom plant/zombie/projectile local sprite references inside Entries
            if (action.equals("EditData", ignoreCase = true) && target.startsWith("Data/", ignoreCase = true)) {
                val entries = ch["Entries"] as? JsonObject
                entries?.forEach { (entryKey, entryVal) ->
                    val entryObj = entryVal as? JsonObject ?: return@forEach
                    val spriteObj = entryObj["spriteSheet"] as? JsonObject
                    val sheetImg = spriteObj?.get("image")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (sheetImg.isNotBlank() && !sheetImg.contains("{{") && !modLocalAssetExists(modDir, sheetImg)) {
                        issues += PreflightIssue(
                            modId,
                            modName,
                            contentFile.name,
                            PreflightSeverity.ERROR,
                            "$entryKey spriteSheet.image dosyası eksik: '$sheetImg'"
                        )
                    }
                    val iconImg = entryObj["icon"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (iconImg.isNotBlank() && !iconImg.contains("{{") && !modLocalAssetExists(modDir, iconImg)) {
                        issues += PreflightIssue(
                            modId,
                            modName,
                            contentFile.name,
                            PreflightSeverity.WARNING,
                            "$entryKey icon dosyası eksik: '$iconImg'"
                        )
                    }
                }
            }
        }
    }

    private fun modLocalAssetExists(modDir: File, relPath: String): Boolean {
        val clean = relPath.replace('\\', '/').trimStart('/')
        if (!ModStorageManager.isSafeRelativePath(clean)) return false
        if (File(modDir, clean).isFile) return true
        if (File(modDir, "assets/$clean").isFile) return true
        if (clean.startsWith("assets/", ignoreCase = true)) {
            val stripped = clean.substring(7)
            if (File(modDir, "assets/$stripped").isFile) return true
        }
        return false
    }

    /**
     * Pure-Kotlin Lua static checker:
     * - Strips comments & strings accurately (including long brackets [[...]] and [=[...]=])
     * - Detects unclosed strings / long comments
     * - Verifies (), [], {} bracket balance with line numbers
     * - Verifies block keyword balance (function/if/for/while/repeat vs end/until)
     * - Catches known invalid LawnAPI calls (e.g. mod.config.get / mod.ui.showToast)
     */
    internal fun validateLuaScript(
        modId: String,
        modName: String,
        fileName: String,
        source: String,
        issues: MutableList<PreflightIssue>
    ) {
        val n = source.length
        var i = 0
        var line = 1

        data class Delim(val ch: Char, val line: Int)
        val delims = ArrayDeque<Delim>()
        val tokens = mutableListOf<Pair<String, Int>>()

        fun matchLongBracketLevel(pos: Int): Int {
            if (pos >= n || source[pos] != '[') return -1
            var j = pos + 1
            while (j < n && source[j] == '=') j++
            return if (j < n && source[j] == '[') j - pos - 1 else -1
        }

        fun consumeLongBracket(startPos: Int, level: Int): Int {
            val closing = "]" + "=".repeat(level) + "]"
            var j = startPos + level + 2
            while (j < n) {
                if (source[j] == '\n') line++
                if (source.startsWith(closing, j)) {
                    return j + closing.length
                }
                j++
            }
            return -1
        }

        val strippedCode = StringBuilder(n)

        while (i < n) {
            val c = source[i]
            if (c == '\n') {
                line++
                strippedCode.append('\n')
                i++
                continue
            }

            // Comments: -- or --[[ ... ]]
            if (c == '-' && i + 1 < n && source[i + 1] == '-') {
                val lvl = matchLongBracketLevel(i + 2)
                if (lvl >= 0) {
                    val startLine = line
                    val endIdx = consumeLongBracket(i + 2, lvl)
                    if (endIdx < 0) {
                        issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $startLine: Kapanmamış çok satırlı yorum (--[[).")
                        return
                    }
                    i = endIdx
                } else {
                    while (i < n && source[i] != '\n') i++
                }
                strippedCode.append(' ')
                continue
            }

            // Long strings [[ ... ]]
            val strLvl = matchLongBracketLevel(i)
            if (strLvl >= 0) {
                val startLine = line
                val endIdx = consumeLongBracket(i, strLvl)
                if (endIdx < 0) {
                    issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $startLine: Kapanmamış çok satırlı metin ([[).")
                    return
                }
                i = endIdx
                // Emit a safe non-dot token placeholder so preceding `..` concat never looks like `.field` before `end`
                strippedCode.append(" 0 ")
                continue
            }

            // Quoted strings "..." or '...'
            if (c == '"' || c == '\'') {
                val quote = c
                val startLine = line
                i++
                var closed = false
                while (i < n) {
                    val sc = source[i]
                    if (sc == '\\') {
                        if (i + 1 < n && source[i + 1] == '\n') line++
                        i += 2
                        continue
                    }
                    if (sc == '\n') {
                        issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $startLine: Kapanmamış metin tırnağı ($quote).")
                        return
                    }
                    if (sc == quote) {
                        closed = true
                        i++
                        break
                    }
                    i++
                }
                if (!closed) {
                    issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $startLine: Kapanmamış metin tırnağı ($quote).")
                    return
                }
                strippedCode.append(" 0 ")
                continue
            }

            // Brackets
            if (c == '(' || c == '[' || c == '{') {
                delims.addLast(Delim(c, line))
                strippedCode.append(c)
                i++
                continue
            }
            if (c == ')' || c == ']' || c == '}') {
                val expected = when (c) {
                    ')' -> '('
                    ']' -> '['
                    else -> '{'
                }
                val top = delims.removeLastOrNull()
                if (top == null || top.ch != expected) {
                    issues += PreflightIssue(
                        modId,
                        modName,
                        fileName,
                        PreflightSeverity.ERROR,
                        "Satır $line: Beklenmeyen '$c' kapanışı" +
                            if (top != null) " (Satır ${top.line}'deki '${top.ch}' ile uyuşmuyor)." else "."
                    )
                    return
                }
                strippedCode.append(c)
                i++
                continue
            }

            // Identifiers / keywords
            if (c.isLetter() || c == '_') {
                val start = i
                while (i < n && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                val word = source.substring(start, i)
                // Ignore field/method access after single '.' or ':', but NEVER after '..' concat operator
                var idxPrev = strippedCode.length - 1
                while (idxPrev >= 0 && strippedCode[idxPrev].isWhitespace()) idxPrev--
                val isSingleDot = idxPrev >= 0 && strippedCode[idxPrev] == '.' &&
                    !(idxPrev > 0 && strippedCode[idxPrev - 1] == '.')
                val isColon = idxPrev >= 0 && strippedCode[idxPrev] == ':'
                if (!isSingleDot && !isColon) {
                    tokens += word to line
                }
                strippedCode.append(word)
                continue
            }

            strippedCode.append(c)
            i++
        }

        if (delims.isNotEmpty()) {
            val unclosed = delims.last()
            issues += PreflightIssue(
                modId,
                modName,
                fileName,
                PreflightSeverity.ERROR,
                "Satır ${unclosed.line}: Kapanmamış '${unclosed.ch}' parantezi."
            )
            return
        }

        // Block keyword balance check
        val blockStack = ArrayDeque<Pair<String, Int>>()
        var pendingLoopHeader = false
        for ((tok, tokLine) in tokens) {
            when (tok) {
                "function" -> blockStack.addLast("function" to tokLine)
                "if" -> blockStack.addLast("if" to tokLine)
                "for", "while" -> {
                    blockStack.addLast(tok to tokLine)
                    pendingLoopHeader = true
                }
                "do" -> {
                    val topKind = blockStack.lastOrNull()?.first
                    if (pendingLoopHeader && (topKind == "for" || topKind == "while")) {
                        pendingLoopHeader = false
                    } else {
                        blockStack.addLast("do" to tokLine)
                    }
                }
                "repeat" -> blockStack.addLast("repeat" to tokLine)
                "until" -> {
                    val top = blockStack.removeLastOrNull()
                    if (top == null || top.first != "repeat") {
                        issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $tokLine: Eşleşmeyen 'until' anahtar kelimesi.")
                        return
                    }
                }
                "end" -> {
                    val top = blockStack.removeLastOrNull()
                    if (top == null || top.first == "repeat") {
                        issues += PreflightIssue(modId, modName, fileName, PreflightSeverity.ERROR, "Satır $tokLine: Fazla veya eşleşmeyen 'end'.")
                        return
                    }
                }
                else -> {
                    if (tok == "then") pendingLoopHeader = false
                }
            }
        }
        if (blockStack.isNotEmpty()) {
            val unclosed = blockStack.last()
            val expectedClose = if (unclosed.first == "repeat") "until" else "end"
            issues += PreflightIssue(
                modId,
                modName,
                fileName,
                PreflightSeverity.ERROR,
                "Satır ${unclosed.second}: '${unclosed.first}' bloğu için '$expectedClose' eksik."
            )
            return
        }

        // Known invalid LawnAPI calls (stripped of comments & strings so no false positives)
        val cleanStr = strippedCode.toString()
        if (Regex("""\bmod\s*\.\s*config\s*[\.:]\s*get\s*\(""").containsMatchIn(cleanStr)) {
            issues += PreflightIssue(
                modId,
                modName,
                fileName,
                PreflightSeverity.ERROR,
                "Geçersiz API çağrısı: 'mod.config.get(...)' mevcut değil — doğrudan 'mod.config[\"anahtar\"]' tablosunu kullanın."
            )
        }
        if (Regex("""\bmod\s*\.\s*ui\s*\.\s*showToast\s*\(""").containsMatchIn(cleanStr)) {
            issues += PreflightIssue(
                modId,
                modName,
                fileName,
                PreflightSeverity.ERROR,
                "Geçersiz API çağrısı: 'mod.ui.showToast(...)' mevcut değil — 'mod.board.displayAdvice(...)' kullanın."
            )
        }
        if (Regex("""\b(os\s*\.\s*execute|io\s*\.\s*popen|package\s*\.\s*loadlib)\b""").containsMatchIn(cleanStr)) {
            issues += PreflightIssue(
                modId,
                modName,
                fileName,
                PreflightSeverity.WARNING,
                "Sandbox tarafından engellenen çağrı tespit edildi (os.execute / io.popen / package.loadlib)."
            )
        }
    }

    private fun shortErr(ex: Throwable): String =
        ex.message?.lineSequence()?.firstOrNull()?.take(180) ?: ex.javaClass.simpleName
}
