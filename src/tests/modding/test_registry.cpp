#include <gtest/gtest.h>
#include "Modding/ModRegistry.h"
#include "Modding/StatusEffectEngine.h"

using namespace PvzMod;

TEST(ModRegistryTest, VanillaStatsCanBeOverriddenAndCustomIdsStartAt1000)
{
	auto& reg = ModRegistry::Instance();
	reg.Reset();
	reg.SeedVanillaDefaults();

	auto* pea = reg.FindPlantById("peashooter");
	ASSERT_NE(pea, nullptr);
	pea->cost = 75;
	EXPECT_EQ(reg.FindPlant(0)->cost, 75);

	PlantStatsRecord custom;
	custom.namespacedId = "laser_pea";
	custom.displayName = "Laser Peashooter";
	custom.cost = 225;
	int32_t id = reg.RegisterCustomPlant("author.laser", custom);
	EXPECT_GE(id, kCustomSeedBase);
	EXPECT_EQ(reg.ResolveSeedId("author.laser:laser_pea"), id);
	EXPECT_EQ(reg.FindPlant(id)->cost, 225);

	// Re-registering same namespaced ID updates in place without leaking new IDs
	custom.cost = 250;
	int32_t id2 = reg.RegisterCustomPlant("author.laser", custom);
	EXPECT_EQ(id2, id);
	EXPECT_EQ(reg.FindPlant(id)->cost, 250);
}

TEST(ModRegistryTest, FusionRecipeAndStatusEffectStackingWork)
{
	auto& reg = ModRegistry::Instance();
	reg.Reset();
	reg.SeedVanillaDefaults();

	PlantStatsRecord flame;
	flame.namespacedId = "flame_pea";
	int32_t flameId = reg.RegisterCustomPlant("builtin.fusion", flame);

	FusionRecipe recipe;
	recipe.id = "builtin.fusion:pea_torch";
	recipe.ownerModId = "builtin.fusion";
	recipe.baseSeed = reg.ResolveSeedId("peashooter");
	recipe.catalystSeed = reg.ResolveSeedId("torchwood");
	recipe.resultSeed = flameId;
	reg.RegisterFusion(recipe);

	const auto* found = reg.FindFusion(0, 22);
	ASSERT_NE(found, nullptr);
	EXPECT_EQ(found->resultSeed, flameId);

	auto& status = StatusEffectEngine::Instance();
	status.Reset();
	EntityKey zKey{EntityKind::Zombie, 42};
	ASSERT_TRUE(status.Apply(zKey, "poison", 120, 2, "test.mod"));
	ASSERT_TRUE(status.Apply(zKey, "poison", 120, 2, "test.mod"));
	EXPECT_TRUE(status.HasEffect(zKey, "poison"));
	EXPECT_EQ(status.GetEffects(zKey)[0].stacks, 4);

	int totalDmg = 0;
	for (int t = 0; t < 120; ++t)
	{
		status.TickAll([&](EntityKey, int32_t dmg, const std::string&) {
			totalDmg += dmg;
		});
	}
	// Poison deals 8 * 4 stacks = 32 per 50 ticks -> twice in 120 ticks = 64
	EXPECT_EQ(totalDmg, 64);
	EXPECT_FALSE(status.HasEffect(zKey, "poison"));
}

TEST(EntityModDataTest, RoundTripsJsonSerialization)
{
	auto& store = EntityModDataStore::Instance();
	store.ClearAll();
	EntityKey pKey{EntityKind::Plant, 7};
	store.Set(pKey, "charge", 3);
	store.Set(pKey, "mode", "overdrive");

	auto serialized = store.SerializeAll();
	store.ClearAll();
	EXPECT_FALSE(store.Has(pKey, "charge"));

	store.DeserializeAll(serialized);
	EXPECT_EQ(store.Get(pKey, "charge"), 3);
	EXPECT_EQ(store.Get(pKey, "mode"), "overdrive");
}
