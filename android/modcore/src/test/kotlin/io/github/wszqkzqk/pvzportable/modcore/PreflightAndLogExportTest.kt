package io.github.wszqkzqk.pvzportable.modcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

class PreflightAndLogExportTest {

    private fun createValidBaseAssets(storage: ModStorageManager) {
        storage.ensureLayout()
        val pak = File(storage.baseDir, "main.pak")
        // GOTY XOR-0xF7 magic header + minimal padding
        val magic = byteArrayOf(0xC0.toByte(), 0x4A, 0xC0.toByte(), 0xBA.toByte(), 0x00, 0x00, 0x00, 0x00)
        pak.writeBytes(magic.map { (it.toInt() xor 0xF7).toByte() }.toByteArray())
        val props = File(storage.baseDir, "properties").apply { mkdirs() }
        File(props, "LawnStrings.txt").writeText("[DUMMY]\nHello\n")
    }

    @Test
    fun preflightPassesValidModsAndQuarantinesBrokenJsonOrLuaMods() {
        val tmp = Files.createTempDirectory("pvz_preflight").toFile()
        try {
            val storage = ModStorageManager(tmp)
            createValidBaseAssets(storage)

            // 1. Healthy mod
            val goodDir = File(storage.modsDir, "author.good").apply { mkdirs() }
            File(goodDir, "manifest.json").writeText(
                """{"UniqueID":"author.good","Name":"Sağlam Mod","Version":"1.0.0","EntryLua":"main.lua","ContentFile":"content.json"}"""
            )
            File(goodDir, "content.json").writeText(
                """{"Format":"1.0","Changes":[{"Action":"EditData","Target":"Data/Plants","Entries":{"peashooter":{"cost":75}}}]}"""
            )
            File(goodDir, "main.lua").writeText(
                """
                local mod = ...
                mod.events.on("LevelStarted", function()
                    local cfg = mod.config["enabled"]
                    if cfg ~= false then
                        mod.board.addSun(50)
                    end
                end)
                """.trimIndent()
            )

            // 2. Broken JSON mod
            val badJsonDir = File(storage.modsDir, "author.badjson").apply { mkdirs() }
            File(badJsonDir, "manifest.json").writeText(
                """{"UniqueID":"author.badjson","Name":"Bozuk JSON Mod","Version":"1.0.0","ContentFile":"content.json"}"""
            )
            File(badJsonDir, "content.json").writeText("""{"Format":"1.0","Changes":[{BROKEN""")

            // 3. Bad Lua syntax + invalid API call mod
            val badLuaDir = File(storage.modsDir, "author.badlua").apply { mkdirs() }
            File(badLuaDir, "manifest.json").writeText(
                """{"UniqueID":"author.badlua","Name":"Bozuk Lua Mod","Version":"1.0.0","EntryLua":"main.lua"}"""
            )
            File(badLuaDir, "main.lua").writeText(
                """
                local mod = ...
                mod.events.on("PlantPlanted", function(e)
                    if mod.config.get("x") then
                        mod.ui.showToast("hi")
                    end
                end)
                """.trimIndent()
            )

            // 4. Unclosed Lua block mod
            val badSyntaxDir = File(storage.modsDir, "author.badsyntax").apply { mkdirs() }
            File(badSyntaxDir, "manifest.json").writeText(
                """{"UniqueID":"author.badsyntax","Name":"Eksik End Mod","Version":"1.0.0","EntryLua":"main.lua"}"""
            )
            File(badSyntaxDir, "main.lua").writeText(
                """
                local mod = ...
                local function broken()
                    if true then
                        return 1
                end
                """.trimIndent()
            )

            val profile = storage.loadProfile("default")
            val progressEvents = mutableListOf<Int>()
            val report = ModPreflightValidator.runPreflight(storage, profile) { p ->
                progressEvents += p.percent
            }

            assertTrue(report.baseAssetsOk)
            assertTrue(report.hasErrors)
            assertEquals(1, report.passedMods.size)
            assertEquals("author.good", report.passedMods[0].manifest.uniqueId)

            assertEquals(3, report.failedMods.size)
            val failedIds = report.failedModIds.toSet()
            assertTrue("author.badjson" in failedIds)
            assertTrue("author.badlua" in failedIds)
            assertTrue("author.badsyntax" in failedIds)
            assertTrue(progressEvents.isNotEmpty() && progressEvents.last() == 100)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun preflightAllowsMultilineStringConcatBeforeEnd() {
        val issues = mutableListOf<PreflightIssue>()
        val lua = """
            local mod = ...
            mod.console.registerCommand("fusion_check", "test", function()
                local s1 = 1000
                return "Seeds -> F1=" .. tostring(s1) ..
                    " | Tarifler: F1+F1->F2"
            end)
        """.trimIndent()
        ModPreflightValidator.validateLuaScript("custom.test", "Test", "main.lua", lua, issues)
        assertTrue("Expected zero issues for string concat before end, got: $issues", issues.isEmpty())
    }

    @Test
    fun preflightHandlesBuiltinModsCleanlyWithoutFalsePositives() {
        val builtinRoot = File("..", "app/src/main/assets/builtin_mods")
        if (!builtinRoot.isDirectory) return
        val tmp = Files.createTempDirectory("pvz_builtin_preflight").toFile()
        try {
            val storage = ModStorageManager(tmp)
            createValidBaseAssets(storage)
            builtinRoot.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    child.copyRecursively(File(storage.modsDir, child.name), overwrite = true)
                }
            }
            val report = ModPreflightValidator.runPreflight(storage, storage.loadProfile("default"))
            assertTrue("Builtin mods should have zero preflight errors, got: ${report.failedMods}", report.failedMods.isEmpty())
            assertTrue(report.passedMods.size >= 6)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun logExportToolsCreatesSingleLogAndCompleteDiagnosticZip() {
        val tmp = Files.createTempDirectory("pvz_log_export").toFile()
        try {
            val storage = ModStorageManager(tmp)
            createValidBaseAssets(storage)
            File(storage.logsDir, "smapi-latest.log").writeText("[12:00:00 SMAPI INFO ] Boot ok\n[12:00:01 SMAPI ERROR] Boom\n")
            File(storage.logsDir, "smapi-prev.log").writeText("[11:00:00 SMAPI INFO ] Previous run\n")

            val singleOut = File(tmp, "shared/smapi.log")
            LogExportTools.writeSingleLogTo(storage, singleOut)
            assertTrue(singleOut.isFile)
            assertTrue(singleOut.readText().contains("Boot ok"))

            val baos = ByteArrayOutputStream()
            val count = LogExportTools.writeDiagnosticsZip(
                storage = storage,
                activeProfile = storage.loadProfile("default"),
                outputStream = baos,
                metadata = LogShareMetadata(appVersion = "1.2.3", deviceSummary = "Redmi Note 13 4G", androidVersion = "Android 15")
            )
            assertTrue(count >= 5)

            val entries = mutableMapOf<String, String>()
            ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
            assertTrue("smapi-latest.log" in entries)
            assertTrue("smapi-prev.log" in entries)
            assertTrue("profile.json" in entries)
            assertTrue("system-info.txt" in entries)
            assertTrue("mods-summary.txt" in entries)
            assertTrue(entries["system-info.txt"]!!.contains("Redmi Note 13 4G"))
            assertFalse(entries["smapi-latest.log"]!!.isBlank())
        } finally {
            tmp.deleteRecursively()
        }
    }
}
