package io.github.wszqkzqk.pvzportable.modcore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: String = ""
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (prerelease.isEmpty() != other.prerelease.isEmpty()) {
            return if (prerelease.isNotEmpty()) -1 else 1
        }
        return prerelease.compareTo(other.prerelease)
    }

    override fun toString(): String =
        if (prerelease.isEmpty()) "$major.$minor.$patch" else "$major.$minor.$patch-$prerelease"

    companion object {
        fun parse(raw: String): SemVer? {
            val trimmed = raw.trim().removePrefix("v").removePrefix("V")
            if (trimmed.isEmpty()) return null
            val dash = trimmed.indexOf('-')
            val core = if (dash >= 0) trimmed.substring(0, dash) else trimmed
            val pre = if (dash >= 0) trimmed.substring(dash + 1) else ""
            val parts = core.split('.')
            if (parts.isEmpty() || parts.size > 3) return null
            val maj = parts[0].toIntOrNull() ?: return null
            val min = if (parts.size >= 2) parts[1].toIntOrNull() ?: return null else 0
            val pat = if (parts.size >= 3) parts[2].toIntOrNull() ?: return null else 0
            return SemVer(maj, min, pat, pre)
        }
    }
}

@Serializable
data class DependencySpec(
    @SerialName("UniqueID") val uniqueId: String,
    @SerialName("MinimumVersion") val minimumVersion: String? = null,
    @SerialName("IsRequired") val isRequired: Boolean = true
)

@Serializable
data class ConflictSpec(
    @SerialName("UniqueID") val uniqueId: String,
    @SerialName("Reason") val reason: String = "Çakışan mod"
)

@Serializable
data class ModManifest(
    @SerialName("SchemaVersion") val schemaVersion: Int = 1,
    @SerialName("UniqueID") val uniqueId: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Author") val author: String = "Bilinmiyor",
    @SerialName("Version") val version: String = "1.0.0",
    @SerialName("MinimumApiVersion") val minimumApiVersion: String? = null,
    @SerialName("Description") val description: String = "",
    @SerialName("EntryLua") val entryLua: String = "",
    @SerialName("ContentFile") val contentFile: String = "",
    @SerialName("ConfigSchema") val configSchema: String = "",
    @SerialName("ContentPackFor") val contentPackFor: String = "",
    @SerialName("Dependencies") val dependencies: List<DependencySpec> = emptyList(),
    @SerialName("Conflicts") val conflicts: List<ConflictSpec> = emptyList(),
    @SerialName("UpdateKeys") val updateKeys: List<String> = emptyList(),
    @SerialName("Tags") val tags: List<String> = emptyList()
) {
    fun displayName(): String = name.ifBlank { uniqueId }
    fun parsedVersion(): SemVer = SemVer.parse(version) ?: SemVer(1, 0, 0)
}

@Serializable
data class ConfigFieldSchema(
    val key: String,
    val type: String = "bool", // bool, int, float, enum, string
    val label: String = "",
    val description: String = "",
    val default: JsonElement? = null,
    val min: Double? = null,
    val max: Double? = null,
    val step: Double? = null,
    val options: List<String> = emptyList(),
    val section: String = ""
)

@Serializable
data class ConfigSchema(
    val title: String = "",
    val fields: List<ConfigFieldSchema> = emptyList()
)

@Serializable
data class ModProfile(
    val profileId: String = "default",
    val displayName: String = "Varsayılan (Modlu)",
    val safeMode: Boolean = false,
    val vanillaMode: Boolean = false,
    val enabledMods: List<String> = emptyList(),
    val loadOrder: List<String> = emptyList()
)

data class InstalledMod(
    val manifest: ModManifest,
    val rootPath: String,
    val isArchive: Boolean,
    val hasConfigSchema: Boolean,
    val assetPaths: List<String> = emptyList()
)

enum class ResolveStatus {
    LOADED,
    DISABLED,
    FAILED_API_VERSION,
    FAILED_DEPENDENCY,
    FAILED_CONFLICT,
    FAILED_CYCLIC
}

data class ResolvedModEntry(
    val mod: InstalledMod,
    val status: ResolveStatus,
    val reason: String = ""
)

data class ResolveReport(
    val orderedLoaded: List<ResolvedModEntry>,
    val skipped: List<ResolvedModEntry>,
    val errors: List<String>
)

data class AssetConflict(
    val virtualPath: String,
    val winnerModId: String,
    val allModIds: List<String>
)

@Serializable
data class CrashGuardInfo(
    val profileId: String = "default",
    val stage: String = "",
    val activeMod: String = "",
    val timestampMs: Long = 0L
)

data class V4SaveSummary(
    val fileName: String,
    val sizeBytes: Long,
    val crcValid: Boolean,
    val chunkTypes: List<Int>,
    val modIds: List<String>
)

fun normalizeModId(id: String): String = id.trim().lowercase()
