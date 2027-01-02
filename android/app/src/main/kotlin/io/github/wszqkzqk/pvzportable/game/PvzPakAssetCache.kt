package io.github.wszqkzqk.pvzportable.game

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.PakEntryInfo
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Runtime keys for real Plants vs. Zombies 1 UI textures & icons extracted on-device
 * from the user's own legal `files/base/main.pak` (never bundled in APK).
 */
enum class PvzAssetKey(val candidateBases: List<String>) {
    // Backgrounds & Title
    TITLESCREEN(listOf("images/titlescreen")),
    BACKGROUND_NIGHT(listOf("images/background2")),
    SELECTORSCREEN_BG(listOf("reanim/selectorscreen_bg")),

    // Landscape SMAPI Loading Bar & Zombie Note
    LOADBAR_DIRT(listOf("images/loadbar_dirt")),
    LOADBAR_GRASS(listOf("images/loadbar_grass")),
    SODROLLCAP(listOf("reanim/sodrollcap")),
    ZOMBIENOTE(listOf("images/zombienote")),
    WOODSIGN(listOf("reanim/selectorscreen_woodsign1", "reanim/selectorscreen_woodsign2")),

    // Gravestone Overlay & Controls
    OPTIONS_MENUBACK(listOf("images/options_menuback")),
    OPTIONS_CHECKBOX0(listOf("images/options_checkbox0")),
    OPTIONS_CHECKBOX1(listOf("images/options_checkbox1")),
    OPTIONS_SLIDERSLOT(listOf("images/options_sliderslot")),
    OPTIONS_SLIDERKNOB(listOf("images/options_sliderknob2", "images/options_sliderknob")),
    OPTIONS_BACKTOGAME(listOf("images/options_backtogamebutton0")),
    SEEDBANK(listOf("images/seedbank")),
    SUNBANK(listOf("images/sunbank")),
    SHOVELBANK(listOf("images/shovelbank")),
    BUTTON_LEFT(listOf("images/button_left")),
    BUTTON_MIDDLE(listOf("images/button_middle")),
    BUTTON_RIGHT(listOf("images/button_right")),

    // Real PvZ Icons
    ALMANAC(listOf("images/selectorscreen_almanac", "images/almanac")),
    SHOVEL(listOf("images/shovel_hi_res", "images/shovel")),
    STORE(listOf("images/selectorscreen_store", "images/store_carkeys")),
    ZENGARDEN(listOf("images/selectorscreen_zengarden")),
    TROPHY(listOf("images/trophy_hi_res", "images/trophy", "images/sunflower_trophy")),
    SUNFLOWER_TROPHY(listOf("images/sunflower_trophy", "images/trophy_hi_res")),
    BRAIN(listOf("images/brain")),
    ZOMBIENOTE_SMALL(listOf("images/zombienote_small", "images/zombienote")),
    FLAGMETER(listOf("images/flagmeter")),
    FLAGMETER_PARTS(listOf("images/flagmeterparts")),
    SUN_ICON(listOf("reanim/sun1", "images/sun", "images/sunbank")),
    PEASHOOTER_ICON(listOf("reanim/peashooter_head", "reanim/peashooter_frontleaf")),
    SUNFLOWER_ICON(listOf("reanim/sunflower_head", "images/sunflower_trophy"))
}

/**
 * Fast, thread-safe on-device loader that extracts real PvZ 1 UI textures/icons from `files/base/main.pak`,
 * merges PopCap's separate JPG + alpha mask pairs into crisp 32-bit RGBA Bitmaps, and caches them in RAM.
 */
object PvzPakAssetCache {
    private val imageExts = listOf("png", "jpg", "jpeg", "gif")
    private val lock = Any()
    @Volatile
    private var cache: Map<PvzAssetKey, Bitmap> = emptyMap()
    private val modIconCache = ConcurrentHashMap<String, Bitmap>()
    private val modIconMisses = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var loadedSignature: String? = null

    fun isLoaded(): Boolean = loadedSignature != null && cache.isNotEmpty()

    fun get(key: PvzAssetKey): Bitmap? =
        cache[key]?.takeUnless { it.isRecycled || it.width <= 0 || it.height <= 0 }

    fun getOrLoad(baseDir: File, key: PvzAssetKey): Bitmap? {
        ensureLoaded(baseDir)
        return cache[key]
    }

