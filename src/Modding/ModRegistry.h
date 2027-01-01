/*
 * PvZ-SMAPI (LawnLoader) — Dynamic Registries (Plants, Zombies, Projectiles, Fusions, Levels, Audio)
 * Supports mutating vanilla definitions AND registering unlimited custom 1000+ IDs.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODREGISTRY_H
#define PVZP_MODDING_MODREGISTRY_H

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace PvzMod
{

inline constexpr int32_t kCustomSeedBase = 1000;
inline constexpr int32_t kCustomZombieBase = 1000;
inline constexpr int32_t kCustomProjectileBase = 1000;
inline constexpr int32_t kCustomLevelBase = 1000;

struct SpriteAnimClip
{
	std::vector<int> frames;
	float fps = 10.0f;
	bool loop = true;
};

struct SpriteSheetSpec
{
	std::string imagePath;
	int frameWidth = 80;
	int frameHeight = 80;
	int drawWidth = 0;  // 0 = use frameWidth; set e.g. 80 to cleanly scale HD (256x256/512x512) AI spritesheets
	int drawHeight = 0; // 0 = use frameHeight
	int offsetX = 0;
	int offsetY = 0;
	std::unordered_map<std::string, SpriteAnimClip> clips;

	bool Valid() const noexcept { return !imagePath.empty() && frameWidth > 0 && frameHeight > 0; }
};

struct PlantStatsRecord
{
	int32_t seedType = -1;
	std::string namespacedId; // e.g. "vanilla:peashooter" or "author.mod:laser_pea"
	std::string displayName;
	std::string description;
	std::string flavorText;
	int32_t cost = 100;
	int32_t refreshTime = 750;
	int32_t maxHealth = 0; // 0 = preserve vanilla per-plant health (300/4000/8000 etc.)
	int32_t launchRate = 150;
	int32_t subClass = 0; // 0 = normal, 1 = shooter
	int32_t reanimationType = -1;
	int32_t packetIndex = 0;
	int32_t projectileType = 0;
	int32_t burstCount = 1;
	int32_t producesSunAmount = 0;
	int32_t thornsDamage = 0;
	std::string contactStatusEffect;
	int32_t contactStatusDuration = 0;
	std::string fireSoundId;
	bool isNocturnal = false;
	bool isAquatic = false;
	bool isFungus = false;
	bool isFlying = false;
	bool isUpgrade = false;
	int32_t upgradeFromSeed = -1;
	bool isCustom = false;
	std::string ownerModId;
	std::string packetIconPath;
	SpriteSheetSpec spriteSheet;
	std::string reanimBase;                                      // Vanilla plant key for skeletal .reanim rig (e.g. "peashooter", "sunflower")
	int32_t reanimBaseSeed = -1;                                 // Resolved vanilla SeedType matching reanimBase
	std::unordered_map<std::string, std::string> reanimParts;    // Original part/track name -> VFS PNG path (or "" / "hidden" to hide)
	std::unordered_map<std::string, std::string> reanimShootParts; // Optional part overrides active while firing (e.g. roaring open monster jaw)
	uint32_t ambientDripColor = 0u;                              // 0 = disabled; ARGB hex (0xAARRGGBB) for live melting/dripping FX
	uint32_t muzzleSplashColor = 0u;                             // 0 = disabled; ARGB hex for colored acid/energy burst at mouth on fire
	float shootShake = 0.0f;                                     // Optional recoil/roar shake amplitude (px) while firing

	bool UsesModReanim() const noexcept { return !reanimBase.empty() || !reanimParts.empty() || !reanimShootParts.empty(); }
};

struct ZombieStatsRecord
{
	int32_t zombieType = -1;
	std::string namespacedId;
	std::string displayName;
	std::string description;
	int32_t bodyHealth = 0; // 0 = preserve vanilla per-zombie health
	int32_t helmHealth = 0;
	int32_t shieldHealth = 0;
	float speedMultiplier = 1.0f;
	int32_t zombieValue = 1;
	int32_t startingLevel = 1;
	int32_t firstAllowedWave = 1;
	int32_t pickWeight = 1000;
	int32_t reanimationType = -1;
	bool canGoInPool = false;
	bool canGoOnHighGround = true;
	uint32_t tintRgba = 0xFFFFFFFFu;
	float scale = 1.0f;
	std::string deathSoundId;
	bool isCustom = false;
	std::string ownerModId;
	SpriteSheetSpec spriteSheet;
};

struct ProjectileStatsRecord
{
	int32_t projectileType = -1;
	std::string namespacedId;
	int32_t damage = 20;
	float speed = 3.33f;
	int32_t motionType = 0;
	int32_t pierceCount = 0;
	int32_t splashRadius = 0;
	int32_t splashDamage = 0;
	std::string statusEffectId;
	int32_t statusDurationTicks = 0;
	uint32_t tintRgba = 0xFFFFFFFFu;
	uint32_t splatColor = 0u; // 0 = default/none; RGBA hex (0xRRGGBBAA) for colored impact splat particles
	float rotationSpeed = 0.0f;
	float scale = 1.0f;
	bool isLobbed = false;
	std::string hitSoundId;
	std::string imagePath;
	bool isCustom = false;
	std::string ownerModId;
};

struct FusionRecipe
{
	std::string id;
	std::string ownerModId;
	int32_t baseSeed = -1;
	int32_t catalystSeed = -1;
	int32_t resultSeed = -1;
	int32_t extraSunCost = 0;
	int32_t particleEffect = -1;
	std::string soundId;
};

struct CustomWaveEntry
{
	std::vector<int32_t> zombies;
	bool isFlagWave = false;
};

struct CustomLevelDef
{
	int32_t levelId = -1;
	std::string namespacedId;
	std::string ownerModId;
	std::string name;
	std::string description;
	int32_t backgroundType = 0; // BackgroundType
	int32_t startingSun = 50;
	bool allowSeedChooser = true;
	bool hasConveyorBelt = false;
	std::vector<int32_t> conveyorSeeds;
	std::vector<int32_t> rowTypes; // up to 6 entries
	std::vector<CustomWaveEntry> waves;
};

struct CustomAudioDef
{
	std::string namespacedId;
	std::string ownerModId;
	std::string virtualPath;
	bool isMusic = false;
	float defaultVolume = 1.0f;
	intptr_t nativeSoundId = -1;
};

struct CustomStoreItemDef
{
	std::string namespacedId;
	std::string ownerModId;
	std::string name;
	std::string description;
	int32_t priceCoins = 1000;
	int32_t unlocksSeedType = -1;
	std::string iconPath;
};

class ModRegistry
{
public:
	static ModRegistry& Instance();

	void Reset();
	void SeedVanillaDefaults();

	// Plants
	void SetVanillaPlant(const PlantStatsRecord& rec);
	int32_t RegisterCustomPlant(const std::string& ownerModId, PlantStatsRecord rec);
	PlantStatsRecord* FindPlant(int32_t seedType);
	const PlantStatsRecord* FindPlant(int32_t seedType) const;
	PlantStatsRecord* FindPlantById(std::string_view namespacedId);
	const PlantStatsRecord* FindPlantById(std::string_view namespacedId) const;
	int32_t ResolveSeedId(std::string_view nameOrId) const;
	std::vector<const PlantStatsRecord*> GetCustomPlants() const;

	// Zombies
	void SetVanillaZombie(const ZombieStatsRecord& rec);
	int32_t RegisterCustomZombie(const std::string& ownerModId, ZombieStatsRecord rec);
	ZombieStatsRecord* FindZombie(int32_t zombieType);
	const ZombieStatsRecord* FindZombie(int32_t zombieType) const;
	ZombieStatsRecord* FindZombieById(std::string_view namespacedId);
	const ZombieStatsRecord* FindZombieById(std::string_view namespacedId) const;
	int32_t ResolveZombieId(std::string_view nameOrId) const;
	std::vector<const ZombieStatsRecord*> GetCustomZombies() const;

	// Projectiles
	void SetVanillaProjectile(const ProjectileStatsRecord& rec);
	int32_t RegisterCustomProjectile(const std::string& ownerModId, ProjectileStatsRecord rec);
	ProjectileStatsRecord* FindProjectile(int32_t projectileType);
	const ProjectileStatsRecord* FindProjectile(int32_t projectileType) const;
	int32_t ResolveProjectileId(std::string_view nameOrId) const;

	// Fusions
	void RegisterFusion(FusionRecipe recipe);
	const FusionRecipe* FindFusion(int32_t baseSeed, int32_t catalystSeed) const;
	const std::vector<FusionRecipe>& GetFusions() const noexcept { return mFusions; }

	// Levels
	int32_t RegisterCustomLevel(const std::string& ownerModId, CustomLevelDef def);
	const CustomLevelDef* FindCustomLevel(int32_t levelId) const;
	const std::vector<CustomLevelDef>& GetCustomLevels() const noexcept { return mLevels; }

	// Audio & Store
	void RegisterAudio(CustomAudioDef def);
	CustomAudioDef* FindAudio(std::string_view namespacedId);
	void RegisterStoreItem(CustomStoreItemDef item);
	const std::vector<CustomStoreItemDef>& GetCustomStoreItems() const noexcept { return mStoreItems; }

	// Deterministic ID remapping helper for v4 saves
	std::unordered_map<std::string, int32_t> ExportSeedIdMap() const;
	std::unordered_map<std::string, int32_t> ExportZombieIdMap() const;

	static std::string MakeNamespacedId(std::string_view modId, std::string_view localId);

private:
	ModRegistry() = default;

	std::unordered_map<int32_t, PlantStatsRecord> mPlants;
	std::unordered_map<std::string, int32_t> mPlantByName;
	int32_t mNextCustomSeedId = kCustomSeedBase;

	std::unordered_map<int32_t, ZombieStatsRecord> mZombies;
	std::unordered_map<std::string, int32_t> mZombieByName;
	int32_t mNextCustomZombieId = kCustomZombieBase;

	std::unordered_map<int32_t, ProjectileStatsRecord> mProjectiles;
	std::unordered_map<std::string, int32_t> mProjectileByName;
	int32_t mNextCustomProjectileId = kCustomProjectileBase;

	std::vector<FusionRecipe> mFusions;
	std::vector<CustomLevelDef> mLevels;
	int32_t mNextCustomLevelId = kCustomLevelBase;

	std::unordered_map<std::string, CustomAudioDef> mAudio;
	std::vector<CustomStoreItemDef> mStoreItems;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODREGISTRY_H
