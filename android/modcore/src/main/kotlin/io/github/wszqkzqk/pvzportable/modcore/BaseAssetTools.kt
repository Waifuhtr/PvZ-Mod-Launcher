package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class BaseArchiveExtractReport(
    val extractedFiles: Int,
    val hasValidMainPak: Boolean,
    val hasPropertiesDir: Boolean,
    val compatOverridesGenerated: Int
)

data class PakEntryInfo(
    val originalPath: String,
    val normalizedPath: String,
    val dataOffset: Long,
    val size: Int
)

enum class UiAssetExportScope {
    MAIN_MENU_AND_BANNERS,
    ALL_UI_AND_NOTES
}

object BaseAssetTools {
    fun hasValidBaseAssets(baseDir: File): Boolean {
        val pak = File(baseDir, "main.pak")
        val props = File(baseDir, "properties")
        return pak.isFile && pak.length() > 0L && props.isDirectory
    }

    /**
     * Fast 8-byte header check verifying PopCap PC GOTY XOR-0xF7 main.pak signature (0xC0 0x4A 0xC0 0xBA, ver 0).
     */
    fun isValidGotyPakHeader(header8: ByteArray): Boolean {
        if (header8.size < 8) return false
        val dec = ByteArray(8) { i -> (header8[i].toInt() xor 0xF7).toByte() }
        if (dec[0] != 0xC0.toByte() || dec[1] != 0x4A.toByte() || dec[2] != 0xC0.toByte() || dec[3] != 0xBA.toByte()) {
            return false
        }
        val ver = ByteBuffer.wrap(dec, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        return ver == 0
    }

    fun isValidGotyPakFile(pakFile: File): Boolean {
        if (!pakFile.isFile || pakFile.length() < 16L) return false
        val hdr = ByteArray(8)
        return runCatching {
            FileInputStream(pakFile).use { fis -> fis.read(hdr) == 8 } && isValidGotyPakHeader(hdr)
        }.getOrDefault(false)
    }

    /**
     * Given a list of normalized ZIP entry paths, finds the directory prefix containing main.pak
     * (e.g. "PvZ_GOTY/" or "assets/" or ""). Returns null if no main.pak is present.
     */
    fun findMainPakPrefix(entryNames: Collection<String>): String? {
        val candidates = entryNames
            .map { it.replace('\\', '/').trimStart('/') }
            .filter { path ->
                val lower = path.lowercase()
                lower == "main.pak" || lower.endsWith("/main.pak")
            }
            .sortedBy { it.length }
        val first = candidates.firstOrNull() ?: return null
        val idx = first.lastIndexOf('/')
        return if (idx < 0) "" else first.substring(0, idx + 1)
    }

    /**
     * Inspects a ZIP/APK/OBB archive file without extracting everything to verify whether it contains
     * a real PC GOTY XOR-0xF7 main.pak (+ properties/).
     */
    fun archiveContainsValidGotyPak(archiveFile: File): Boolean {
        if (!archiveFile.isFile) return false
        return runCatching {
            ZipFile(archiveFile).use { zf ->
                val entries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
                val pakEntry = entries.firstOrNull {
                    val low = it.name.replace('\\', '/').lowercase()
                    low == "main.pak" || low.endsWith("/main.pak")
                } ?: return@use false
                val hdr = ByteArray(8)
                zf.getInputStream(pakEntry).use { it.read(hdr) == 8 } && isValidGotyPakHeader(hdr)
            }
        }.getOrDefault(false)
    }

    /**
     * Extracts main.pak and properties/ (plus any sibling base asset dirs) from an arbitrary-depth
     * ZIP/APK/OBB archive file into destBaseDir, verifying the GOTY main.pak signature.
     */
    fun extractBaseAssetsFromArchiveFile(archiveFile: File, destBaseDir: File): Result<BaseArchiveExtractReport> = runCatching {
        val allowedRoots = setOf("main.pak", "properties", "data", "images", "particles", "reanim", "sounds", "compiled")
        var count = 0
        ZipFile(archiveFile).use { zf ->
            val allEntries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
            val prefix = findMainPakPrefix(allEntries.map { it.name })
                ?: throw IllegalStateException("Arşiv içinde main.pak bulunamadı.")
            val prefixLower = prefix.lowercase()

            // Verify main.pak header BEFORE writing anything into destBaseDir
            val pakEntry = allEntries.first {
                it.name.replace('\\', '/').trimStart('/').lowercase() == "${prefixLower}main.pak"
            }
            val hdr = ByteArray(8)
            val hdrOk = zf.getInputStream(pakEntry).use { it.read(hdr) == 8 } && isValidGotyPakHeader(hdr)
            if (!hdrOk) {
                throw IllegalStateException("Arşivdeki main.pak PC GOTY Edition (XOR-0xF7) formatında değil.")
            }

            destBaseDir.mkdirs()
            val buf = ByteArray(16384)
            for (entry in allEntries) {
                val norm = entry.name.replace('\\', '/').trimStart('/')
                if (prefixLower.isNotEmpty() && !norm.lowercase().startsWith(prefixLower)) continue
                var rel = norm.substring(prefix.length)
                if (rel.isEmpty() || !ModStorageManager.isSafeRelativePath(rel)) continue
                val topSeg = rel.substringBefore('/').lowercase()
                if (topSeg !in allowedRoots) continue
                // Normalize Properties/ -> properties/ for case-sensitive Linux/Android filesystems
                if (rel.startsWith("Properties/")) rel = "properties/" + rel.substring("Properties/".length)
                if (rel.equals("MAIN.PAK", ignoreCase = true)) rel = "main.pak"

                val outFile = File(destBaseDir, rel)
                outFile.parentFile?.mkdirs()
                zf.getInputStream(entry).use { input ->
                    BufferedOutputStream(FileOutputStream(outFile)).use { bos ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            bos.write(buf, 0, n)
                        }
                    }
                }
                count++
            }
        }
        val compat = generateCompatOverridesIfNeeded(destBaseDir, force = false).getOrDefault(0)
        BaseArchiveExtractReport(
            extractedFiles = count,
            hasValidMainPak = isValidGotyPakFile(File(destBaseDir, "main.pak")),
            hasPropertiesDir = File(destBaseDir, "properties").isDirectory,
            compatOverridesGenerated = compat
        )
    }

