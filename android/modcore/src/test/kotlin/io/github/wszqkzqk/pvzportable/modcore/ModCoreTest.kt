package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModCoreTest {

    private fun makeZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun zipInstallerRejectsPathTraversalAndInstallsValidMod() {
        val tmp = Files.createTempDirectory("pvz_modcore_zip").toFile()
        try {
            val storage = ModStorageManager(tmp)
            val evilZip = makeZip(mapOf("../../evil.txt" to "pwn"))
            val evilResult = storage.installModsFromZip(ByteArrayInputStream(evilZip))
            assertTrue(evilResult.isFailure)

            val goodZip = makeZip(
                mapOf(
                    "MyMod-1.0/manifest.json" to """{"UniqueID":"author.good","Name":"Good Mod","Version":"1.2.0"}""",
                    "MyMod-1.0/assets/images/pea.png" to "PNGDATA"
                )
            )
            val okResult = storage.installModsFromZip(ByteArrayInputStream(goodZip))
            assertTrue(okResult.isSuccess)
            assertEquals(1, okResult.getOrThrow().size)
            val scanned = storage.scanInstalledMods()
            assertEquals(1, scanned.size)
            assertEquals("author.good", scanned[0].manifest.uniqueId)
            assertEquals(listOf("images/pea.png"), scanned[0].assetPaths)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun resolverOrdersDependenciesDetectsCyclesAndConflicts() {
        val core = InstalledMod(ModManifest(uniqueId = "builtin.core", version = "1.5.0"), "/a", false, false, listOf("images/a.png"))
        val child = InstalledMod(
            ModManifest(
                uniqueId = "author.child",
                version = "1.0.0",
                dependencies = listOf(DependencySpec("builtin.core", "1.0.0", true))
            ),
            "/b", false, false, listOf("images/a.png")
        )
        val profile = ModProfile(profileId = "default", loadOrder = listOf("author.child", "builtin.core"))
        val report = DependencyResolver.resolve(listOf(child, core), profile)
        assertEquals(2, report.orderedLoaded.size)
        assertEquals("builtin.core", report.orderedLoaded[0].mod.manifest.uniqueId)
        assertEquals("author.child", report.orderedLoaded[1].mod.manifest.uniqueId)

        val conflicts = DependencyResolver.detectAssetConflicts(report.orderedLoaded)
        assertEquals(1, conflicts.size)
        assertEquals("author.child", conflicts[0].winnerModId)

        // Cycle check
        val cycA = InstalledMod(ModManifest(uniqueId = "cyc.a", dependencies = listOf(DependencySpec("cyc.b"))), "/c", false, false)
        val cycB = InstalledMod(ModManifest(uniqueId = "cyc.b", dependencies = listOf(DependencySpec("cyc.a"))), "/d", false, false)
        val cycReport = DependencyResolver.resolve(listOf(cycA, cycB), ModProfile())
        assertTrue(cycReport.orderedLoaded.isEmpty())
        assertEquals(ResolveStatus.FAILED_CYCLIC, cycReport.skipped[0].status)
    }

    @Test
    fun quickModBuilderExportsValidInstallablePvzMod() {
        val tmp = Files.createTempDirectory("pvz_quickmod").toFile()
        try {
            val storage = ModStorageManager(tmp)
            val spec = QuickModSpec(
                uniqueId = "player.fastsun",
                name = "Hızlı Güneş",
                plantTweaks = listOf(QuickPlantTweak("sunflower", cost = 25, refreshTime = 300)),
                fusions = listOf(QuickFusionSpec("f1", "peashooter", "torchwood", "repeater")),
                luaScript = "local mod = ...\nmod.log.info('Merhaba PvZ!')"
            )
            val baos = ByteArrayOutputStream()
            QuickModBuilder.exportToPvzModZip(spec, baos)

            val res = storage.installModsFromZip(ByteArrayInputStream(baos.toByteArray()))
            assertTrue(res.isSuccess)
            val mods = storage.scanInstalledMods()
            assertEquals(1, mods.size)
            assertEquals("player.fastsun", mods[0].manifest.uniqueId)
            assertTrue(File(mods[0].rootPath, "content.json").isFile)
            assertTrue(File(mods[0].rootPath, "main.lua").isFile)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun crashAnalyzerIdentifiesCulpritModAndConfigPersists() {
        val tmp = Files.createTempDirectory("pvz_crash").toFile()
        try {
            val storage = ModStorageManager(tmp)
            storage.ensureLayout()
            File(storage.logsDir, "crash-guard.lock").writeText(
                """{"profileId":"default","stage":"lua_load","activeMod":"author.buggy","timestampMs":12345}"""
            )
            val crash = storage.analyzeLastCrash()
            assertNotNull(crash)
            assertEquals("author.buggy", crash!!.activeMod)
            storage.dismissLastCrash()
            assertEquals(null, storage.analyzeLastCrash())

            storage.saveModConfig("default", "builtin.hpbars", buildJsonObject { put("showPlants", JsonPrimitive(true)) })
            val loaded = storage.loadModConfig("default", "builtin.hpbars")
            assertEquals(JsonPrimitive(true), loaded["showPlants"])
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun compatXmlEncodingAndOverridesMatchPythonScript() {
        val overrides = BaseAssetTools.buildOverrides(
            mapOf(
                "RESTART_LEVEL_BUTTON" to "Restart",
                "NOT_ENCOUNTERED_YET_DESCRIPTION" to "(not encountered yet)",
                "CRAZY_DAVE_1700" to "I'll pay \${SELL_PRICE}",
                "PEASHOOTER_DESCRIPTION_HEADER" to "Basic shooter",
                "PEASHOOTER_DESCRIPTION" to "Shoots peas."
            )
        )
        assertEquals("Restart", overrides["RESTART_LEVEL"])
        assertEquals("I'll pay \${SELL_PRICE}0", overrides["CRAZY_DAVE_1700"])
        assertEquals("Basic shooter\nShoots peas.", overrides["PEASHOOTER_DESCRIPTION"])
        assertEquals("a &nbsp;b&cr;&lt;c&gt;", BaseAssetTools.encodeXmlValue("a  b\n<c>"))
    }

    @Test
    fun bundledBuiltinModsHaveValidManifestsAndSchemas() {
        val candidates = listOf(
            File("../app/src/main/assets/builtin_mods"),
            File("app/src/main/assets/builtin_mods")
        )
        val builtinDir = candidates.firstOrNull { it.isDirectory }
        assertNotNull("builtin_mods asset folder must exist", builtinDir)

        val tmp = Files.createTempDirectory("pvz_builtin_check").toFile()
        try {
            val storage = ModStorageManager(tmp)
            storage.ensureLayout()
            builtinDir!!.copyRecursively(storage.modsDir, overwrite = true)
            val mods = storage.scanInstalledMods()
            assertEquals("Expected 7 bundled built-in mods", 7, mods.size)
            for (m in mods) {
                assertTrue("Mod ${m.manifest.uniqueId} should have config_schema.json", m.hasConfigSchema)
                val schema = storage.loadConfigSchema(m)
                assertNotNull("Schema for ${m.manifest.uniqueId} must parse cleanly", schema)
                assertTrue(schema!!.fields.isNotEmpty())
            }
            val report = DependencyResolver.resolve(mods, ModProfile())
            assertEquals(7, report.orderedLoaded.size)
            assertTrue(report.errors.isEmpty())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun urlDownloaderClassifiesUrlsAndRejectsUnsafeSchemes() {
        assertTrue(ModUrlDownloader.classifyUrl("file:///etc/passwd").isFailure)
        assertTrue(ModUrlDownloader.classifyUrl("javascript:alert(1)").isFailure)
        assertTrue(ModUrlDownloader.classifyUrl("").isFailure)

        val ghRepo = ModUrlDownloader.classifyUrl("github.com/Waifuhtr/MyPvzMod").getOrThrow()
        assertEquals(ModUrlKind.GITHUB_REPO, ghRepo.kind)
        assertEquals("Waifuhtr", ghRepo.githubOwner)
        assertEquals("MyPvzMod", ghRepo.githubRepo)

        val ghBlob = ModUrlDownloader.classifyUrl(
            "https://github.com/Waifuhtr/Repo/blob/main/dist/pack.pvzmod"
        ).getOrThrow()
        assertEquals(ModUrlKind.DIRECT_ARCHIVE, ghBlob.kind)
        assertEquals("https://raw.githubusercontent.com/Waifuhtr/Repo/main/dist/pack.pvzmod", ghBlob.normalizedUrl)

        val ghRelease = ModUrlDownloader.classifyUrl(
            "https://github.com/Waifuhtr/Repo/releases/download/v1.0/pack.pvzmod"
        ).getOrThrow()
        assertEquals(ModUrlKind.DIRECT_ARCHIVE, ghRelease.kind)

        val releaseJson = """
            {
              "zipball_url": "https://api.github.com/repos/u/r/zipball/v1",
              "assets": [
                {"name": "source.zip", "browser_download_url": "https://example.com/source.zip"},
                {"name": "cool.pvzmod", "browser_download_url": "https://example.com/cool.pvzmod"}
              ]
            }
        """.trimIndent()
        assertEquals("https://example.com/cool.pvzmod", ModUrlDownloader.pickBestReleaseAssetUrl(releaseJson))
    }

    @Test
    fun baseAssetToolsValidatesGotyPakAndExtractsNestedArchive() {
        val tmp = Files.createTempDirectory("pvz_base_extract").toFile()
        try {
            // Build valid XOR-0xF7 GOTY main.pak header: 0xC0 0x4A 0xC0 0xBA + little-endian 0
            val plainHdr = byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte(), 0, 0, 0, 0, 0x80.toByte(), 0, 0, 0, 0, 0, 0, 0)
            val xorPak = ByteArray(plainHdr.size) { i -> (plainHdr[i].toInt() xor 0xF7).toByte() }
            assertTrue(BaseAssetTools.isValidGotyPakHeader(xorPak))
            assertFalse(BaseAssetTools.isValidGotyPakHeader(ByteArray(16) { 0x11 }))

            val archiveFile = File(tmp, "pvz_goty_bundle.zip")
            ZipOutputStream(archiveFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("PvZ_GOTY/Data/main.pak"))
                zos.write(xorPak)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("PvZ_GOTY/Data/Properties/default.xml"))
                zos.write("<Properties/>".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("PvZ_GOTY/README.txt"))
                zos.write("ignored".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            assertTrue(BaseAssetTools.archiveContainsValidGotyPak(archiveFile))

            val destBase = File(tmp, "base")
            val report = BaseAssetTools.extractBaseAssetsFromArchiveFile(archiveFile, destBase).getOrThrow()
            assertTrue(report.hasValidMainPak)
            assertTrue(report.hasPropertiesDir)
            assertEquals(2, report.extractedFiles)
            assertTrue(File(destBase, "main.pak").isFile)
            assertTrue(File(destBase, "properties/default.xml").isFile)
            assertFalse(File(destBase, "README.txt").exists())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun baseAssetToolsListsReadsPakEntriesAndParsesResourcesAlphaMap() {
        val tmp = Files.createTempDirectory("pvz_pak_read").toFile()
        try {
            val pakEntries = linkedMapOf(
                "reanim\\SelectorScreen_Adventure_button.png" to "PNG_ADVENTURE".toByteArray(),
                "images\\SelectorScreen_Options1.jpg" to "JPG_OPTIONS".toByteArray(),
                "images\\SelectorScreen_Options1_.png" to "MASK_OPTIONS".toByteArray(),
                "images\\SelectorScreen_Cloud1.png" to "CLOUD_BG".toByteArray(),
                "images\\ZombieNote1.jpg" to "NOTE_1".toByteArray(),
                "properties\\resources.xml" to """
                    <ResourceManifest>
                      <Resources id="Init">
                        <SetDefaults path="images" idprefix="IMAGE_"/>
                        <Image id="SELECTORSCREEN_OPTIONS1" path="SelectorScreen_Options1" alphaimage="SelectorScreen_Options1_"/>
                        <SetDefaults path="reanim" idprefix="IMAGE_REANIM_"/>
                        <Image id="SELECTORSCREEN_ADVENTURE_BUTTON" path="SelectorScreen_Adventure_button"/>
                      </Resources>
                    </ResourceManifest>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )

            // Build synthetic XOR-0xF7 PopCap PAK
            val plain = ByteArrayOutputStream()
            plain.write(byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte(), 0, 0, 0, 0))
            for ((name, bytes) in pakEntries) {
                val nameBytes = name.toByteArray(Charsets.UTF_8)
                plain.write(0) // flags
                plain.write(nameBytes.size)
                plain.write(nameBytes)
                val szBuf = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array()
                plain.write(szBuf)
                plain.write(ByteArray(8)) // timestamp
            }
            plain.write(0x80) // end of directory table
            for ((_, bytes) in pakEntries) {
                plain.write(bytes)
            }
            val xorBytes = plain.toByteArray().map { (it.toInt() xor 0xF7).toByte() }.toByteArray()
            val pakFile = File(tmp, "main.pak").apply { writeBytes(xorBytes) }

            val listed = BaseAssetTools.listPakEntries(pakFile)
            assertEquals(6, listed.size)
            assertEquals("reanim/SelectorScreen_Adventure_button.png", listed[0].originalPath)
            assertEquals("reanim/selectorscreen_adventure_button.png", listed[0].normalizedPath)

            val filteredMain = BaseAssetTools.readPakEntries(pakFile) {
                BaseAssetTools.isEditableUiAssetPath(it.normalizedPath, UiAssetExportScope.MAIN_MENU_AND_BANNERS)
            }
            assertEquals(3, filteredMain.size)
            assertEquals("PNG_ADVENTURE", String(filteredMain["reanim/selectorscreen_adventure_button.png"]!!.second))
            assertEquals("JPG_OPTIONS", String(filteredMain["images/selectorscreen_options1.jpg"]!!.second))
            assertEquals("MASK_OPTIONS", String(filteredMain["images/selectorscreen_options1_.png"]!!.second))
            assertFalse(filteredMain.containsKey("images/selectorscreen_cloud1.png"))
            assertFalse(filteredMain.containsKey("images/zombienote1.jpg"))

            val filteredAll = BaseAssetTools.readPakEntries(pakFile) {
                BaseAssetTools.isEditableUiAssetPath(it.normalizedPath, UiAssetExportScope.ALL_UI_AND_NOTES)
            }
            assertEquals(5, filteredAll.size)
            assertTrue(filteredAll.containsKey("images/selectorscreen_cloud1.png"))
            assertTrue(filteredAll.containsKey("images/zombienote1.jpg"))

            val xmlBytes = BaseAssetTools.readPakEntries(pakFile) {
                it.normalizedPath == "properties/resources.xml"
            }.values.first().second
            val alphaMap = BaseAssetTools.parseResourcesAlphaMap(String(xmlBytes, Charsets.UTF_8))
            assertEquals("images/selectorscreen_options1_", alphaMap["images/selectorscreen_options1"])
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun baseAssetToolsParsesCompiledReanimPngHeaderAndPlantScopes() {
        // 1. Build a synthetic PopCap compiled .reanim.compiled blob (0xDEADFED4 + uncompressed len + zlib stream)
        val rawPayload = (
            "dummy\u0000anim_idle\u0000anim_shooting\u0000" +
                "IMAGE_REANIM_PEASHOOTER_HEAD\u0000IMAGE_REANIM_PEASHOOTER_BLINK1\u0000IMAGE_PROJECTILEPEA\u0000"
            ).toByteArray(Charsets.ISO_8859_1)
        val deflater = java.util.zip.Deflater()
        deflater.setInput(rawPayload)
        deflater.finish()
        val compOut = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) compOut.write(buf, 0, n)
        }
        deflater.end()

        val blob = ByteArrayOutputStream()
        val hdr = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(0xDEADFED4.toInt())
            .putInt(rawPayload.size)
            .array()
        blob.write(hdr)
        blob.write(compOut.toByteArray())

        val parsed = BaseAssetTools.parseReanimBytes(blob.toByteArray())
        assertTrue("reanim/peashooter_head" in parsed.imageBases)
        assertTrue("reanim/peashooter_blink1" in parsed.imageBases)
        assertTrue("images/projectilepea" in parsed.imageBases)
        assertEquals(listOf("anim_idle", "anim_shooting"), parsed.animTracks)

        // 2. Verify PNG IHDR dimension reader (320 x 160)
        val pngHdr = ByteArray(24)
        pngHdr[0] = 0x89.toByte(); pngHdr[1] = 0x50; pngHdr[2] = 0x4E; pngHdr[3] = 0x47
        pngHdr[4] = 0x0D; pngHdr[5] = 0x0A; pngHdr[6] = 0x1A; pngHdr[7] = 0x0A
        java.nio.ByteBuffer.wrap(pngHdr, 16, 8).order(java.nio.ByteOrder.BIG_ENDIAN).putInt(320).putInt(160)
        assertEquals(320 to 160, BaseAssetTools.readPngDimensions(pngHdr))

        // 3. Verify PLANTS_ONLY vs PLANTS_AND_ZOMBIES path filters
        assertTrue(BaseAssetTools.isEditableUiAssetPath("reanim/PeaShooter_Head.png", UiAssetExportScope.PLANTS_ONLY))
        assertTrue(BaseAssetTools.isEditableUiAssetPath("reanim/Caltrop_spike1.png", UiAssetExportScope.PLANTS_ONLY))
        assertTrue(BaseAssetTools.isEditableUiAssetPath("images/ProjectilePea.png", UiAssetExportScope.PLANTS_ONLY))
        assertFalse(BaseAssetTools.isEditableUiAssetPath("reanim/Zombie_head.png", UiAssetExportScope.PLANTS_ONLY))
        assertFalse(BaseAssetTools.isEditableUiAssetPath("reanim/SelectorScreen_Adventure_button.png", UiAssetExportScope.PLANTS_ONLY))
        assertTrue(BaseAssetTools.isEditableUiAssetPath("reanim/Zombie_head.png", UiAssetExportScope.PLANTS_AND_ZOMBIES))
        assertTrue(BaseAssetTools.PLANT_CATALOG.size >= 49)
    }
}
