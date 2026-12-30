#include <gtest/gtest.h>
#include "Modding/ModRegistry.h"
#include "Modding/ModSaveSerializer.h"
#include "Modding/StatusEffectEngine.h"

using namespace PvzMod;

TEST(ModSaveSerializerTest, RoundTripAndRemapsCustomIdsAcrossLoadOrderChanges)
{
	auto& reg = ModRegistry::Instance();
	reg.Reset();
	reg.SeedVanillaDefaults();

	PlantStatsRecord a; a.namespacedId = "alpha";
	PlantStatsRecord b; b.namespacedId = "beta";
	int32_t idA1 = reg.RegisterCustomPlant("mod.one", a); // 1000
	int32_t idB1 = reg.RegisterCustomPlant("mod.two", b); // 1001

	StatusEffectEngine::Instance().Reset();
	StatusEffectEngine::Instance().Apply({EntityKind::Zombie, 5}, "burn", 80, 2, "mod.one");
	EntityModDataStore::Instance().ClearAll();
	EntityModDataStore::Instance().Set({EntityKind::Plant, 9}, "xp", 120);

	auto metaBytes = ModSaveSerializer::BuildMetadataChunk();
	auto dataBytes = ModSaveSerializer::BuildModDataChunk();

	// Simulate reload with REVERSED load order (mod.two first, mod.one removed)
	reg.Reset();
	reg.SeedVanillaDefaults();
	int32_t idB2 = reg.RegisterCustomPlant("mod.two", b); // now gets 1000!
	StatusEffectEngine::Instance().Reset();
	EntityModDataStore::Instance().ClearAll();

	SaveIdRemapTable remap;
	ASSERT_TRUE(ModSaveSerializer::ParseMetadataChunk(metaBytes.data(), metaBytes.size(), remap));
	EXPECT_EQ(remap.seedRemap[idA1], -1);   // mod.one removed -> safely -1
	EXPECT_EQ(remap.seedRemap[idB1], idB2); // mod.two remapped 1001 -> 1000!

	ASSERT_TRUE(ModSaveSerializer::ParseModDataChunk(dataBytes.data(), dataBytes.size()));
	EXPECT_TRUE(StatusEffectEngine::Instance().HasEffect({EntityKind::Zombie, 5}, "burn"));
	EXPECT_EQ(EntityModDataStore::Instance().Get({EntityKind::Plant, 9}, "xp"), 120);
}
