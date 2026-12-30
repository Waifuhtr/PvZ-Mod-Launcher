/*
 * PvZ-SMAPI (LawnLoader) — Core Mod Types & Manifest Schema
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODTYPES_H
#define PVZP_MODDING_MODTYPES_H

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>
#include <unordered_map>
#include <nlohmann/json.hpp>

namespace PvzMod
{

struct SemVer
{
	int major = 0;
	int minor = 0;
	int patch = 0;
	std::string prerelease;

	static std::optional<SemVer> Parse(std::string_view text);
	std::string ToString() const;

	bool operator==(const SemVer& other) const noexcept;
	bool operator!=(const SemVer& other) const noexcept { return !(*this == other); }
	bool operator<(const SemVer& other) const noexcept;
	bool operator<=(const SemVer& other) const noexcept { return (*this < other) || (*this == other); }
	bool operator>(const SemVer& other) const noexcept { return other < *this; }
	bool operator>=(const SemVer& other) const noexcept { return !(*this < other); }
};

struct DependencySpec
{
	std::string uniqueId;
	std::optional<SemVer> minimumVersion;
	bool isRequired = true;
};

struct ConflictSpec
{
	std::string uniqueId;
	std::string reason;
};

struct ModManifest
{
	int schemaVersion = 1;
	std::string uniqueId;
	std::string name;
	std::string author;
	SemVer version;
	std::optional<SemVer> minimumApiVersion;
	std::string description;
	std::string entryLua;
	std::string contentFile;
	std::string configSchema;
	std::string contentPackFor;
	std::vector<DependencySpec> dependencies;
	std::vector<ConflictSpec> conflicts;
	std::vector<std::string> updateKeys;
	std::vector<std::string> tags;

	static std::optional<ModManifest> ParseJson(const nlohmann::json& j, std::string& outError);
	static std::optional<ModManifest> LoadFromFile(const std::string& filePath, std::string& outError);
};

enum class ModState : uint8_t
{
	Discovered,
	Disabled,
	FailedManifest,
	FailedApiVersion,
	FailedDependency,
	FailedConflict,
	FailedCyclic,
	FailedRuntime,
	SuspendedByCircuitBreaker,
	Loaded
};

struct ModEntry
{
	ModManifest manifest;
	std::string rootPath;        // directory path or .pvzmod/.zip path
	bool isArchive = false;
	bool enabled = true;
	int userOrder = 0;
	ModState state = ModState::Discovered;
	std::string statusReason;
	uint32_t consecutiveErrors = 0;
	double lastTickMs = 0.0;
	double totalTickMs = 0.0;
};

struct ModProfileConfig
{
	std::string profileId = "default";
	std::string displayName = "Default";
	bool safeMode = false;
	bool vanillaMode = false;
	std::vector<std::string> enabledMods;
	std::vector<std::string> loadOrder;

	static ModProfileConfig LoadFromFile(const std::string& filePath);
	bool SaveToFile(const std::string& filePath) const;
};

struct ResolveReport
{
	std::vector<ModEntry> orderedLoaded;
	std::vector<ModEntry> skipped;
	std::vector<std::string> warnings;
	std::vector<std::string> errors;
};

std::string NormalizeModId(std::string_view id);

} // namespace PvzMod

#endif // PVZP_MODDING_MODTYPES_H
