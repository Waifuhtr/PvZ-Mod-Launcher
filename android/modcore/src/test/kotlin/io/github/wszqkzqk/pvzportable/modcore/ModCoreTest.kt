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
            assertEquals("Expected 5 bundled built-in mods", 5, mods.size)
            for (m in mods) {
                assertTrue("Mod ${m.manifest.uniqueId} should have config_schema.json", m.hasConfigSchema)
                val schema = storage.loadConfigSchema(m)
                assertNotNull("Schema for ${m.manifest.uniqueId} must parse cleanly", schema)
                assertTrue(schema!!.fields.isNotEmpty())
            }
            val report = DependencyResolver.resolve(mods, ModProfile())
            assertEquals(5, report.orderedLoaded.size)
            assertTrue(report.errors.isEmpty())
        } finally {
            tmp.deleteRecursively()
        }
    }
}
