/*
 * PvZ-SMAPI (LawnLoader) — Backwards-Compatible v4 TLV Mod Save Serializer Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModSaveSerializer.h"
#include "ModEngine.h"
#include "ModLogger.h"
#include "ModRegistry.h"
#include "StatusEffectEngine.h"

#include <nlohmann/json.hpp>
#include <unordered_set>

namespace PvzMod
{

std::vector<uint8_t> ModSaveSerializer::BuildMetadataChunk()
{
	nlohmann::json modsArr = nlohmann::json::array();
	for (const auto& m : ModEngine::Instance().LastResolveReport().orderedLoaded)
	{
		modsArr.push_back({
			{"id", m.manifest.uniqueId},
			{"version", m.manifest.version.ToString()}
		});
	}

	nlohmann::json doc{
		{"schema", 1},
		{"apiVersion", kModApiVersion},
		{"mods", modsArr},
		{"customSeeds", ModRegistry::Instance().ExportSeedIdMap()},
		{"customZombies", ModRegistry::Instance().ExportZombieIdMap()}
	};

	std::string text = doc.dump();
	return std::vector<uint8_t>(text.begin(), text.end());
}

std::vector<uint8_t> ModSaveSerializer::BuildModDataChunk()
{
	nlohmann::json doc{
		{"schema", 1},
		{"statusEffects", StatusEffectEngine::Instance().SerializeAll()},
		{"entityData", EntityModDataStore::Instance().SerializeAll()}
	};
	std::string text = doc.dump();
	return std::vector<uint8_t>(text.begin(), text.end());
}

bool ModSaveSerializer::ParseMetadataChunk(const uint8_t* data, size_t size, SaveIdRemapTable& outRemap)
{
	outRemap = {};
	if (!data || size == 0) return true;
	try
	{
		auto doc = nlohmann::json::parse(data, data + size);
		if (!doc.is_object()) return false;

		std::unordered_set<std::string> activeMods;
		for (const auto& m : ModEngine::Instance().LastResolveReport().orderedLoaded)
			activeMods.insert(NormalizeModId(m.manifest.uniqueId));

		if (doc.contains("mods") && doc["mods"].is_array())
		{
			for (const auto& m : doc["mods"])
			{
				std::string id = m.value("id", "");
				if (!id.empty() && !activeMods.count(NormalizeModId(id)))
				{
					outRemap.missingMods.push_back(id);
					ModLogger::Instance().Warn("SaveV4", "Save references mod not active in current profile: " + id);
				}
			}
		}

		auto& reg = ModRegistry::Instance();
		if (doc.contains("customSeeds") && doc["customSeeds"].is_object())
		{
			for (auto& [nsId, savedIdJson] : doc["customSeeds"].items())
			{
				if (!savedIdJson.is_number_integer()) continue;
				int32_t savedId = savedIdJson.get<int32_t>();
				int32_t curId = reg.ResolveSeedId(nsId); // -1 if removed
				outRemap.seedRemap[savedId] = curId;
			}
		}
		if (doc.contains("customZombies") && doc["customZombies"].is_object())
		{
			for (auto& [nsId, savedIdJson] : doc["customZombies"].items())
			{
				if (!savedIdJson.is_number_integer()) continue;
				int32_t savedId = savedIdJson.get<int32_t>();
				int32_t curId = reg.ResolveZombieId(nsId); // -1 if removed
				outRemap.zombieRemap[savedId] = curId;
			}
		}
		return true;
	}
	catch (const std::exception& ex)
	{
		ModLogger::Instance().Error("SaveV4", std::string("Failed parsing mod metadata chunk: ") + ex.what());
		return false;
	}
}

bool ModSaveSerializer::ParseModDataChunk(const uint8_t* data, size_t size)
{
	if (!data || size == 0) return true;
	try
	{
		auto doc = nlohmann::json::parse(data, data + size);
		if (!doc.is_object()) return false;
		if (doc.contains("statusEffects"))
			StatusEffectEngine::Instance().DeserializeAll(doc["statusEffects"]);
		if (doc.contains("entityData"))
			EntityModDataStore::Instance().DeserializeAll(doc["entityData"]);
		return true;
	}
	catch (const std::exception& ex)
	{
		ModLogger::Instance().Error("SaveV4", std::string("Failed parsing mod data chunk: ") + ex.what());
		return false;
	}
}

} // namespace PvzMod
