package io.github.wszqkzqk.pvzportable.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.PakEntryInfo
import io.github.wszqkzqk.pvzportable.modcore.PlantAssetCatalogEntry
import io.github.wszqkzqk.pvzportable.modcore.ReanimParsedInfo
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class UiExportReport(
    val exportedPngCount: Int,
    val mergedAlphaCount: Int,
    val exportedPaths: List<String>,
    val mappedPlantCount: Int = 0
)

/**
 * Extracts editable UI, plant, or zombie graphics from the user's own local GOTY main.pak on-device,
 * automatically merges PopCap's separate JPG + alpha mask pairs into transparent 32-bit RGBA PNGs,
 * inspects .reanim.compiled files to build exact per-plant part + pixel dimension maps, and writes
 * a ready-to-edit .pvzmod.zip template (with manifest.json, guides, and royalty-free AI SpriteSheet examples).
 */
object UiAssetsExporter {

    private val imageExts = listOf("png", "jpg", "jpeg", "gif")

    private val bundledAiExampleAssets = listOf(
        "builtin_mods/builtin.pvz_hybrid_pack/assets/images/hybrid/laser_pea_sheet.png" to "ORNEK_AI_SPRITESHEET/laser_pea_sheet.png",
        "builtin_mods/builtin.pvz_hybrid_pack/assets/images/hybrid/venom_shroom_sheet.png" to "ORNEK_AI_SPRITESHEET/venom_shroom_sheet.png",
        "builtin_mods/builtin.pvz_hybrid_pack/assets/images/hybrid/frost_cannon_sheet.png" to "ORNEK_AI_SPRITESHEET/frost_cannon_sheet.png",
        "builtin_mods/builtin.pvz_hybrid_pack/assets/images/hybrid/inferno_nut_sheet.png" to "ORNEK_AI_SPRITESHEET/inferno_nut_sheet.png",
        "builtin_mods/builtin.pvz_hybrid_pack/assets/images/hybrid/proj_laser_beam.png" to "ORNEK_AI_SPRITESHEET/proj_laser_beam.png"
    )

