/*
 * PvZ-SMAPI (LawnLoader) — Dynamic Registries Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModRegistry.h"
#include "ModTypes.h"

#include <algorithm>
#include <cctype>

namespace PvzMod
{

static std::string ToLowerKey(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
		out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	return out;
}

static std::string CompactAlphaNum(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
	{
		unsigned char u = static_cast<unsigned char>(c);
		if (std::isalnum(u) || c == ':')
			out.push_back(static_cast<char>(std::tolower(u)));
	}
	return out;
}

ModRegistry& ModRegistry::Instance()
{
	static ModRegistry sInstance;
	return sInstance;
}

void ModRegistry::Reset()
{
	mPlants.clear();
	mPlantByName.clear();
	mNextCustomSeedId = kCustomSeedBase;

	mZombies.clear();
	mZombieByName.clear();
	mNextCustomZombieId = kCustomZombieBase;

	mProjectiles.clear();
	mProjectileByName.clear();
	mNextCustomProjectileId = kCustomProjectileBase;

	mFusions.clear();
	mLevels.clear();
	mNextCustomLevelId = kCustomLevelBase;

	mAudio.clear();
	mStoreItems.clear();
}

void ModRegistry::SeedVanillaDefaults()
{
	// Core vanilla lookup names for headless tests and Content Patcher resolution;
	// full game binary also syncs exact gPlantDefs/gZombieDefs/gProjectileDefinition at boot.
	static const std::pair<int32_t, const char*> kVanillaSeeds[] = {
		{0, "peashooter"}, {1, "sunflower"}, {2, "cherry_bomb"}, {3, "wall_nut"},
		{4, "potato_mine"}, {5, "snow_pea"}, {6, "chomper"}, {7, "repeater"},
		{8, "puff_shroom"}, {9, "sun_shroom"}, {10, "fume_shroom"}, {11, "grave_buster"},
		{12, "hypno_shroom"}, {13, "scaredy_shroom"}, {14, "ice_shroom"}, {15, "doom_shroom"},
		{16, "lily_pad"}, {17, "squash"}, {18, "threepeater"}, {19, "tangle_kelp"},
		{20, "jalapeno"}, {21, "spikeweed"}, {22, "torchwood"}, {23, "tall_nut"},
		{24, "sea_shroom"}, {25, "plantern"}, {26, "cactus"}, {27, "blover"},
		{28, "split_pea"}, {29, "starfruit"}, {30, "pumpkin"}, {31, "magnet_shroom"},
		{32, "cabbage_pult"}, {33, "flower_pot"}, {34, "kernel_pult"}, {35, "coffee_bean"},
		{36, "garlic"}, {37, "umbrella_leaf"}, {38, "marigold"}, {39, "melon_pult"},
		{40, "gatling_pea"}, {41, "twin_sunflower"}, {42, "gloom_shroom"}, {43, "cattail"},
		{44, "winter_melon"}, {45, "gold_magnet"}, {46, "spikerock"}, {47, "cob_cannon"},
		{48, "imitater"}, {49, "explode_o_nut"}, {50, "giant_wallnut"}, {51, "sprout"},
		{52, "leftpeater"}
	};
	for (const auto& [id, name] : kVanillaSeeds)
	{
		if (!mPlants.count(id))
		{
			PlantStatsRecord rec;
			rec.seedType = id;
			rec.namespacedId = std::string("vanilla:") + name;
			rec.displayName = name;
			rec.isCustom = false;
			SetVanillaPlant(rec);
		}
	}

	static const std::pair<int32_t, const char*> kVanillaZombies[] = {
		{0, "zombie"}, {1, "flag_zombie"}, {2, "conehead_zombie"}, {3, "pole_vaulting_zombie"},
		{4, "buckethead_zombie"}, {5, "newspaper_zombie"}, {6, "screen_door_zombie"}, {7, "football_zombie"},
		{8, "dancing_zombie"}, {9, "backup_dancer"}, {10, "ducky_tube_zombie"}, {11, "snorkel_zombie"},
		{12, "zamboni"}, {13, "zombie_bobsled_team"}, {14, "dolphin_rider_zombie"}, {15, "jack_in_the_box_zombie"},
		{16, "balloon_zombie"}, {17, "digger_zombie"}, {18, "pogo_zombie"}, {19, "zombie_yeti"},
		{20, "bungee_zombie"}, {21, "ladder_zombie"}, {22, "catapult_zombie"}, {23, "gargantuar"},
		{24, "imp"}, {25, "boss"}, {32, "redeyed_gargantuar"}
	};
	for (const auto& [id, name] : kVanillaZombies)
	{
		if (!mZombies.count(id))
		{
			ZombieStatsRecord rec;
			rec.zombieType = id;
			rec.namespacedId = std::string("vanilla:") + name;
			rec.displayName = name;
			rec.isCustom = false;
			SetVanillaZombie(rec);
		}
	}

	static const std::tuple<int32_t, const char*, int32_t> kVanillaProj[] = {
		{0, "pea", 20}, {1, "snowpea", 20}, {2, "cabbage", 40}, {3, "melon", 80},
		{4, "puff", 20}, {5, "wintermelon", 80}, {6, "fireball", 40}, {7, "star", 20},
		{8, "spike", 20}, {9, "basketball", 75}, {10, "kernel", 20}, {11, "cobbig", 300},
		{12, "butter", 40}, {13, "zombie_pea", 20}
	};
	for (const auto& [id, name, dmg] : kVanillaProj)
	{
		if (!mProjectiles.count(id))
		{
			ProjectileStatsRecord rec;
			rec.projectileType = id;
			rec.namespacedId = std::string("vanilla:") + name;
			rec.damage = dmg;
			rec.isCustom = false;
			SetVanillaProjectile(rec);
		}
	}
}

std::string ModRegistry::MakeNamespacedId(std::string_view modId, std::string_view localId)
{
	if (localId.find(':') != std::string_view::npos)
		return ToLowerKey(localId);
	return ToLowerKey(modId) + ":" + ToLowerKey(localId);
}

void ModRegistry::SetVanillaPlant(const PlantStatsRecord& rec)
{
	PlantStatsRecord copy = rec;
	copy.isCustom = false;
	std::string nsKey = ToLowerKey(copy.namespacedId);
	mPlants[copy.seedType] = copy;
	if (!nsKey.empty())
	{
		mPlantByName[nsKey] = copy.seedType;
		auto colon = nsKey.find(':');
		if (colon != std::string::npos)
		{
			std::string local = nsKey.substr(colon + 1);
			mPlantByName[local] = copy.seedType;
			std::string compact = CompactAlphaNum(local);
			if (!compact.empty() && compact != local)
				mPlantByName[compact] = copy.seedType;
		}
	}
}

int32_t ModRegistry::RegisterCustomPlant(const std::string& ownerModId, PlantStatsRecord rec)
{
	std::string nsKey = MakeNamespacedId(ownerModId, rec.namespacedId);
	rec.namespacedId = nsKey;
	rec.ownerModId = ownerModId;
	rec.isCustom = true;

	if (auto it = mPlantByName.find(nsKey); it != mPlantByName.end())
	{
		rec.seedType = it->second;
		mPlants[rec.seedType] = std::move(rec);
		return it->second;
	}

	int32_t id = mNextCustomSeedId++;
	rec.seedType = id;
	mPlants[id] = std::move(rec);
	mPlantByName[nsKey] = id;
	return id;
}

PlantStatsRecord* ModRegistry::FindPlant(int32_t seedType)
{
	auto it = mPlants.find(seedType);
	return it != mPlants.end() ? &it->second : nullptr;
}

const PlantStatsRecord* ModRegistry::FindPlant(int32_t seedType) const
{
	auto it = mPlants.find(seedType);
	return it != mPlants.end() ? &it->second : nullptr;
}

PlantStatsRecord* ModRegistry::FindPlantById(std::string_view namespacedId)
{
	int32_t id = ResolveSeedId(namespacedId);
	return id >= 0 ? FindPlant(id) : nullptr;
}

const PlantStatsRecord* ModRegistry::FindPlantById(std::string_view namespacedId) const
{
	int32_t id = ResolveSeedId(namespacedId);
	return id >= 0 ? FindPlant(id) : nullptr;
}

int32_t ModRegistry::ResolveSeedId(std::string_view nameOrId) const
{
	std::string key = ToLowerKey(nameOrId);
	if (auto it = mPlantByName.find(key); it != mPlantByName.end())
		return it->second;
	if (auto it = mPlantByName.find("vanilla:" + key); it != mPlantByName.end())
		return it->second;
	return -1;
}

std::vector<const PlantStatsRecord*> ModRegistry::GetCustomPlants() const
{
	std::vector<const PlantStatsRecord*> out;
	for (const auto& [id, rec] : mPlants)
	{
		if (rec.isCustom) out.push_back(&rec);
	}
	std::sort(out.begin(), out.end(), [](const auto* a, const auto* b) { return a->seedType < b->seedType; });
	return out;
}

void ModRegistry::SetVanillaZombie(const ZombieStatsRecord& rec)
{
	ZombieStatsRecord copy = rec;
	copy.isCustom = false;
	std::string nsKey = ToLowerKey(copy.namespacedId);
	mZombies[copy.zombieType] = copy;
	if (!nsKey.empty())
	{
		mZombieByName[nsKey] = copy.zombieType;
		auto colon = nsKey.find(':');
		if (colon != std::string::npos)
			mZombieByName[nsKey.substr(colon + 1)] = copy.zombieType;
	}
}

int32_t ModRegistry::RegisterCustomZombie(const std::string& ownerModId, ZombieStatsRecord rec)
{
	std::string nsKey = MakeNamespacedId(ownerModId, rec.namespacedId);
	rec.namespacedId = nsKey;
	rec.ownerModId = ownerModId;
	rec.isCustom = true;

	if (auto it = mZombieByName.find(nsKey); it != mZombieByName.end())
	{
		rec.zombieType = it->second;
		mZombies[rec.zombieType] = std::move(rec);
		return it->second;
	}

	int32_t id = mNextCustomZombieId++;
	rec.zombieType = id;
	mZombies[id] = std::move(rec);
	mZombieByName[nsKey] = id;
	return id;
}

ZombieStatsRecord* ModRegistry::FindZombie(int32_t zombieType)
{
	auto it = mZombies.find(zombieType);
	return it != mZombies.end() ? &it->second : nullptr;
}

const ZombieStatsRecord* ModRegistry::FindZombie(int32_t zombieType) const
{
	auto it = mZombies.find(zombieType);
	return it != mZombies.end() ? &it->second : nullptr;
}

ZombieStatsRecord* ModRegistry::FindZombieById(std::string_view namespacedId)
{
	int32_t id = ResolveZombieId(namespacedId);
	return id >= 0 ? FindZombie(id) : nullptr;
}

const ZombieStatsRecord* ModRegistry::FindZombieById(std::string_view namespacedId) const
{
	int32_t id = ResolveZombieId(namespacedId);
	return id >= 0 ? FindZombie(id) : nullptr;
}

int32_t ModRegistry::ResolveZombieId(std::string_view nameOrId) const
{
	std::string key = ToLowerKey(nameOrId);
	if (auto it = mZombieByName.find(key); it != mZombieByName.end())
		return it->second;
	if (auto it = mZombieByName.find("vanilla:" + key); it != mZombieByName.end())
		return it->second;
	return -1;
}

std::vector<const ZombieStatsRecord*> ModRegistry::GetCustomZombies() const
{
	std::vector<const ZombieStatsRecord*> out;
	for (const auto& [id, rec] : mZombies)
	{
		if (rec.isCustom) out.push_back(&rec);
	}
	std::sort(out.begin(), out.end(), [](const auto* a, const auto* b) { return a->zombieType < b->zombieType; });
	return out;
}

void ModRegistry::SetVanillaProjectile(const ProjectileStatsRecord& rec)
{
	ProjectileStatsRecord copy = rec;
	copy.isCustom = false;
	std::string nsKey = ToLowerKey(copy.namespacedId);
	mProjectiles[copy.projectileType] = copy;
	if (!nsKey.empty())
	{
		mProjectileByName[nsKey] = copy.projectileType;
		auto colon = nsKey.find(':');
		if (colon != std::string::npos)
			mProjectileByName[nsKey.substr(colon + 1)] = copy.projectileType;
	}
}

int32_t ModRegistry::RegisterCustomProjectile(const std::string& ownerModId, ProjectileStatsRecord rec)
{
	std::string nsKey = MakeNamespacedId(ownerModId, rec.namespacedId);
	rec.namespacedId = nsKey;
	rec.ownerModId = ownerModId;
	rec.isCustom = true;

	if (auto it = mProjectileByName.find(nsKey); it != mProjectileByName.end())
	{
		rec.projectileType = it->second;
		mProjectiles[rec.projectileType] = std::move(rec);
		return it->second;
	}

	int32_t id = mNextCustomProjectileId++;
	rec.projectileType = id;
	mProjectiles[id] = std::move(rec);
	mProjectileByName[nsKey] = id;
	return id;
}

ProjectileStatsRecord* ModRegistry::FindProjectile(int32_t projectileType)
{
	auto it = mProjectiles.find(projectileType);
	return it != mProjectiles.end() ? &it->second : nullptr;
}

const ProjectileStatsRecord* ModRegistry::FindProjectile(int32_t projectileType) const
{
	auto it = mProjectiles.find(projectileType);
	return it != mProjectiles.end() ? &it->second : nullptr;
}

int32_t ModRegistry::ResolveProjectileId(std::string_view nameOrId) const
{
	std::string key = ToLowerKey(nameOrId);
	if (auto it = mProjectileByName.find(key); it != mProjectileByName.end())
		return it->second;
	if (auto it = mProjectileByName.find("vanilla:" + key); it != mProjectileByName.end())
		return it->second;
	return -1;
}

void ModRegistry::RegisterFusion(FusionRecipe recipe)
{
	// Replace existing recipe with same (baseSeed, catalystSeed) so higher-priority mod wins
	for (auto& existing : mFusions)
	{
		if (existing.baseSeed == recipe.baseSeed && existing.catalystSeed == recipe.catalystSeed)
		{
			existing = std::move(recipe);
			return;
		}
	}
	mFusions.push_back(std::move(recipe));
}

const FusionRecipe* ModRegistry::FindFusion(int32_t baseSeed, int32_t catalystSeed) const
{
	for (const auto& r : mFusions)
	{
		if (r.baseSeed == baseSeed && r.catalystSeed == catalystSeed)
			return &r;
	}
	return nullptr;
}

int32_t ModRegistry::RegisterCustomLevel(const std::string& ownerModId, CustomLevelDef def)
{
	def.namespacedId = MakeNamespacedId(ownerModId, def.namespacedId);
	def.ownerModId = ownerModId;
	for (auto& existing : mLevels)
	{
		if (existing.namespacedId == def.namespacedId)
		{
			def.levelId = existing.levelId;
			existing = std::move(def);
			return existing.levelId;
		}
	}
	def.levelId = mNextCustomLevelId++;
	mLevels.push_back(std::move(def));
	return mLevels.back().levelId;
}

const CustomLevelDef* ModRegistry::FindCustomLevel(int32_t levelId) const
{
	for (const auto& lvl : mLevels)
	{
		if (lvl.levelId == levelId) return &lvl;
	}
	return nullptr;
}

void ModRegistry::RegisterAudio(CustomAudioDef def)
{
	std::string key = MakeNamespacedId(def.ownerModId, def.namespacedId);
	def.namespacedId = key;
	mAudio[key] = std::move(def);
}

CustomAudioDef* ModRegistry::FindAudio(std::string_view namespacedId)
{
	auto it = mAudio.find(ToLowerKey(namespacedId));
	return it != mAudio.end() ? &it->second : nullptr;
}

void ModRegistry::RegisterStoreItem(CustomStoreItemDef item)
{
	item.namespacedId = MakeNamespacedId(item.ownerModId, item.namespacedId);
	mStoreItems.push_back(std::move(item));
}

std::unordered_map<std::string, int32_t> ModRegistry::ExportSeedIdMap() const
{
	std::unordered_map<std::string, int32_t> out;
	for (const auto& [id, rec] : mPlants)
	{
		if (rec.isCustom) out[rec.namespacedId] = id;
	}
	return out;
}

std::unordered_map<std::string, int32_t> ModRegistry::ExportZombieIdMap() const
{
	std::unordered_map<std::string, int32_t> out;
	for (const auto& [id, rec] : mZombies)
	{
		if (rec.isCustom) out[rec.namespacedId] = id;
	}
	return out;
}

} // namespace PvzMod
