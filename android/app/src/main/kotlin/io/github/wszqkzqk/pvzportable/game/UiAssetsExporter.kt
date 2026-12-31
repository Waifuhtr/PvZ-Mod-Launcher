package io.github.wszqkzqk.pvzportable.game

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.PakEntryInfo
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class UiExportReport(
    val exportedPngCount: Int,
    val mergedAlphaCount: Int,
    val exportedPaths: List<String>
)

/**
 * Extracts editable English UI graphics from the user's own local GOTY main.pak on-device,
 * automatically merges PopCap's separate JPG + alpha mask pairs into transparent 32-bit RGBA PNGs,
 * and writes a ready-to-edit .pvzmod.zip template (with manifest.json + NASIL_DUZENLENIR.txt).
 */
object UiAssetsExporter {

    private val imageExts = listOf("png", "jpg", "jpeg", "gif")

    fun exportEditableUiAssetsModTemplate(
        baseDir: File,
        outputStream: OutputStream,
        scope: UiAssetExportScope = UiAssetExportScope.MAIN_MENU_AND_BANNERS
    ): Result<UiExportReport> = runCatching {
        val pakFile = File(baseDir, "main.pak")
        require(BaseAssetTools.isValidGotyPakFile(pakFile)) {
            "Geçerli main.pak bulunamadı. Önce oyun dosyalarını içe aktar."
        }

        // 1. Load properties/resources.xml (disk override first, else from main.pak) to resolve explicit alphaimage mappings
        val xmlAlphaMap = loadResourcesAlphaMap(baseDir, pakFile)

        // 2. Scan PAK directory table and pick editable UI files + any explicit alpha masks referenced by resources.xml
        val allEntries = BaseAssetTools.listPakEntries(pakFile)
        val entryByNorm = allEntries.associateBy { it.normalizedPath }

        val neededPaths = linkedSetOf<String>()
        for (entry in allEntries) {
            if (!BaseAssetTools.isEditableUiAssetPath(entry.normalizedPath, scope)) continue
            neededPaths += entry.normalizedPath

            val baseNoExt = stripExtension(entry.normalizedPath)
            val explicitAlphaBase = xmlAlphaMap[baseNoExt]
            if (explicitAlphaBase != null) {
                for (ext in imageExts) {
                    val candidate = "$explicitAlphaBase.$ext"
                    if (candidate in entryByNorm) neededPaths += candidate
                }
            }
            // Also include implicit _name / name_ alpha masks in case they weren't caught
            val slash = baseNoExt.lastIndexOf('/')
            if (slash >= 0) {
                val dir = baseNoExt.substring(0, slash)
                val stem = baseNoExt.substring(slash + 1)
                if (!stem.startsWith("_") && !stem.endsWith("_")) {
                    for (alphaBase in listOf("$dir/_$stem", "$dir/${stem}_")) {
                        for (ext in imageExts) {
                            val candidate = "$alphaBase.$ext"
                            if (candidate in entryByNorm) neededPaths += candidate
                        }
                    }
                }
            }
        }

        val loaded = BaseAssetTools.readPakEntries(pakFile) { it.normalizedPath in neededPaths }
        require(loaded.isNotEmpty()) {
            "main.pak içinde dışa aktarılacak UI görseli bulunamadı."
        }

        // 3. Pair primary images with their alpha masks and identify mask-only entries to skip from user export
        val alphaOnlyNorms = mutableSetOf<String>()
        val primaryToAlpha = mutableMapOf<String, String>()

        // Prefer .png over .jpg/.gif when the same extensionless base path exists with multiple extensions
        val groupedByBase = loaded.values.map { it.first }.groupBy { stripExtension(it.normalizedPath) }
        val canonicalPrimary = linkedMapOf<String, PakEntryInfo>()
        for ((base, list) in groupedByBase) {
            val best = list.minByOrNull { extPriority(it.normalizedPath) } ?: continue
            canonicalPrimary[base] = best
        }

        for ((base, info) in canonicalPrimary) {
            val explicitAlphaBase = xmlAlphaMap[base]
            val explicitMatch = explicitAlphaBase?.let { findLoadedByBase(loaded, it) }
            if (explicitMatch != null && explicitMatch != info.normalizedPath) {
                primaryToAlpha[info.normalizedPath] = explicitMatch
                alphaOnlyNorms += explicitMatch
                continue
            }

            val slash = base.lastIndexOf('/')
            if (slash >= 0) {
                val dir = base.substring(0, slash)
                val stem = base.substring(slash + 1)
                if (!stem.startsWith("_") && !stem.endsWith("_")) {
                    val implicitMatch = findLoadedByBase(loaded, "$dir/_$stem")
                        ?: findLoadedByBase(loaded, "$dir/${stem}_")
                    if (implicitMatch != null && implicitMatch != info.normalizedPath) {
                        primaryToAlpha[info.normalizedPath] = implicitMatch
                        alphaOnlyNorms += implicitMatch
                    }
                }
            }
        }

        // Also mark any remaining standalone _stem / stem_ masks whose primary partner was found
        for (info in canonicalPrimary.values) {
            val base = stripExtension(info.normalizedPath)
            val slash = base.lastIndexOf('/')
            if (slash >= 0) {
                val dir = base.substring(0, slash)
                val stem = base.substring(slash + 1)
                if ((stem.startsWith("_") || stem.endsWith("_")) && "$dir/${stem.trim('_')}" in canonicalPrimary) {
                    alphaOnlyNorms += info.normalizedPath
                }
            }
        }

        // 4. Write ready-to-edit .pvzmod.zip
        var exportedCount = 0
        var mergedAlphaCount = 0
        val exportedPaths = mutableListOf<String>()
        val writtenZipPaths = mutableSetOf<String>()

        ZipOutputStream(outputStream).use { zos ->
            val sortedPrimaries = canonicalPrimary.values
                .filter { it.normalizedPath !in alphaOnlyNorms }
                .sortedBy { it.normalizedPath }

            for (info in sortedPrimaries) {
                val primaryBytes = loaded[info.normalizedPath]?.second ?: continue
                val alphaNorm = primaryToAlpha[info.normalizedPath]
                val alphaBytes = alphaNorm?.let { loaded[it]?.second }

                val outPngBytes: ByteArray = if (alphaBytes != null) {
                    val merged = compositeRgbAndAlphaToPng(primaryBytes, alphaBytes)
                    if (merged != null) {
                        mergedAlphaCount++
                        merged
                    } else {
                        ensurePngBytes(primaryBytes, info.normalizedPath) ?: primaryBytes
                    }
                } else {
                    ensurePngBytes(primaryBytes, info.normalizedPath) ?: primaryBytes
                }

                val origNoExt = stripExtension(info.originalPath)
                val relAssetPath = "$origNoExt.png"
                val zipPath = "assets/$relAssetPath"
                if (!writtenZipPaths.add(zipPath.lowercase())) continue

                zos.putNextEntry(ZipEntry(zipPath))
                zos.write(outPngBytes)
                zos.closeEntry()

                exportedCount++
                exportedPaths += relAssetPath
            }

            // Write manifest.json
            val manifestJson = """
                {
                  "UniqueID": "oyuncu.turkce_gorseller",
                  "Name": "Türkçe Görsel Paketi (Özel)",
                  "Author": "Oyuncu",
                  "Version": "1.0.0",
                  "Description": "PvZ-SMAPI arayüzünden dışa aktarılan şablonla özelleştirilmiş Türkçe menü ve banner görselleri.",
                  "MinimumApiVersion": "1.0.0",
                  "Tags": ["Textures", "Turkish", "UI"]
                }
            """.trimIndent() + "\n"
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // Write NASIL_DUZENLENIR.txt
            val guideText = buildTurkishGuide(scope, exportedPaths)
            zos.putNextEntry(ZipEntry("NASIL_DUZENLENIR.txt"))
            zos.write(guideText.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        UiExportReport(
            exportedPngCount = exportedCount,
            mergedAlphaCount = mergedAlphaCount,
            exportedPaths = exportedPaths
        )
    }

    private fun loadResourcesAlphaMap(baseDir: File, pakFile: File): Map<String, String> {
        val diskXml = File(baseDir, "properties/resources.xml")
        val xmlBytes = if (diskXml.isFile) {
            runCatching { diskXml.readBytes() }.getOrNull()
        } else {
            runCatching {
                BaseAssetTools.readPakEntries(pakFile) { it.normalizedPath == "properties/resources.xml" }
                    .values.firstOrNull()?.second
            }.getOrNull()
        } ?: return emptyMap()
        return BaseAssetTools.parseResourcesAlphaMap(String(xmlBytes, Charsets.UTF_8))
    }

    private fun findLoadedByBase(
        loaded: Map<String, Pair<PakEntryInfo, ByteArray>>,
        baseNoExtLower: String
    ): String? {
        for (ext in imageExts) {
            val k = "$baseNoExtLower.$ext"
            if (k in loaded) return k
        }
        return null
    }

    private fun stripExtension(path: String): String {
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        return if (dot > slash) path.substring(0, dot) else path
    }

    private fun extPriority(path: String): Int = when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> 0
        "jpg", "jpeg" -> 1
        "gif" -> 2
        else -> 3
    }

    private fun ensurePngBytes(rawBytes: ByteArray, pathLower: String): ByteArray? {
        if (pathLower.endsWith(".png")) return rawBytes
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
        return try {
            val baos = ByteArrayOutputStream()
            if (bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) baos.toByteArray() else null
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Merges RGB pixels from [rgbBytes] with the grayscale alpha mask from [alphaBytes]
     * (matching Sexy::ImageLib::ComposeAlpha: dst = (rgb & 0x00FFFFFF) | ((mask & 0xFF) << 24))
     * into a lossless 32-bit transparent PNG.
     */
    private fun compositeRgbAndAlphaToPng(rgbBytes: ByteArray, alphaBytes: ByteArray): ByteArray? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val rgbBmp = BitmapFactory.decodeByteArray(rgbBytes, 0, rgbBytes.size, opts) ?: return null
        val alphaBmp = BitmapFactory.decodeByteArray(alphaBytes, 0, alphaBytes.size, opts)
        if (alphaBmp == null) {
            rgbBmp.recycle()
            return null
        }
        var outBmp: Bitmap? = null
        return try {
            val w = rgbBmp.width
            val h = rgbBmp.height
            if (w <= 0 || h <= 0 || alphaBmp.width != w || alphaBmp.height != h) return null

            val total = w * h
            val rgbPixels = IntArray(total)
            val alphaPixels = IntArray(total)
            rgbBmp.getPixels(rgbPixels, 0, w, 0, 0, w, h)
            alphaBmp.getPixels(alphaPixels, 0, w, 0, 0, w, h)

            for (i in 0 until total) {
                val alpha = alphaPixels[i] and 0xFF
                rgbPixels[i] = (alpha shl 24) or (rgbPixels[i] and 0x00FFFFFF)
            }

            outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            outBmp.setPixels(rgbPixels, 0, w, 0, 0, w, h)
            val baos = ByteArrayOutputStream()
            if (outBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)) baos.toByteArray() else null
        } finally {
            rgbBmp.recycle()
            alphaBmp.recycle()
            outBmp?.recycle()
        }
    }

    private fun buildTurkishGuide(scope: UiAssetExportScope, exportedPaths: List<String>): String {
        val scopeLabel = when (scope) {
            UiAssetExportScope.MAIN_MENU_AND_BANNERS -> "Ana Menü ve Banner'lar (Hızlı Paket)"
            UiAssetExportScope.ALL_UI_AND_NOTES -> "Tüm Arayüz, Dükkan, Almanak ve Zombi Mektupları"
        }
        val sb = StringBuilder()
        sb.appendLine("==========================================================")
        sb.appendLine("  PvZ-SMAPI TÜRKÇE GÖRSEL MOD ŞABLONU — DÜZENLEME REHBERİ")
        sb.appendLine("==========================================================")
        sb.appendLine("Kapsam: $scopeLabel (${exportedPaths.size} şeffaf PNG dosyası)")
        sb.appendLine()
        sb.appendLine("1) NASIL DÜZENLENİR VE KURULUR?")
        sb.appendLine("   • Bu ZIP dosyasını telefonunda bir klasöre çıkar (ZArchiver / Dosyalar ile).")
        sb.appendLine("   • assets/reanim/ ve assets/images/ içindeki istediğin .png görsellerini")
        sb.appendLine("     ibisPaint X, PixelLab, PicsArt veya Photopea ile düzenle.")
        sb.appendLine("   • Tüm görseller zaten şeffaf (32-bit RGBA PNG) olarak birleştirildi;")
        sb.appendLine("     ayrı _alpha maskesiyle uğraşmana gerek yok! Piksel boyutunu ve şeffaflığı koru.")
        sb.appendLine("   • ÖNEMLİ: Düzenlemediğin PNG dosyalarını SİLEBİLİRSİN!")
        sb.appendLine("     Sadece değiştirdiğin PNG'leri bırakırsan hem mod küçük kalır hem de")
        sb.appendLine("     değiştirmediğin butonlar otomatik olarak mevcut Türkçe metinle görünmeye devam eder.")
        sb.appendLine("   • Bitince manifest.json ve assets/ klasörünü birlikte tekrar .zip yap.")
        sb.appendLine("   • PvZ Mod Launcher -> Modlar -> '.pvzmod / .zip' butonuyla bu ZIP'i kur!")
        sb.appendLine()
        sb.appendLine("2) OTOMATİK PLAKA GİZLEME (YENİ!)")
        sb.appendLine("   • Hangi butonun PNG'sini bu moda koyarsan, oyun o butonun üstündeki geçici")
        sb.appendLine("     arka planlı Türkçe yazı kutusunu OTOMATİK kaldırır ve senin çizdiğin")
        sb.appendLine("     görseli doğrudan gösterir!")
        sb.appendLine("   • İstersen Modlar -> Türkçe Dil Paketi -> Ayarlar ->")
        sb.appendLine("     'Mezar taşı ve banner üstü geçici metin plakası' seçeneğini kapatarak")
        sb.appendLine("     tüm geçici kutuları tek seferde gizleyebilirsin.")
        sb.appendLine()
        sb.appendLine("3) DİKKAT — PvZ'NİN TERS İSİMLİ MEZAR TAŞI DOSYALARI!")
        sb.appendLine("   PopCap orijinal oyun dosyalarında bazı butonları ters isimlendirmiş:")
        sb.appendLine("   • reanim/SelectorScreen_StartAdventure_button1.png (+ _highlight) = MACERAYA BAŞLA (ilk açılış)")
        sb.appendLine("   • reanim/SelectorScreen_Adventure_button.png       (+ _highlight) = MACERA (devam)")
        sb.appendLine("   • reanim/SelectorScreen_Survival_button.png        (+ _highlight) = MİNİ OYUNLAR  [!]")
        sb.appendLine("   • reanim/SelectorScreen_Challenges_button.png      (+ _highlight) = BULMACA       [!]")
        sb.appendLine("   • reanim/SelectorScreen_Vasebreaker_button.png     (+ _highlight) = HAYATTA KALMA [!]")
        sb.appendLine("   • reanim/SelectorScreen_WoodSign1.png                             = HOŞ GELDİN tabelası")
        sb.appendLine("   • reanim/SelectorScreen_WoodSign2.png (+ _press)                  = KULLANICI DEĞİŞTİR")
        sb.appendLine("   • reanim/SelectorScreen_WoodSign3.png (+ _press)                  = ZOMBATAR")
        sb.appendLine("   • images/SelectorScreen_Options1.png / Options2.png               = SEÇENEKLER (normal/basılı)")
        sb.appendLine("   • images/SelectorScreen_Help1.png / Help2.png                     = YARDIM (normal/basılı)")
        sb.appendLine("   • images/SelectorScreen_Quit1.png / Quit2.png                     = ÇIKIŞ (normal/basılı)")
        sb.appendLine("   • images/SelectorScreen_Almanac.png (+ Highlight)                 = ALMANAK")
        sb.appendLine("   • images/SelectorScreen_Store.png (+ Highlight)                   = DÜKKAN")
        sb.appendLine("   • images/SelectorScreen_ZenGarden.png (+ Highlight)               = ZEN BAHÇESİ")
        sb.appendLine("   • images/SelectorScreen_Achievements_pedestal.png (+ _press)      = BAŞARIMLAR")
        sb.appendLine("   • reanim/StartReady.png, StartSet.png, StartPlant.png             = HAZIR / NİŞAN / DİK!")
        sb.appendLine("   • images/FinalWave.png                                            = SON DALGA!")
        sb.appendLine("   • images/ZombiesWon.png                                           = ZOMBİLER BEYNİNİ YEDİ!")
        sb.appendLine()
        sb.appendLine("4) BU PAKETTEKİ DOSYALAR (${exportedPaths.size} adet):")
        for (p in exportedPaths) {
            sb.appendLine("   - assets/$p")
        }
        return sb.toString()
    }
}
