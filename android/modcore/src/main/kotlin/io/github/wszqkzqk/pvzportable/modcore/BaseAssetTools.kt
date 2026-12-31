package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater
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
    ALL_UI_AND_NOTES,
    PLANTS_ONLY,
    PLANTS_AND_ZOMBIES
}

data class PlantAssetCatalogEntry(
    val plantKey: String,
    val turkishName: String,
    val englishName: String,
    val reanimPath: String,
    val filePrefixes: List<String>
)

data class ReanimParsedInfo(
    val imageBases: Set<String>,
    val animTracks: List<String>
)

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
     * Complete catalog of all 49 Almanac plants (+ Zen Garden Sprout and plant Sun/Fire effects)
     * with their exact PopCap .reanim paths from Reanimator.cpp and filename prefixes.
     */
    val PLANT_CATALOG: List<PlantAssetCatalogEntry> = listOf(
        PlantAssetCatalogEntry("peashooter", "Bezelye Atar", "Peashooter", "reanim/peashootersingle.reanim", listOf("peashooter")),
        PlantAssetCatalogEntry("sunflower", "Ayçiçeği", "Sunflower", "reanim/sunflower.reanim", listOf("sunflower")),
        PlantAssetCatalogEntry("cherry_bomb", "Kiraz Bombası", "Cherry Bomb", "reanim/cherrybomb.reanim", listOf("cherrybomb")),
        PlantAssetCatalogEntry("wall_nut", "Ceviz Duvar", "Wall-nut", "reanim/wallnut.reanim", listOf("wallnut")),
        PlantAssetCatalogEntry("potato_mine", "Patates Mayını", "Potato Mine", "reanim/potatomine.reanim", listOf("potatomine")),
        PlantAssetCatalogEntry("snow_pea", "Kar Bezelyesi", "Snow Pea", "reanim/snowpea.reanim", listOf("snowpea")),
        PlantAssetCatalogEntry("chomper", "Oburluk Çiçeği", "Chomper", "reanim/chomper.reanim", listOf("chomper")),
        PlantAssetCatalogEntry("repeater", "Çift Atar", "Repeater", "reanim/peashooter.reanim", listOf("peashooter", "repeater")),
        PlantAssetCatalogEntry("puff_shroom", "Puf Mantarı", "Puff-shroom", "reanim/puffshroom.reanim", listOf("puffshroom")),
        PlantAssetCatalogEntry("sun_shroom", "Güneş Mantarı", "Sun-shroom", "reanim/sunshroom.reanim", listOf("sunshroom")),
        PlantAssetCatalogEntry("fume_shroom", "Duman Mantarı", "Fume-shroom", "reanim/fumeshroom.reanim", listOf("fumeshroom")),
        PlantAssetCatalogEntry("grave_buster", "Mezar Yiyen", "Grave Buster", "reanim/gravebuster.reanim", listOf("gravebuster")),
        PlantAssetCatalogEntry("hypno_shroom", "Hipnoz Mantarı", "Hypno-shroom", "reanim/hypnoshroom.reanim", listOf("hypnoshroom")),
        PlantAssetCatalogEntry("scaredy_shroom", "Korkak Mantar", "Scaredy-shroom", "reanim/scaredyshroom.reanim", listOf("scaredyshroom")),
        PlantAssetCatalogEntry("ice_shroom", "Buz Mantarı", "Ice-shroom", "reanim/iceshroom.reanim", listOf("iceshroom")),
        PlantAssetCatalogEntry("doom_shroom", "Kıyamet Mantarı", "Doom-shroom", "reanim/doomshroom.reanim", listOf("doomshroom")),
        PlantAssetCatalogEntry("lily_pad", "Nilüfer Yaprağı", "Lily Pad", "reanim/lilypad.reanim", listOf("lilypad")),
        PlantAssetCatalogEntry("squash", "Ezici Kabak", "Squash", "reanim/squash.reanim", listOf("squash")),
        PlantAssetCatalogEntry("threepeater", "Üçlü Atar", "Threepeater", "reanim/threepeater.reanim", listOf("threepeater")),
        PlantAssetCatalogEntry("tangle_kelp", "Yosun Tuzağı", "Tangle Kelp", "reanim/tanglekelp.reanim", listOf("tanglekelp")),
        PlantAssetCatalogEntry("jalapeno", "Acı Biber", "Jalapeno", "reanim/jalapeno.reanim", listOf("jalapeno", "fire_")),
        PlantAssetCatalogEntry("spikeweed", "Diken Otu", "Spikeweed", "reanim/caltrop.reanim", listOf("caltrop", "spikeweed")),
        PlantAssetCatalogEntry("torchwood", "Meşale Kütüğü", "Torchwood", "reanim/torchwood.reanim", listOf("torchwood", "firepea")),
        PlantAssetCatalogEntry("tall_nut", "Uzun Ceviz", "Tall-nut", "reanim/tallnut.reanim", listOf("tallnut")),
        PlantAssetCatalogEntry("sea_shroom", "Deniz Mantarı", "Sea-shroom", "reanim/seashroom.reanim", listOf("seashroom")),
        PlantAssetCatalogEntry("plantern", "Fener Bitkisi", "Plantern", "reanim/plantern.reanim", listOf("plantern")),
        PlantAssetCatalogEntry("cactus", "Kaktüs", "Cactus", "reanim/cactus.reanim", listOf("cactus")),
        PlantAssetCatalogEntry("blover", "Rüzgar Yoncası", "Blover", "reanim/blover.reanim", listOf("blover")),
        PlantAssetCatalogEntry("split_pea", "Çift Yönlü Bezelye", "Split Pea", "reanim/splitpea.reanim", listOf("splitpea")),
        PlantAssetCatalogEntry("starfruit", "Yıldız Meyvesi", "Starfruit", "reanim/starfruit.reanim", listOf("starfruit")),
        PlantAssetCatalogEntry("pumpkin", "Balkabağı Kalkanı", "Pumpkin", "reanim/pumpkin.reanim", listOf("pumpkin")),
        PlantAssetCatalogEntry("magnet_shroom", "Mıknatıs Mantar", "Magnet-shroom", "reanim/magnetshroom.reanim", listOf("magnetshroom")),
        PlantAssetCatalogEntry("cabbage_pult", "Lahana Mancınığı", "Cabbage-pult", "reanim/cabbagepult.reanim", listOf("cabbagepult")),
        PlantAssetCatalogEntry("flower_pot", "Çiçek Saksısı", "Flower Pot", "reanim/pot.reanim", listOf("pot_", "flowerpot")),
        PlantAssetCatalogEntry("kernel_pult", "Mısır Mancınığı", "Kernel-pult", "reanim/cornpult.reanim", listOf("cornpult", "kernelpult")),
        PlantAssetCatalogEntry("coffee_bean", "Kahve Çekirdeği", "Coffee Bean", "reanim/coffeebean.reanim", listOf("coffeebean")),
        PlantAssetCatalogEntry("garlic", "Sarımsak", "Garlic", "reanim/garlic.reanim", listOf("garlic")),
        PlantAssetCatalogEntry("umbrella_leaf", "Şemsiye Yaprak", "Umbrella Leaf", "reanim/umbrellaleaf.reanim", listOf("umbrellaleaf")),
        PlantAssetCatalogEntry("marigold", "Kadife Çiçeği", "Marigold", "reanim/marigold.reanim", listOf("marigold")),
        PlantAssetCatalogEntry("melon_pult", "Karpuz Mancınığı", "Melon-pult", "reanim/melonpult.reanim", listOf("melonpult")),
        PlantAssetCatalogEntry("gatling_pea", "Makineli Bezelye", "Gatling Pea", "reanim/gatlingpea.reanim", listOf("gatlingpea")),
        PlantAssetCatalogEntry("twin_sunflower", "İkiz Ayçiçeği", "Twin Sunflower", "reanim/twinsunflower.reanim", listOf("twinsunflower")),
        PlantAssetCatalogEntry("gloom_shroom", "Kasvet Mantarı", "Gloom-shroom", "reanim/gloomshroom.reanim", listOf("gloomshroom")),
        PlantAssetCatalogEntry("cattail", "Kedi Kuyruğu", "Cattail", "reanim/cattail.reanim", listOf("cattail")),
        PlantAssetCatalogEntry("winter_melon", "Kış Karpuzu", "Winter Melon", "reanim/wintermelon.reanim", listOf("wintermelon")),
        PlantAssetCatalogEntry("gold_magnet", "Altın Mıknatıs", "Gold Magnet", "reanim/goldmagnet.reanim", listOf("goldmagnet")),
        PlantAssetCatalogEntry("spikerock", "Diken Kayası", "Spikerock", "reanim/spikerock.reanim", listOf("spikerock")),
        PlantAssetCatalogEntry("cob_cannon", "Mısır Topu", "Cob Cannon", "reanim/cobcannon.reanim", listOf("cobcannon")),
        PlantAssetCatalogEntry("imitater", "Taklitçi", "Imitater", "reanim/imitater.reanim", listOf("imitater")),
        PlantAssetCatalogEntry("sprout", "Zen Bahçesi Filizi", "Zen Garden Sprout", "reanim/zengarden_sprout.reanim", listOf("zengarden_sprout")),
        PlantAssetCatalogEntry("sun_effect", "Güneş & Alev Efektleri", "Sun & Fire Effects", "reanim/sun.reanim", listOf("sun1", "sun2", "sun3", "firepea", "fire_"))
    )

    private val allPlantReanimPrefixes: List<String> = PLANT_CATALOG
        .flatMap { it.filePrefixes }
        .distinct()

    private val plantExtraImagePrefixes: List<String> = listOf(
        "projectile", "pea_particles", "snowpea_particles", "seedpacket",
        "sun", "fireball", "crater", "plantshadow", "puffshroom",
        "ice_", "butter", "cabbage", "melon", "wintermelon", "cobcannon",
        "cornpult", "wallnut", "tallnut", "pumpkin", "garlic", "shroom"
    )

    private val zombieAssetPrefixes: List<String> = listOf(
        "zombie", "zombatar", "gargantuar", "zamboni", "catapult", "dolphin",
        "bobsled", "digger", "pogo", "bungi", "snorkle", "balloon",
        "polevault", "jackbox", "yeti", "boss", "cone", "bucket",
        "screendoor", "football", "newspaper", "brain"
    )

    /**
     * Parses a PopCap .reanim XML or compiled zlib .reanim.compiled (magic 0xDEADFED4) blob
     * to extract all referenced image base paths (reanim/<name>, images/<name>) and animation track names.
     */
    fun parseReanimBytes(rawBytes: ByteArray): ReanimParsedInfo {
        if (rawBytes.isEmpty()) return ReanimParsedInfo(emptySet(), emptyList())
        val payload: ByteArray = if (rawBytes.size >= 8) {
            val hdr = ByteBuffer.wrap(rawBytes, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
            val cookie = hdr.int
            val expectedSize = hdr.int
            if (cookie == 0xDEADFED4.toInt() && expectedSize in 1..(16 * 1024 * 1024)) {
                decompressZlib(rawBytes, 8, rawBytes.size - 8) ?: rawBytes
            } else {
                rawBytes
            }
        } else {
            rawBytes
        }

        val ascii = String(payload, Charsets.ISO_8859_1)
        val imageBases = linkedSetOf<String>()
        val reanimImgRegex = Regex("""IMAGE_REANIM_([A-Za-z0-9_]+)""")
        for (m in reanimImgRegex.findAll(ascii)) {
            val stem = m.groupValues[1].lowercase()
            imageBases += "reanim/$stem"
            imageBases += "images/$stem"
        }
        val plainImgRegex = Regex("""IMAGE_(?!REANIM_)([A-Za-z0-9_]+)""")
        for (m in plainImgRegex.findAll(ascii)) {
            val stem = m.groupValues[1].lowercase()
            imageBases += "images/$stem"
            imageBases += "particles/$stem"
        }

        val animTracks = Regex("""\banim_[a-z0-9_]+\b""", RegexOption.IGNORE_CASE)
            .findAll(ascii)
            .map { it.value.lowercase() }
            .distinct()
            .sorted()
            .toList()

        return ReanimParsedInfo(imageBases = imageBases, animTracks = animTracks)
    }

    private fun decompressZlib(src: ByteArray, offset: Int, length: Int): ByteArray? = runCatching {
        val inflater = Inflater()
        try {
            inflater.setInput(src, offset, length)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }.getOrNull()

    /**
     * Reads (width, height) directly from a PNG's 24-byte IHDR header without decoding pixel data.
     */
    fun readPngDimensions(pngBytes: ByteArray): Pair<Int, Int>? {
        if (pngBytes.size < 24) return null
        if (pngBytes[0] != 0x89.toByte() || pngBytes[1] != 0x50.toByte() ||
            pngBytes[2] != 0x4E.toByte() || pngBytes[3] != 0x47.toByte()
        ) return null
        val bb = ByteBuffer.wrap(pngBytes, 16, 8).order(ByteOrder.BIG_ENDIAN)
        val w = bb.int
        val h = bb.int
        return if (w > 0 && h > 0) w to h else null
    }

    /**
     * Returns true if a PAK path is an editable UI, plant, or zombie graphic (or its sibling alpha mask)
     * matching [scope].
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

        if (scope == UiAssetExportScope.PLANTS_ONLY || scope == UiAssetExportScope.PLANTS_AND_ZOMBIES) {
            val isPlantReanim = dir == "reanim" && (
                allPlantReanimPrefixes.any { cleanStem.startsWith(it) } ||
                    cleanStem == "puff" || cleanStem == "splash" || cleanStem.startsWith("pot_")
                )
            val isPlantImg = dir == "images" && plantExtraImagePrefixes.any { cleanStem.startsWith(it) }
            if (isPlantReanim || isPlantImg) return true
            if (scope == UiAssetExportScope.PLANTS_ONLY) return false

            // PLANTS_AND_ZOMBIES adds zombie reanim parts and zombie accessories/heads
            return zombieAssetPrefixes.any { cleanStem.startsWith(it) }
        }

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