    fun ensureLoaded(baseDir: File): Boolean {
        val pakFile = File(baseDir, "main.pak")
        if (!pakFile.isFile) return false
        val sig = "${pakFile.absolutePath}:${pakFile.length()}:${pakFile.lastModified()}"
        if (loadedSignature == sig && cache.isNotEmpty()) return true

        synchronized(lock) {
            if (loadedSignature == sig && cache.isNotEmpty()) return true
            if (!BaseAssetTools.isValidGotyPakFile(pakFile)) return false

            runCatching {
                val xmlAlphaMap = loadResourcesAlphaMap(baseDir, pakFile)
                val allEntries = BaseAssetTools.listPakEntries(pakFile)
                val entryByNorm = allEntries.associateBy { it.normalizedPath }

                // Resolve which primary + alpha paths we want to read in ONE streaming pass
                val keyToPrimaryNorm = linkedMapOf<PvzAssetKey, String>()
                val primaryToAlphaNorm = linkedMapOf<String, String>()
                val neededPaths = linkedSetOf<String>()

                for (key in PvzAssetKey.entries) {
                    var chosenEntry: PakEntryInfo? = null
                    var chosenBase: String? = null
                    for (candBase in key.candidateBases) {
                        val baseLow = candBase.lowercase()
                        for (ext in imageExts) {
                            val hit = entryByNorm["$baseLow.$ext"]
                            if (hit != null) {
                                chosenEntry = hit
                                chosenBase = baseLow
                                break
                            }
                        }
                        if (chosenEntry != null) break
                    }
                    val primary = chosenEntry ?: continue
                    val base = chosenBase ?: continue
                    keyToPrimaryNorm[key] = primary.normalizedPath
                    neededPaths += primary.normalizedPath

                    // Look up explicit resources.xml alphaimage or PopCap _name / name_ convention
                    val alphaNorm = findAlphaEntry(base, xmlAlphaMap, entryByNorm)
                    if (alphaNorm != null && alphaNorm != primary.normalizedPath) {
                        primaryToAlphaNorm[primary.normalizedPath] = alphaNorm
                        neededPaths += alphaNorm
                    }
                }

                if (neededPaths.isEmpty()) return false
                val blobs = BaseAssetTools.readPakEntries(pakFile) { it.normalizedPath in neededPaths }

                val newMap = HashMap<PvzAssetKey, Bitmap>()
                for ((key, primaryNorm) in keyToPrimaryNorm) {
                    val primaryBytes = blobs[primaryNorm]?.second ?: continue
                    val alphaNorm = primaryToAlphaNorm[primaryNorm]
                    val alphaBytes = alphaNorm?.let { blobs[it]?.second }
                    val bmp = if (alphaBytes != null) {
                        compositeRgbAndAlpha(primaryBytes, alphaBytes) ?: decodeBitmap(primaryBytes)
                    } else {
                        decodeBitmap(primaryBytes)
                    }
                    if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                        newMap[key] = bmp
                    }
                }
                cache = newMap
                loadedSignature = sig
                return newMap.isNotEmpty()
            }.onFailure {
                return false
            }
        }
        return cache.isNotEmpty()
    }

    /**
     * Loads a mod's own icon (icon.png or first *icon*.png under assets/images/) if present.
     */
    fun getModIcon(modRootPath: String): Bitmap? {
        modIconCache[modRootPath]?.let { return it }
        if (modRootPath in modIconMisses) return null
        val root = File(modRootPath)
        if (!root.isDirectory) {
            modIconMisses += modRootPath
            return null
        }
        val candidates = mutableListOf<File>()
        for (direct in listOf("icon.png", "assets/icon.png", "assets/images/icon.png")) {
            val f = File(root, direct)
            if (f.isFile) candidates += f
        }
        val imgDir = File(root, "assets/images")
        if (candidates.isEmpty() && imgDir.isDirectory) {
            imgDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
                .sortedWith(
                    compareByDescending<File> { it.name.contains("icon", ignoreCase = true) }
                        .thenBy { it.length() }
                )
                .take(3)
                .forEach { candidates += it }
        }
        for (f in candidates) {
            val bmp = runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
                // Skip wide multi-frame spritesheets as icon thumbnails unless named icon
                if (!f.name.contains("icon", ignoreCase = true) && opts.outWidth > opts.outHeight * 2) {
                    return@runCatching null
                }
                var sample = 1
                while (opts.outWidth / sample > 160 || opts.outHeight / sample > 160) sample *= 2
                val dec = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(f.absolutePath, dec)
            }.getOrNull()
            if (bmp != null) {
                modIconCache[modRootPath] = bmp
                return bmp
            }
        }
        modIconMisses += modRootPath
        return null
    }

    /**
     * Picks the most fitting real PvZ icon for a mod when the mod doesn't ship its own icon.png.
     */
    fun pickFallbackIconForMod(uniqueId: String, tags: List<String>): Bitmap? {
        val low = (uniqueId + " " + tags.joinToString(" ")).lowercase()
        val key = when {
            "turkish" in low || "tr" in low || "translation" in low || "almanac" in low -> PvzAssetKey.ALMANAC
            "hybrid" in low || "fusion" in low || "plant" in low || "acid" in low -> PvzAssetKey.PEASHOOTER_ICON
            "sun" in low || "collect" in low -> PvzAssetKey.SUN_ICON
            "hp" in low || "hud" in low || "speed" in low -> PvzAssetKey.TROPHY
            "wide" in low || "screen" in low -> PvzAssetKey.SHOVEL
            "zombie" in low || "hard" in low -> PvzAssetKey.BRAIN
            "log" in low || "note" in low -> PvzAssetKey.ZOMBIENOTE_SMALL
            else -> PvzAssetKey.SUNFLOWER_ICON
        }
        return cache[key] ?: cache[PvzAssetKey.ALMANAC] ?: cache[PvzAssetKey.TROPHY]
    }

    private fun findAlphaEntry(
        base: String,
        xmlAlphaMap: Map<String, String>,
        entryByNorm: Map<String, PakEntryInfo>
    ): String? {
        val explicit = xmlAlphaMap[base]
        if (explicit != null) {
            for (ext in imageExts) {
                val cand = "$explicit.$ext"
                if (cand in entryByNorm) return cand
            }
        }
        val slash = base.lastIndexOf('/')
        if (slash >= 0) {
            val dir = base.substring(0, slash)
            val stem = base.substring(slash + 1)
            if (!stem.startsWith("_") && !stem.endsWith("_")) {
                for (alphaBase in listOf("$dir/_$stem", "$dir/${stem}_")) {
                    for (ext in imageExts) {
                        val cand = "$alphaBase.$ext"
                        if (cand in entryByNorm) return cand
                    }
                }
            }
        }
        return null
    }

    private fun loadResourcesAlphaMap(baseDir: File, pakFile: File): Map<String, String> {
        val diskXml = File(baseDir, "properties/resources.xml")
        if (diskXml.isFile) {
            runCatching { return BaseAssetTools.parseResourcesAlphaMap(diskXml.readText()) }
        }
        val loaded = BaseAssetTools.readPakEntries(pakFile) {
            it.normalizedPath == "properties/resources.xml"
        }
        val bytes = loaded["properties/resources.xml"]?.second ?: return emptyMap()
        return runCatching {
            BaseAssetTools.parseResourcesAlphaMap(String(bytes, Charsets.UTF_8))
        }.getOrDefault(emptyMap())
    }

    private fun decodeBitmap(bytes: ByteArray, maxDim: Int = 1024): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun compositeRgbAndAlpha(rgbBytes: ByteArray, alphaBytes: ByteArray): Bitmap? {
        val rgb = decodeBitmap(rgbBytes) ?: return null
        val alphaRaw = decodeBitmap(alphaBytes) ?: return rgb
        return try {
            val w = rgb.width
            val h = rgb.height
            val alphaBmp = if (alphaRaw.width != w || alphaRaw.height != h) {
                Bitmap.createScaledBitmap(alphaRaw, w, h, true)
            } else alphaRaw
            val rgbPixels = IntArray(w * h)
            val alphaPixels = IntArray(w * h)
            rgb.getPixels(rgbPixels, 0, w, 0, 0, w, h)
            alphaBmp.getPixels(alphaPixels, 0, w, 0, 0, w, h)
            for (i in rgbPixels.indices) {
                val aPx = alphaPixels[i]
                val lum = (((aPx ushr 16) and 0xFF) + ((aPx ushr 8) and 0xFF) + (aPx and 0xFF)) / 3
                rgbPixels[i] = (lum shl 24) or (rgbPixels[i] and 0x00FFFFFF)
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(rgbPixels, 0, w, 0, 0, w, h)
            if (alphaBmp !== alphaRaw) alphaBmp.recycle()
            rgb.recycle()
            alphaRaw.recycle()
            out
        } catch (_: Throwable) {
            rgb
        }
    }
}