    fun exportEditableUiAssetsModTemplate(
        context: Context? = null,
        baseDir: File,
        outputStream: OutputStream,
        scope: UiAssetExportScope = UiAssetExportScope.MAIN_MENU_AND_BANNERS
    ): Result<UiExportReport> = runCatching {
        val pakFile = File(baseDir, "main.pak")
        require(BaseAssetTools.isValidGotyPakFile(pakFile)) {
            "Geçerli main.pak bulunamadı. Önce oyun dosyalarını içe aktar."
        }

        val isPlantScope = scope == UiAssetExportScope.PLANTS_ONLY || scope == UiAssetExportScope.PLANTS_AND_ZOMBIES

        // 1. Load properties/resources.xml (disk override first, else from main.pak) to resolve explicit alphaimage mappings
        val xmlAlphaMap = loadResourcesAlphaMap(baseDir, pakFile)

        // 2. Scan PAK directory table
        val allEntries = BaseAssetTools.listPakEntries(pakFile)
        val entryByNorm = allEntries.associateBy { it.normalizedPath }

        // 2b. For plant/zombie scopes, inspect .reanim / compiled/*.reanim.compiled blobs so NO shared part is missed
        val plantReanimInfo = linkedMapOf<String, ReanimParsedInfo>()
        val extraImageBasesFromReanim = linkedSetOf<String>()
        if (isPlantScope) {
            val reanimPakPaths = linkedSetOf<String>()
            val catalogByReanimPak = mutableMapOf<String, MutableList<PlantAssetCatalogEntry>>()

            for (plant in BaseAssetTools.PLANT_CATALOG) {
                val compiledNorm = "compiled/${plant.reanimPath}.compiled"
                val rawNorm = plant.reanimPath
                val chosen = when {
                    compiledNorm in entryByNorm -> compiledNorm
                    rawNorm in entryByNorm -> rawNorm
                    else -> null
                }
                if (chosen != null) {
                    reanimPakPaths += chosen
                    catalogByReanimPak.getOrPut(chosen) { mutableListOf() } += plant
                }
            }
            if (scope == UiAssetExportScope.PLANTS_AND_ZOMBIES) {
                for (e in allEntries) {
                    val np = e.normalizedPath
                    if ((np.startsWith("compiled/reanim/zombie") && np.endsWith(".reanim.compiled")) ||
                        (np.startsWith("reanim/zombie") && np.endsWith(".reanim"))
                    ) {
                        reanimPakPaths += np
                    }
                }
            }

            if (reanimPakPaths.isNotEmpty()) {
                val reanimBlobs = BaseAssetTools.readPakEntries(pakFile) { it.normalizedPath in reanimPakPaths }
                for ((normPath, pair) in reanimBlobs) {
                    val parsed = BaseAssetTools.parseReanimBytes(pair.second)
                    extraImageBasesFromReanim += parsed.imageBases
                    catalogByReanimPak[normPath]?.forEach { plant ->
                        plantReanimInfo[plant.plantKey] = parsed
                    }
                }
            }
        }

        // 3. Collect all needed image entries + their explicit/implicit alpha masks
        val neededPaths = linkedSetOf<String>()

        fun addImageWithAlphaCandidates(entryNorm: String) {
            neededPaths += entryNorm
            val baseNoExt = stripExtension(entryNorm)
            val explicitAlphaBase = xmlAlphaMap[baseNoExt]
            if (explicitAlphaBase != null) {
                for (ext in imageExts) {
                    val candidate = "$explicitAlphaBase.$ext"
                    if (candidate in entryByNorm) neededPaths += candidate
                }
            }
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

        for (entry in allEntries) {
            if (BaseAssetTools.isEditableUiAssetPath(entry.normalizedPath, scope)) {
                addImageWithAlphaCandidates(entry.normalizedPath)
            }
        }
        for (imgBase in extraImageBasesFromReanim) {
            for (ext in imageExts) {
                val candidate = "$imgBase.$ext"
                if (candidate in entryByNorm) {
                    addImageWithAlphaCandidates(candidate)
                }
            }
        }

        val loaded = BaseAssetTools.readPakEntries(pakFile) { it.normalizedPath in neededPaths }
        require(loaded.isNotEmpty()) {
            "main.pak içinde seçilen kapsam için dışa aktarılacak görsel bulunamadı."
        }

        // 4. Pair primary images with their alpha masks and identify mask-only entries to skip from user export
        val alphaOnlyNorms = mutableSetOf<String>()
        val primaryToAlpha = mutableMapOf<String, String>()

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

        // 5. Write ready-to-edit .pvzmod.zip
        var exportedCount = 0
        var mergedAlphaCount = 0
        val exportedPaths = mutableListOf<String>()
        val exportedDimsByLower = linkedMapOf<String, Pair<Int, Int>>()
        val exportedPathByBaseLower = linkedMapOf<String, String>()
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
                exportedPathByBaseLower[stripExtension(info.normalizedPath)] = relAssetPath
                BaseAssetTools.readPngDimensions(outPngBytes)?.let { dims ->
                    exportedDimsByLower[relAssetPath.lowercase()] = dims
                }
            }

            // Write manifest.json
            val manifestJson = buildManifestJson(scope)
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            if (isPlantScope) {
                val (mapTxt, mapJson, mappedCount) = buildPlantPartMaps(
                    plantReanimInfo = plantReanimInfo,
                    exportedPathByBaseLower = exportedPathByBaseLower,
                    exportedDimsByLower = exportedDimsByLower,
                    allExportedPaths = exportedPaths
                )

                zos.putNextEntry(ZipEntry("BITKI_PARCA_HARITASI.txt"))
                zos.write(mapTxt.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("bitki_haritasi.json"))
                zos.write(mapJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("AI_SPRITE_REHBERI.txt"))
                zos.write(buildPlantAiGuide(scope, exportedPaths.size, mappedCount).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Include royalty-free built-in hybrid SpriteSheet examples + ready content.json templates for AI workflows
                writeBundledAiExamples(context, zos)
            } else {
                val guideText = buildTurkishUiGuide(scope, exportedPaths)
                zos.putNextEntry(ZipEntry("NASIL_DUZENLENIR.txt"))
                zos.write(guideText.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }

        val mappedPlants = if (isPlantScope) {
            BaseAssetTools.PLANT_CATALOG.count { plant ->
                val parsed = plantReanimInfo[plant.plantKey]
                val hasReanimHit = parsed?.imageBases?.any { it in exportedPathByBaseLower } == true
                val hasPrefixHit = exportedPaths.any { p ->
                    val low = p.lowercase()
                    low.startsWith("reanim/") && plant.filePrefixes.any { low.substringAfter("reanim/").startsWith(it) }
                }
                hasReanimHit || hasPrefixHit
            }
        } else 0

        UiExportReport(
            exportedPngCount = exportedCount,
            mergedAlphaCount = mergedAlphaCount,
            exportedPaths = exportedPaths,
            mappedPlantCount = mappedPlants
        )
    }

    private fun writeBundledAiExamples(context: Context?, zos: ZipOutputStream) {
        if (context != null) {
            for ((assetSrc, zipDest) in bundledAiExampleAssets) {
                val bytes = runCatching { context.assets.open(assetSrc).use { it.readBytes() } }.getOrNull() ?: continue
                zos.putNextEntry(ZipEntry(zipDest))
                zos.write(bytes)
                zos.closeEntry()
            }
        }

        val vanillaOverrideExample = """
            {
              "Format": "1.0",
              "Changes": [
                {
                  "Action": "EditData",
                  "Target": "Data/Plants",
                  "Entries": {
                    "peashooter": {
                      "spriteSheet": {
                        "image": "images/ai_peashooter_sheet.png",
                        "frameWidth": 256,
                        "frameHeight": 256,
                        "drawWidth": 80,
                        "drawHeight": 80,
                        "offsetX": 0,
                        "offsetY": 0,
                        "animations": {
                          "idle":  { "frames": [0, 1, 2, 3], "fps": 7.0,  "loop": true },
                          "shoot": { "frames": [4, 5],       "fps": 12.0, "loop": false }
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent() + "\n"
        zos.putNextEntry(ZipEntry("ORNEK_AI_SPRITESHEET/ornek_vanilya_hd_degistir_content.json"))
        zos.write(vanillaOverrideExample.toByteArray(Charsets.UTF_8))
        zos.closeEntry()

        val newPlantExample = """
            {
              "Format": "1.0",
              "Changes": [
                {
                  "Action": "EditData",
                  "Target": "Data/Projectiles",
                  "Entries": {
                    "ai_plasma_orb": {
                      "damage": 35,
                      "speed": 6.5,
                      "pierceCount": 2,
                      "image": "images/ai_plasma_orb.png"
                    }
                  }
                },
                {
                  "Action": "EditData",
                  "Target": "Data/Plants",
                  "Entries": {
                    "ai_super_pea": {
                      "name": "AI Süper Bezelye",
                      "description": "Yapay zeka SpriteSheet ile üretilmiş özel bitki!",
                      "cost": 175,
                      "refreshTime": 750,
                      "health": 400,
                      "launchRate": 140,
                      "subClass": 1,
                      "projectile": "oyuncu.bitki_gorselleri:ai_plasma_orb",
                      "spriteSheet": {
                        "image": "images/ai_super_pea_sheet.png",
                        "frameWidth": 256,
                        "frameHeight": 256,
                        "drawWidth": 80,
                        "drawHeight": 80,
                        "animations": {
                          "idle":  { "frames": [0, 1, 2, 3], "fps": 7.0,  "loop": true },
                          "shoot": { "frames": [4, 5],       "fps": 12.0, "loop": false }
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent() + "\n"
        zos.putNextEntry(ZipEntry("ORNEK_AI_SPRITESHEET/ornek_yeni_bitki_content.json"))
        zos.write(newPlantExample.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildPlantPartMaps(
        plantReanimInfo: Map<String, ReanimParsedInfo>,
        exportedPathByBaseLower: Map<String, String>,
        exportedDimsByLower: Map<String, Pair<Int, Int>>,
        allExportedPaths: List<String>
    ): Triple<String, String, Int> {
        val txt = StringBuilder()
        val json = StringBuilder()
        txt.appendLine("======================================================================")
        txt.appendLine("  PvZ-SMAPI BİTKİ PARÇA VE PİKSEL ÖLÇÜ HARİTASI")
        txt.appendLine("======================================================================")
        txt.appendLine("Her bitkinin kullandığı gerçek .reanim parçaları, animasyon klipleri ve")
        txt.appendLine("piksel ölçüleri (Genişlik x Yükseklik) aşağıdadır.")
        txt.appendLine()

        json.appendLine("{")
        json.appendLine("  \"plants\": [")

        val referencedSet = mutableSetOf<String>()
        var mappedCount = 0
        var jsonEntryCount = 0

        for (plant in BaseAssetTools.PLANT_CATALOG) {
            val parsed = plantReanimInfo[plant.plantKey]
            val parts = linkedSetOf<String>()

            // 1. Exact parts referenced inside the plant's .reanim(.compiled)
            parsed?.imageBases?.forEach { baseLower ->
                exportedPathByBaseLower[baseLower]?.let { parts += it }
            }
            // 2. Prefix fallback (also catches cracked/damage variants referenced via resources.xml)
            for (relPath in allExportedPaths) {
                val low = relPath.lowercase()
                val fileStem = low.substringAfterLast('/').substringBeforeLast('.')
                if (plant.filePrefixes.any { fileStem.startsWith(it) }) {
                    parts += relPath
                }
            }

            if (parts.isEmpty()) continue
            mappedCount++
            parts.forEach { referencedSet += it.lowercase() }

            val anims = parsed?.animTracks.orEmpty()
            txt.appendLine("----------------------------------------------------------------------")
            txt.appendLine("${plant.turkishName} (${plant.englishName})  |  Data/Plants ID: \"${plant.plantKey}\"")
            txt.appendLine("  Reanim: ${plant.reanimPath}")
            if (anims.isNotEmpty()) {
                txt.appendLine("  Animasyonlar: ${anims.joinToString(", ")}")
            }
            txt.appendLine("  Parçalar (${parts.size} adet):")
            for (p in parts.sorted()) {
                val dims = exportedDimsByLower[p.lowercase()]
                val dimStr = if (dims != null) "${dims.first}x${dims.second} px" else "? px"
                txt.appendLine("    - assets/$p  [$dimStr]")
            }
            txt.appendLine()

            if (jsonEntryCount > 0) json.appendLine(",")
            jsonEntryCount++
            json.appendLine("    {")
            json.appendLine("      \"plantKey\": \"${escJson(plant.plantKey)}\",")
            json.appendLine("      \"turkishName\": \"${escJson(plant.turkishName)}\",")
            json.appendLine("      \"englishName\": \"${escJson(plant.englishName)}\",")
            json.appendLine("      \"reanim\": \"${escJson(plant.reanimPath)}\",")
            json.appendLine("      \"animations\": [${anims.joinToString(", ") { "\"${escJson(it)}\"" }}],")
            json.appendLine("      \"parts\": [")
            val sortedParts = parts.sorted()
            sortedParts.forEachIndexed { idx, p ->
                val dims = exportedDimsByLower[p.lowercase()]
                val comma = if (idx < sortedParts.lastIndex) "," else ""
                json.appendLine("        {\"path\": \"assets/${escJson(p)}\", \"width\": ${dims?.first ?: 0}, \"height\": ${dims?.second ?: 0}}$comma")
            }
            json.appendLine("      ]")
            json.append("    }")
        }

        val extras = allExportedPaths.filter { it.lowercase() !in referencedSet }.sorted()
        if (extras.isNotEmpty()) {
            txt.appendLine("======================================================================")
            txt.appendLine("MERMİLER, TOHUM KARTLARI, EFEKTLER VE DİĞER GÖRSELLER (${extras.size} adet)")
            txt.appendLine("======================================================================")
            for (p in extras) {
                val dims = exportedDimsByLower[p.lowercase()]
                val dimStr = if (dims != null) "${dims.first}x${dims.second} px" else "? px"
                txt.appendLine("  - assets/$p  [$dimStr]")
            }
        }

        json.appendLine()
        json.appendLine("  ],")
        json.appendLine("  \"extras\": [")
        extras.forEachIndexed { idx, p ->
            val dims = exportedDimsByLower[p.lowercase()]
            val comma = if (idx < extras.lastIndex) "," else ""
            json.appendLine("    {\"path\": \"assets/${escJson(p)}\", \"width\": ${dims?.first ?: 0}, \"height\": ${dims?.second ?: 0}}$comma")
        }
        json.appendLine("  ]")
        json.appendLine("}")

        return Triple(txt.toString(), json.toString(), mappedCount)
    }

    private fun escJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun buildManifestJson(scope: UiAssetExportScope): String {
        val (id, name, desc, tags) = when (scope) {
            UiAssetExportScope.PLANTS_ONLY -> listOf(
                "oyuncu.bitki_gorselleri",
                "Özel Bitki Görsel Paketi",
                "PvZ-SMAPI bitki sprite dışa aktarıcısı ile oluşturulmuş özel bitki görselleri.",
                "\"Textures\", \"Plants\", \"Sprites\""
            )
            UiAssetExportScope.PLANTS_AND_ZOMBIES -> listOf(
                "oyuncu.karakter_gorselleri",
                "Özel Bitki & Zombi Görsel Paketi",
                "PvZ-SMAPI ile oluşturulmuş özel bitki ve zombi sprite paketi.",
                "\"Textures\", \"Plants\", \"Zombies\", \"Sprites\""
            )
            else -> listOf(
                "oyuncu.turkce_gorseller",
                "Türkçe Görsel Paketi (Özel)",
                "PvZ-SMAPI arayüzünden dışa aktarılan şablonla özelleştirilmiş Türkçe menü ve banner görselleri.",
                "\"Textures\", \"Turkish\", \"UI\""
            )
        }
        return """
            {
              "UniqueID": "$id",
              "Name": "$name",
              "Author": "Oyuncu",
              "Version": "1.0.0",
              "Description": "$desc",
              "MinimumApiVersion": "1.0.0",
              "Tags": [$tags]
            }
        """.trimIndent() + "\n"
    }

    private fun buildPlantAiGuide(scope: UiAssetExportScope, totalPngs: Int, mappedPlants: Int): String {
        val scopeLabel = if (scope == UiAssetExportScope.PLANTS_AND_ZOMBIES) {
            "Tüm Bitkiler + Zombiler + Mermiler"
        } else {
            "Tüm Bitkiler + Mermiler & Tohum Kartları"
        }
        return """
            ======================================================================
              PvZ-SMAPI BİTKİ SPRITE YAPISI VE YAPAY ZEKA (AI) ÜRETİM REHBERİ
            ======================================================================
            Kapsam: $scopeLabel ($totalPngs şeffaf 32-bit PNG, $mappedPlants bitki haritalandı)

            PvZ-SMAPI'DE BİTKİLERİ GÖRSEL OLARAK DEĞİŞTİRMENİN 2 YOLU VARDIR:

            ----------------------------------------------------------------------
            YÖNTEM 1: ORİJİNAL PARÇA BAZLI (REANIM) DEĞİŞTİRME
            ----------------------------------------------------------------------
            • Orijinal PvZ bitkileri tek resim değil, hareketli 2D kukla (parça) sistemidir.
              Örneğin Peashooter; kafa (PeaShooter_Head.png), ağız, yapraklar, sap ve göz
              kırpma parçalarının birleşimidir.
            • Hangi bitkinin hangi parçalardan oluştuğunu ve TAM PİKSEL ÖLÇÜSÜNÜ görmek
              için yanındaki 'BITKI_PARCA_HARITASI.txt' (veya 'bitki_haritasi.json')
              dosyasına bak!
            • Değiştirmek istediğin parçayı aynı isimle ve aynı piksel boyutunda şeffaf
              PNG olarak 'assets/reanim/' içine koy, düzenlemediğin dosyaları silebilirsin.
            • manifest.json + assets/ klasörünü .zip yapıp Modlar -> .pvzmod/.zip ile kur!

            ----------------------------------------------------------------------
            YÖNTEM 2: YAPAY ZEKA (AI) İÇİN EN KOLAY YOL — TEK HD SPRITESHEET!
            ----------------------------------------------------------------------
            Yapay zekalar (ChatGPT/GPT Image, Gemini/Nano Banana, Midjourney) 15 ayrı
            kukla parçası yerine TEK BİR 4x2 SPRITESHEET çizmekte ÇOK daha başarılıdır!
            PvZ-SMAPI motoru hem YENİ BİTKİLERDE hem de ORİJİNAL (VANİLYA) BİTKİLERDE
            tek bir HD SpriteSheet kullanmayı doğrudan destekler!

            • Örnek çalışan SpriteSheet'leri 'ORNEK_AI_SPRITESHEET/' klasöründe incele:
              - laser_pea_sheet.png   (320x160 px -> 4 sütun x 2 satır, her kare 80x80)
              - venom_shroom_sheet.png
              - frost_cannon_sheet.png
              - inferno_nut_sheet.png
            • Kare Dizilimi (4 sütun x 2 satır = toplam 8 kare):
                [ Kare 0 ] [ Kare 1 ] [ Kare 2 ] [ Kare 3 ]   <- Üst satır: idle (bekleme/sallanma)
                [ Kare 4 ] [ Kare 5 ] [ Kare 6 ] [ Kare 7 ]   <- Alt satır: 4-5 shoot (ateş etme)
            • YENİ HD ÖLÇEKLEME ÖZELLİĞİ:
              Yapay zeka genelde 1024x512 px (kare başına 256x256 px) veya 2048x1024 px
              (kare başına 512x512 px) üretir. Görseli küçültüp bozmana GEREK YOK!
              content.json içine şunları yazman yeterli:
                "frameWidth": 256,
                "frameHeight": 256,
                "drawWidth": 80,
                "drawHeight": 80
              Oyun senin HD 256x256 karelerini otomatik olarak tam çimen karesine (80x80)
              jilet gibi net ölçekler ve Tohum Paketi ikonunu da Kare 0'dan otomatik üretir!
            • Hazır şablonlar 'ORNEK_AI_SPRITESHEET/' içinde:
              - ornek_vanilya_hd_degistir_content.json (mevcut Peashooter'ı HD SpriteSheet yapar)
              - ornek_yeni_bitki_content.json          (sıfırdan yeni AI bitkisi + mermi ekler)

            ----------------------------------------------------------------------
            HAZIR KOPYALA-YAPIŞTIR AI PROMPT ŞABLONU (İNGİLİZCE — EN YÜKSEK KALİTE)
            ----------------------------------------------------------------------
            "Create a 2D game sprite sheet of a [BITKI FIKRIN, e.g. cyber crystal peashooter plant]
            in Plants vs. Zombies hand-painted cartoon vector art style, bold clean dark outlines,
            vibrant colors, soft cel-shading, facing RIGHT.
            Layout: strict 4 columns by 2 rows grid (8 equal square cells, 1024x512 total,
            256x256 per cell), NO grid lines, NO text, NO labels, completely transparent background
            (or solid pure magenta #FF00FF chroma key background for easy removal).
            Top row (frames 1-4): gentle idle bouncing/swaying loop with consistent size and ground baseline.
            Bottom row left (frames 5-6): recoil and shooting attack animation puffing cheeks and firing right.
            Bottom row right (frames 7-8): blinking idle variation.
            Keep character centered in each cell with exact same scale and pot/stem anchor point."

            ----------------------------------------------------------------------
            HAZIR AI PROMPT ŞABLONU (TÜRKÇE)
            ----------------------------------------------------------------------
            "Plants vs. Zombies tarzında 2B çizgi film/vektör stilinde, net koyu konturlu,
            canlı renkli ve SAĞA BAKAN bir [BİTKİ FİKRİN] için sprite sheet çiz.
            Düzen: Kesinlikle 4 sütun x 2 satır ızgara (8 eşit kare hücre, toplam 1024x512 px,
            kare başı 256x256 px), ızgara çizgisi YOK, yazı YOK, tamamen şeffaf arka plan.
            Üst satır (4 kare): yumuşak sallanma/bekleme (idle) döngüsü.
            Alt satır sol (2 kare): yanağını şişirip sağa ateş etme (shoot) animasyonu.
            Alt satır sağ (2 kare): göz kırpma pozu.
            Her karede bitkinin boyutu ve taban hizası birebir aynı kalsın."

            ----------------------------------------------------------------------
            TELEFONDA ARKA PLAN TEMİZLEME VE MOD KURMA İPUCU
            ----------------------------------------------------------------------
            1. Eğer AI şeffaf PNG yerine düz renk arka plan verdiyse (örn. beyaz/yeşil/pembe),
               Remove.bg / ibisPaint X Sihirli Değnek / Photopea ile arka planı şeffaf yap
               ve 1024x512 (veya tam 4:2 oranında, genişlik 4'e yükseklik 2'ye tam bölünen)
               PNG olarak kaydet.
            2. PNG'yi mod klasöründeki 'assets/images/' içine koy, 'content.json' ve
               'manifest.json' ile birlikte .zip yap.
            3. PvZ Mod Launcher -> Modlar -> '.pvzmod / .zip' ile kur ve hemen dene!
        """.trimIndent() + "\n"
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

    private fun buildTurkishUiGuide(scope: UiAssetExportScope, exportedPaths: List<String>): String {
        val scopeLabel = when (scope) {
            UiAssetExportScope.MAIN_MENU_AND_BANNERS -> "Ana Menü ve Banner'lar (Hızlı Paket)"
            else -> "Tüm Arayüz, Dükkan, Almanak ve Zombi Mektupları"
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
