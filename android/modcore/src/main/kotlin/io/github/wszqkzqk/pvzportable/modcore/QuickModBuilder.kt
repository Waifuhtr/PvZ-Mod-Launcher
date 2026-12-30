package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class QuickPlantTweak(
    val plantKey: String,
    val cost: Int? = null,
    val refreshTime: Int? = null,
    val health: Int? = null
)

data class QuickFusionSpec(
    val id: String,
    val basePlant: String,
    val catalystPlant: String,
    val resultPlant: String
)

data class QuickModSpec(
    val uniqueId: String,
    val name: String,
    val author: String = "Oyuncu",
    val version: String = "1.0.0",
    val description: String = "",
    val plantTweaks: List<QuickPlantTweak> = emptyList(),
    val fusions: List<QuickFusionSpec> = emptyList(),
    val luaScript: String = ""
)

object QuickModBuilder {
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun buildFiles(spec: QuickModSpec): Map<String, String> {
        val cleanId = ModStorageManager.sanitizeId(spec.uniqueId).ifBlank { "custom.mod" }
        val hasContent = spec.plantTweaks.isNotEmpty() || spec.fusions.isNotEmpty()
        val hasLua = spec.luaScript.isNotBlank()

        val manifest = ModManifest(
            schemaVersion = 1,
            uniqueId = cleanId,
            name = spec.name.ifBlank { cleanId },
            author = spec.author.ifBlank { "Oyuncu" },
            version = spec.version.ifBlank { "1.0.0" },
            minimumApiVersion = "1.0.0",
            description = spec.description,
            entryLua = if (hasLua) "main.lua" else "",
            contentFile = if (hasContent) "content.json" else ""
        )

        val files = linkedMapOf<String, String>()
        files["manifest.json"] = json.encodeToString(manifest)

        if (hasContent) {
            val contentObj = buildJsonObject {
                put("Format", "1.0")
                put("Changes", buildJsonArray {
                    if (spec.plantTweaks.isNotEmpty()) {
                        add(buildJsonObject {
                            put("Action", "EditData")
                            put("Target", "Data/Plants")
                            put("Entries", buildJsonObject {
                                for (t in spec.plantTweaks) {
                                    put(t.plantKey, buildJsonObject {
                                        t.cost?.let { put("cost", it) }
                                        t.refreshTime?.let { put("refreshTime", it) }
                                        t.health?.let { put("health", it) }
                                    })
                                }
                            })
                        })
                    }
                    if (spec.fusions.isNotEmpty()) {
                        add(buildJsonObject {
                            put("Action", "EditData")
                            put("Target", "Data/Fusions")
                            put("Entries", buildJsonObject {
                                for (f in spec.fusions) {
                                    put(f.id, buildJsonObject {
                                        put("base", f.basePlant)
                                        put("catalyst", f.catalystPlant)
                                        put("result", f.resultPlant)
                                    })
                                }
                            })
                        })
                    }
                })
            }
            files["content.json"] = json.encodeToString(JsonObject.serializer(), contentObj)
        }

        if (hasLua) {
            files["main.lua"] = spec.luaScript
        }
        return files
    }

    fun installDirectly(storage: ModStorageManager, spec: QuickModSpec): File {
        storage.ensureLayout()
        val cleanId = ModStorageManager.sanitizeId(spec.uniqueId).ifBlank { "custom.mod" }
        val modDir = File(storage.modsDir, cleanId)
        if (modDir.exists()) modDir.deleteRecursively()
        modDir.mkdirs()
        for ((rel, text) in buildFiles(spec)) {
            val out = File(modDir, rel)
            out.parentFile?.mkdirs()
            out.writeText(text)
        }
        return modDir
    }

    fun exportToPvzModZip(spec: QuickModSpec, outputStream: OutputStream) {
        val cleanId = ModStorageManager.sanitizeId(spec.uniqueId).ifBlank { "custom.mod" }
        ZipOutputStream(outputStream).use { zos ->
            for ((rel, text) in buildFiles(spec)) {
                zos.putNextEntry(ZipEntry("$cleanId/$rel"))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }
}
