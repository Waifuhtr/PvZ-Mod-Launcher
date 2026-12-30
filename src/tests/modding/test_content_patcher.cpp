#include <gtest/gtest.h>
#include "Modding/ContentPatcher.h"
#include "Modding/ModRegistry.h"
#include "Modding/ModVfs.h"

#include <filesystem>
#include <fstream>

using namespace PvzMod;
namespace fs = std::filesystem;

TEST(ContentPatcherTest, ConditionalStagePatchAndI18nWork)
{
	fs::path tmp = fs::temp_directory_path() / "pvz_cp_test";
	fs::remove_all(tmp);
	fs::create_directories(tmp / "pack" / "i18n");

	std::ofstream(tmp / "pack" / "i18n" / "en.json") << R"({"PEASHOOTER": "Peashooter EN"})";
	std::ofstream(tmp / "pack" / "i18n" / "tr.json") << R"({"PEASHOOTER": "Bezelye Atar"})";
	std::ofstream(tmp / "pack" / "content.json") << R"({
		"Format": "1.0",
		"Changes": [
			{
				"Action": "EditData",
				"Target": "Data/Audio",
				"Entries": {
					"laser_zap": { "file": "sounds/laser.wav" }
				}
			},
			{
				"Action": "EditData",
				"Target": "Data/Projectiles",
				"Entries": {
					"laser_beam": {
						"damage": 35,
						"speed": 9.5,
						"pierceCount": 3,
						"splashRadius": 0,
						"statusEffect": "armor_break",
						"statusDuration": 180,
						"hitSound": "author.cp:laser_zap",
						"image": "images/laser_beam.png"
					}
				}
			},
			{
				"Action": "EditData",
				"Target": "Data/Plants",
				"When": { "Stage": "Night", "Config.hardMode": true },
				"Entries": {
					"peashooter": { "cost": 150 },
					"shadow_pea": {
						"name": "Shadow Pea",
						"cost": 175,
						"health": 400,
						"burstCount": 2,
						"thornsDamage": 15,
						"projectile": "author.cp:laser_beam",
						"fireSound": "author.cp:laser_zap"
					}
				}
			},
			{
				"Action": "EditData",
				"Target": "Data/Fusions",
				"Entries": {
					"pea_torch": { "base": "peashooter", "catalyst": "torchwood", "result": "author.cp:shadow_pea" }
				}
			}
		]
	})";

	ModVfs::Instance().Clear();
	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	ContentPatcher::Instance().Clear();

	ModEntry mod;
	mod.manifest.uniqueId = "author.cp";
	mod.manifest.name = "CP Test";
	mod.manifest.version = {1, 0, 0, ""};
	mod.rootPath = (tmp / "pack").string();
	ASSERT_TRUE(ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath));

	std::unordered_map<std::string, std::string> strings;
	ContentPatcher::Instance().SetStringSetter([&](const std::string& k, const std::string& v) {
		strings[k] = v;
	});
	ContentPatcher::Instance().ApplyI18nForMod(mod, "tr");
	EXPECT_EQ(strings["PEASHOOTER"], "Bezelye Atar");

	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, nlohmann::json{{"hardMode", true}}));

	// Day stage: conditional night patch must NOT trigger
	PatchContext dayCtx;
	dayCtx.stage = "Day";
	ContentPatcher::Instance().EvaluateAll(dayCtx);
	EXPECT_EQ(ModRegistry::Instance().FindPlantById("shadow_pea"), nullptr);

	// Night stage: patch MUST apply
	PatchContext nightCtx;
	nightCtx.stage = "Night";
	ContentPatcher::Instance().EvaluateAll(nightCtx);
	EXPECT_EQ(ModRegistry::Instance().FindPlant(0)->cost, 150);
	int32_t shadowId = ModRegistry::Instance().ResolveSeedId("author.cp:shadow_pea");
	EXPECT_GE(shadowId, kCustomSeedBase);
	const auto* shadowRec = ModRegistry::Instance().FindPlant(shadowId);
	ASSERT_NE(shadowRec, nullptr);
	EXPECT_EQ(shadowRec->burstCount, 2);
	EXPECT_EQ(shadowRec->thornsDamage, 15);
	EXPECT_GE(shadowRec->projectileType, kCustomProjectileBase);
	const auto* beamRec = ModRegistry::Instance().FindProjectile(shadowRec->projectileType);
	ASSERT_NE(beamRec, nullptr);
	EXPECT_EQ(beamRec->pierceCount, 3);
	EXPECT_FLOAT_EQ(beamRec->speed, 9.5f);
	ASSERT_NE(ModRegistry::Instance().FindAudio("author.cp:laser_zap"), nullptr);
	ASSERT_NE(ModRegistry::Instance().FindFusion(0, 22), nullptr);
	EXPECT_EQ(ModRegistry::Instance().FindFusion(0, 22)->resultSeed, shadowId);

	ContentPatcher::Instance().Clear();
	ModVfs::Instance().Clear();
	fs::remove_all(tmp);
}