    /**
     * Stream-based fallback (copies to a temp file so ZipFile can perform depth-agnostic validation + extraction).
     */
    fun extractBaseAssetsFromStream(input: InputStream, destBaseDir: File, tempDir: File): Result<BaseArchiveExtractReport> {
        tempDir.mkdirs()
        val tmp = File.createTempFile("pvz_base_import_", ".zip", tempDir)
        return try {
            BufferedOutputStream(FileOutputStream(tmp)).use { bos ->
                val buf = ByteArray(16384)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    bos.write(buf, 0, n)
                }
            }
            extractBaseAssetsFromArchiveFile(tmp, destBaseDir)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            tmp.delete()
        }
    }

    /**
     * Kotlin port of scripts/make-compat-overrides.py:
     * Reads properties/LawnStrings.txt directly from XOR-0xF7 main.pak and generates
     * properties/pvz-portable.xml when Steam 1.2.0.1096 / localized GOTY keys are detected.
     */
    fun generateCompatOverridesIfNeeded(baseDir: File, force: Boolean = false): Result<Int> {
        val pakFile = File(baseDir, "main.pak")
        val outXml = File(baseDir, "properties/pvz-portable.xml")
        if (!pakFile.isFile) return Result.failure(IllegalStateException("main.pak bulunamadı"))
        if (outXml.exists() && !force) return Result.success(0)

        return runCatching {
            val strings = loadStringsFromPak(pakFile)
            val required = listOf("RESTART_LEVEL_BUTTON", "NOT_ENCOUNTERED_YET_DESCRIPTION", "CRAZY_DAVE_1700")
            if (required.any { it !in strings }) {
                // Already 1.2.0.1073 EN or doesn't require override
                return@runCatching 0
            }
            val overrides = buildOverrides(strings)
            if (overrides.isEmpty()) return@runCatching 0
            outXml.parentFile?.mkdirs()
            val sb = StringBuilder("<Properties>\n")
            for ((k, v) in overrides) {
                sb.append("    <String id=\"").append(k).append("\">")
                    .append(encodeXmlValue(v)).append("</String>\n")
            }
            sb.append("</Properties>\n")
            outXml.writeText(sb.toString(), Charsets.UTF_8)
            overrides.size
        }
    }

    private fun readXor(raf: RandomAccessFile, size: Int): ByteArray {
        val buf = ByteArray(size)
        raf.readFully(buf)
        for (i in buf.indices) buf[i] = (buf[i].toInt() xor 0xF7).toByte()
        return buf
    }

    /**
     * Lists all file entries inside a PC GOTY XOR-0xF7 main.pak without decoding file bodies.
     */
    fun listPakEntries(pakFile: File): List<PakEntryInfo> {
        RandomAccessFile(pakFile, "r").use { raf ->
            val (entries, _) = readPakDirectoryTable(raf)
            return entries
        }
    }

    /**
     * Reads only the entries from a PC GOTY XOR-0xF7 main.pak that satisfy [filter],
     * returning a map keyed by normalized lowercase path -> (PakEntryInfo, decoded bytes).
     */
    fun readPakEntries(
        pakFile: File,
        filter: (PakEntryInfo) -> Boolean
    ): LinkedHashMap<String, Pair<PakEntryInfo, ByteArray>> {
        val result = linkedMapOf<String, Pair<PakEntryInfo, ByteArray>>()
        RandomAccessFile(pakFile, "r").use { raf ->
            val (entries, dataBaseOffset) = readPakDirectoryTable(raf)
            for (entry in entries) {
                if (!filter(entry)) continue
                if (entry.size < 0) continue
                raf.seek(dataBaseOffset + entry.dataOffset)
                val data = if (entry.size == 0) ByteArray(0) else readXor(raf, entry.size)
                result[entry.normalizedPath] = entry to data
            }
        }
        return result
    }

    private fun readPakDirectoryTable(raf: RandomAccessFile): Pair<List<PakEntryInfo>, Long> {
        val sig = readXor(raf, 4)
        require(sig.contentEquals(byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte()))) {
            "Geçersiz main.pak imzası"
        }
        val ver = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
        require(ver == 0) { "Desteklenmeyen main.pak sürümü: $ver" }

        val entries = mutableListOf<PakEntryInfo>()
        var dataOffset = 0L
        while (true) {
            val flags = readXor(raf, 1)[0].toInt() and 0xFF
            if ((flags and 0x80) != 0) break
            val nameWidth = readXor(raf, 1)[0].toInt() and 0xFF
            val origName = String(readXor(raf, nameWidth), Charsets.UTF_8)
                .replace('\\', '/')
                .trimStart('/')
            val size = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
            readXor(raf, 8) // timestamp
            entries += PakEntryInfo(
                originalPath = origName,
                normalizedPath = origName.lowercase(),
                dataOffset = dataOffset,
                size = size
            )
            dataOffset += size.toLong() and 0xFFFFFFFFL
        }
        return entries to raf.filePointer
    }

    /**
     * Parses PopCap properties/resources.xml to map extensionless lowercase image paths
     * (e.g. "images/selectorscreen_options1") to their explicit extensionless alphaimage paths
     * (e.g. "images/selectorscreen_options1_").
     */
    fun parseResourcesAlphaMap(xmlText: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        var currentDir = ""
        val tagRegex = Regex("""<(SetDefaults|Image|Resources)\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
        val attrRegex = Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*=\s*"([^"]*)"""")

        fun normalizeAssetBase(dir: String, rawPath: String): String {
            var p = rawPath.trim().replace('\\', '/').trimStart('/')
            if (dir.isNotEmpty() && !p.lowercase().startsWith("$dir/")) {
                p = "$dir/$p"
            }
            val slash = p.lastIndexOf('/')
            val dot = p.lastIndexOf('.')
            if (dot > slash) p = p.substring(0, dot)
            return p.lowercase()
        }

        for (match in tagRegex.findAll(xmlText)) {
            val tagName = match.groupValues[1].lowercase()
            val attrText = match.groupValues[2]
            val attrs = mutableMapOf<String, String>()
            for (am in attrRegex.findAll(attrText)) {
                attrs[am.groupValues[1].lowercase()] = am.groupValues[2]
            }
            when (tagName) {
                "resources" -> currentDir = ""
                "setdefaults" -> {
                    attrs["path"]?.let { p ->
                        currentDir = p.trim().replace('\\', '/').trim('/')
                    }
                }
                "image" -> {
                    val path = attrs["path"]?.takeIf { it.isNotBlank() } ?: continue
                    val alpha = attrs["alphaimage"]?.takeIf { it.isNotBlank() } ?: continue
                    map[normalizeAssetBase(currentDir, path)] = normalizeAssetBase(currentDir, alpha)
                }
            }
        }
        return map
    }

    /**
     * Returns true if a PAK path is an editable UI/menu/banner graphic (or its sibling alpha mask)
     * suitable for the user's custom Turkish/localized graphic mod template.
     */
    fun isEditableUiAssetPath(
        path: String,
        scope: UiAssetExportScope = UiAssetExportScope.MAIN_MENU_AND_BANNERS
    ): Boolean {
        val norm = path.replace('\\', '/').trimStart('/').lowercase()
        val ext = norm.substringAfterLast('.', "")
        if (ext !in setOf("png", "jpg", "jpeg", "gif")) return false

        val slash = norm.lastIndexOf('/')
        if (slash < 0) return false
        val dir = norm.substring(0, slash)
        if (dir != "reanim" && dir != "images") return false

        val fileName = norm.substring(slash + 1)
        val stem = fileName.substringBeforeLast('.')
        val cleanStem = stem.trim('_')
        if (cleanStem.isEmpty()) return false

        val isBannerOrLogo = cleanStem.startsWith("startready") ||
            cleanStem.startsWith("startset") ||
            cleanStem.startsWith("startplant") ||
            cleanStem.startsWith("finalwave") ||
            cleanStem.startsWith("hugewave") ||
            cleanStem.startsWith("zombieswon") ||
            cleanStem.startsWith("pvz_logo") ||
            cleanStem == "titlescreen"
        if (isBannerOrLogo) return true

        val isSelector = cleanStem.startsWith("selectorscreen")
        if (scope == UiAssetExportScope.MAIN_MENU_AND_BANNERS) {
            if (!isSelector) return false
            val bgExcluded = setOf(
                "selectorscreen_bg",
                "selectorscreen_bg_center",
                "selectorscreen_bg_left",
                "selectorscreen_bg_right",
                "selectorscreen_leaves",
                "selectorscreen_flower1",
                "selectorscreen_flower2",
                "selectorscreen_flower3"
            )
            if (cleanStem in bgExcluded) return false
            if (cleanStem.startsWith("selectorscreen_cloud") || cleanStem.contains("_shadow")) return false
            return true
        }

        // ALL_UI_AND_NOTES: includes all SelectorScreen assets + ZombieNotes + Almanac/Store/Options/SeedChooser UI
        if (isSelector) return true
        return cleanStem.startsWith("zombienote") ||
            cleanStem.startsWith("zombiefinalnote") ||
            cleanStem.startsWith("almanac_") ||
            cleanStem.startsWith("store_") ||
            cleanStem.startsWith("seedchooser_") ||
            cleanStem.startsWith("options_") ||
            cleanStem.startsWith("awardscreen") ||
            cleanStem.startsWith("challengescreen") ||
            cleanStem.startsWith("button_") ||
            cleanStem.startsWith("dialog_") ||
            cleanStem.startsWith("credits_") ||
            cleanStem.startsWith("upsell")
    }

    private fun loadStringsFromPak(pakFile: File): Map<String, String> {
        RandomAccessFile(pakFile, "r").use { raf ->
            val sig = readXor(raf, 4)
            require(sig.contentEquals(byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte()))) {
                "Geçersiz main.pak imzası"
            }
            val ver = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
            require(ver == 0) { "Desteklenmeyen main.pak sürümü: $ver" }

            val records = mutableMapOf<String, Pair<Long, Int>>()
            var dataOffset = 0L
            while (true) {
                val flags = readXor(raf, 1)[0].toInt() and 0xFF
                if ((flags and 0x80) != 0) break
                val nameWidth = readXor(raf, 1)[0].toInt() and 0xFF
                val name = String(readXor(raf, nameWidth), Charsets.UTF_8).replace('\\', '/').lowercase()
                val size = ByteBuffer.wrap(readXor(raf, 4)).order(ByteOrder.LITTLE_ENDIAN).int
                readXor(raf, 8) // timestamp
                records[name] = dataOffset to size
                dataOffset += size
            }
            val entry = records["properties/lawnstrings.txt"]
                ?: error("main.pak içinde properties/LawnStrings.txt bulunamadı")
            raf.seek(raf.filePointer + entry.first)
            val rawBytes = readXor(raf, entry.second)
            val text = when {
                rawBytes.size >= 2 && rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xFE.toByte() ->
                    String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16LE)
                rawBytes.size >= 2 && rawBytes[0] == 0xFE.toByte() && rawBytes[1] == 0xFF.toByte() ->
                    String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16BE)
                else -> String(rawBytes, Charsets.UTF_8).removePrefix("\uFEFF")
            }
            val map = linkedMapOf<String, String>()
            val regex = Regex("""\[([^\]]+)]""")
            val matches = regex.findAll(text).toList()
            for (i in matches.indices) {
                val m = matches[i]
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
                val key = m.groupValues[1].trim().uppercase()
                map[key] = text.substring(m.range.last + 1, end).trim().replace("\r", "")
            }
            return map
        }
    }

    internal fun buildOverrides(strings: Map<String, String>): Map<String, String> {
        var sellPrice = strings["CRAZY_DAVE_1700"] ?: return emptyMap()
        if ("{SELL_PRICE}" in sellPrice && "{SELL_PRICE}0" !in sellPrice) {
            sellPrice = sellPrice.replaceFirst("{SELL_PRICE}", "{SELL_PRICE}0")
        }
        val out = linkedMapOf(
            "RESTART_LEVEL" to (strings["RESTART_LEVEL_BUTTON"] ?: ""),
            "NOT_ENCOUNTERED_YET" to (strings["NOT_ENCOUNTERED_YET_DESCRIPTION"] ?: ""),
            "CRAZY_DAVE_1700" to sellPrice
        )
        val headers = strings.keys.filter { it.endsWith("_DESCRIPTION_HEADER") }.sorted()
        for (hk in headers) {
            val dk = hk.removeSuffix("_HEADER")
            val desc = strings[dk] ?: continue
            out[dk] = if (dk == "ZOMBONI_DESCRIPTION") {
                desc.replace("{SHORTLINE}\n", "")
            } else {
                strings[hk] + "\n" + desc
            }
        }
        return out
    }

    internal fun encodeXmlValue(value: String): String {
        val sb = StringBuilder(value.length + 16)
        var prevSpace = false
        for (ch in value) {
            if (ch == ' ') {
                if (prevSpace) {
                    sb.append("&nbsp;")
                    continue
                }
                prevSpace = true
                sb.append(' ')
            } else {
                prevSpace = false
                when (ch) {
                    '<' -> sb.append("&lt;")
                    '&' -> sb.append("&amp;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '\'' -> sb.append("&apos;")
                    '\n' -> sb.append("&cr;")
                    else -> sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    fun inspectV4Save(file: File): V4SaveSummary? {
        if (!file.isFile || file.length() < 24) return null
        val bytes = file.readBytes()
        val magic = String(bytes, 0, 10, Charsets.US_ASCII)
        if (magic != "PVZP_SAVE4") return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val payloadSize = bb.getInt(16)
        val payloadCrc = bb.getInt(20).toLong() and 0xFFFFFFFFL
        if (payloadSize < 0 || 24 + payloadSize > bytes.size) return null

        val crc = CRC32().apply { update(bytes, 24, payloadSize) }.value
        val chunks = mutableListOf<Int>()
        val modIds = mutableListOf<String>()
        var pos = 24
        val end = 24 + payloadSize
        while (pos + 8 <= end) {
            val type = bb.getInt(pos)
            val len = bb.getInt(pos + 4)
            pos += 8
            if (len < 0 || pos + len > end) break
            chunks += type
            if (type == 100 && len > 0) {
                runCatching {
                    val txt = String(bytes, pos, len, Charsets.UTF_8)
                    val obj = Json.parseToJsonElement(txt).jsonObject
                    obj["mods"]?.jsonArray?.forEach { m ->
                        m.jsonObject["id"]?.jsonPrimitive?.content?.let { modIds += it }
                    }
                }
            }
            pos += len
        }
        return V4SaveSummary(file.name, file.length(), crc == payloadCrc, chunks, modIds)
    }
}
