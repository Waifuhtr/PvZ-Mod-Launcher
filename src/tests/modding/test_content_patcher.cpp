#include <gtest/gtest.h>
#include "Modding/ContentPatcher.h"
#include "Modding/ImagePatcher.h"
#include "Modding/LuaRuntime.h"
#include "Modding/ModRegistry.h"
#include "Modding/ModVfs.h"
#include "Modding/StatusEffectEngine.h"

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

TEST(ContentPatcherTest, BundledHybridPackLoadsAllEntitiesPngsAudioAndLua)
{
	// Locate android/app/src/main/assets/builtin_mods/builtin.pvz_hybrid_pack relative to source tree
	fs::path packDir = fs::path(__FILE__).parent_path().parent_path().parent_path().parent_path() /
		"android" / "app" / "src" / "main" / "assets" / "builtin_mods" / "builtin.pvz_hybrid_pack";
	ASSERT_TRUE(fs::is_directory(packDir)) << "Missing bundled hybrid pack at " << packDir;

	ModVfs::Instance().Clear();
	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	ContentPatcher::Instance().Clear();

	std::string manifestErr;
	auto manifest = ModManifest::LoadFromFile((packDir / "manifest.json").string(), manifestErr);
	ASSERT_TRUE(manifest.has_value()) << manifestErr;

	ModEntry mod;
	mod.manifest = *manifest;
	mod.rootPath = packDir.string();
	ASSERT_TRUE(ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath));

	ContentPatcher::Instance().SetStringSetter(nullptr);
	ContentPatcher::Instance().ApplyI18nForMod(mod, "tr");
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().at("HYBRID_LASER_PEA_NAME"), "Lazer Bezelye");

	nlohmann::json defaultCfg = {{"enableCustomZombies", true}, {"bonusDamagePercent", 0}, {"welcomeBanner", true}};
	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, defaultCfg));

	PatchContext ctx;
	ctx.language = "tr";
	ctx.loadedModIds[NormalizeModId(mod.manifest.uniqueId)] = true;
	ContentPatcher::Instance().EvaluateAll(ctx);

	auto customPlants = ModRegistry::Instance().GetCustomPlants();
	auto customZombies = ModRegistry::Instance().GetCustomZombies();
	ASSERT_EQ(customPlants.size(), 4u);
	ASSERT_EQ(customZombies.size(), 2u);

	for (const auto* p : customPlants)
	{
		ASSERT_NE(p, nullptr);
		EXPECT_GE(p->seedType, kCustomSeedBase);
		ASSERT_TRUE(p->spriteSheet.Valid()) << p->namespacedId;
		auto bytes = ModVfs::Instance().OpenBytes(p->spriteSheet.imagePath);
		ASSERT_NE(bytes, nullptr) << "Missing VFS PNG: " << p->spriteSheet.imagePath;
		RgbaImage decoded;
		ASSERT_TRUE(ImagePatcher::DecodePng(bytes->data(), bytes->size(), decoded));
		EXPECT_GE(decoded.width, p->spriteSheet.frameWidth);
		EXPECT_GE(decoded.height, p->spriteSheet.frameHeight);
	}

	for (const auto* z : customZombies)
	{
		ASSERT_NE(z, nullptr);
		EXPECT_GE(z->zombieType, kCustomZombieBase);
		ASSERT_TRUE(z->spriteSheet.Valid()) << z->namespacedId;
		auto bytes = ModVfs::Instance().OpenBytes(z->spriteSheet.imagePath);
		ASSERT_NE(bytes, nullptr) << "Missing VFS PNG: " << z->spriteSheet.imagePath;
		RgbaImage decoded;
		ASSERT_TRUE(ImagePatcher::DecodePng(bytes->data(), bytes->size(), decoded));
		EXPECT_GE(decoded.width, z->spriteSheet.frameWidth);
		EXPECT_GE(decoded.height, z->spriteSheet.frameHeight);
	}

	// Verify all 3 custom projectiles decode cleanly
	for (const char* pid : {"builtin.pvz_hybrid_pack:laser_beam", "builtin.pvz_hybrid_pack:venom_orb", "builtin.pvz_hybrid_pack:frost_nova"})
	{
		int32_t id = ModRegistry::Instance().ResolveProjectileId(pid);
		ASSERT_GE(id, kCustomProjectileBase) << pid;
		const auto* pr = ModRegistry::Instance().FindProjectile(id);
		ASSERT_NE(pr, nullptr);
		auto bytes = ModVfs::Instance().OpenBytes(pr->imagePath);
		ASSERT_NE(bytes, nullptr) << "Missing projectile PNG: " << pr->imagePath;
		RgbaImage decoded;
		ASSERT_TRUE(ImagePatcher::DecodePng(bytes->data(), bytes->size(), decoded));
		EXPECT_GT(decoded.width, 0);
	}

	// Verify all 4 WAV sounds exist in VFS with valid RIFF header
	for (const char* aid : {"builtin.pvz_hybrid_pack:laser_zap", "builtin.pvz_hybrid_pack:acid_spit", "builtin.pvz_hybrid_pack:frost_shot", "builtin.pvz_hybrid_pack:knight_fall"})
	{
		const auto* au = ModRegistry::Instance().FindAudio(aid);
		ASSERT_NE(au, nullptr) << aid;
		auto bytes = ModVfs::Instance().OpenBytes(au->virtualPath);
		ASSERT_NE(bytes, nullptr) << "Missing WAV: " << au->virtualPath;
		ASSERT_GE(bytes->size(), 44u);
		EXPECT_EQ((*bytes)[0], 'R');
		EXPECT_EQ((*bytes)[1], 'I');
		EXPECT_EQ((*bytes)[2], 'F');
		EXPECT_EQ((*bytes)[3], 'F');
	}

	// Verify Lua script loads cleanly in sandbox without errors
	LuaRuntime::Instance().Initialize();
	EXPECT_TRUE(LuaRuntime::Instance().LoadModScript(mod, defaultCfg, "tr"));
	LuaRuntime::Instance().Shutdown();

	ContentPatcher::Instance().Clear();
	ModVfs::Instance().Clear();
}

TEST(ContentPatcherTest, BundledTurkishPackTranslatesAllSectionsAndRespectsConfig)
{
	fs::path packDir = fs::path(__FILE__).parent_path().parent_path().parent_path().parent_path() /
		"android" / "app" / "src" / "main" / "assets" / "builtin_mods" / "builtin.turkish_pack";
	ASSERT_TRUE(fs::is_directory(packDir)) << "Missing bundled Turkish pack at " << packDir;

	ModVfs::Instance().Clear();
	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	ContentPatcher::Instance().Clear();

	std::string manifestErr;
	auto manifest = ModManifest::LoadFromFile((packDir / "manifest.json").string(), manifestErr);
	ASSERT_TRUE(manifest.has_value()) << manifestErr;

	ModEntry mod;
	mod.manifest = *manifest;
	mod.rootPath = packDir.string();
	ASSERT_TRUE(ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath));

	// 1. All 4 translation sections enabled
	nlohmann::json allOn = {
		{"translateMenusAndTips", true},
		{"translateAlmanac", true},
		{"translateStoreAndZen", true},
		{"drawGravestoneTextOverlay", true}
	};
	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, allOn));
	PatchContext ctx;
	ctx.language = "tr";
	ContentPatcher::Instance().EvaluateAll(ctx);

	const auto& tr = ContentPatcher::Instance().AppliedStrings();
	EXPECT_GE(tr.size(), 750u);
	EXPECT_EQ(tr.at("CLICK_TO_START"), "BAŞLAMAK İÇİN DOKUN!");
	EXPECT_EQ(tr.at("SELECTOR_ADVENTURE"), "MACERA");
	EXPECT_EQ(tr.at("SELECTOR_MINIGAMES"), "MİNİ OYUNLAR");
	EXPECT_EQ(tr.at("BANNER_FINAL_WAVE"), "SON DALGA!");
	EXPECT_EQ(tr.at("OPTIONS_MUSIC_LABEL"), "Müzik");
	EXPECT_EQ(tr.at("Home Lawn Security"), "Bahçe Güvenliği");
	EXPECT_EQ(tr.at("CRAZY_DAVE_2000"), "Makineli Bezelye tek seferde 4 bezelye ateşler! Çift Atar'ın üstüne dik!");
	EXPECT_EQ(tr.at("PEASHOOTER"), "Bezelye Atar");
	EXPECT_NE(tr.at("PEASHOOTER_DESCRIPTION").find("{KEYWORD}"), std::string::npos);
	EXPECT_EQ(tr.at("GARGANTUAR"), "Dev Zombi (Gargantuar)");
	EXPECT_EQ(tr.at("STORE"), "ÇILGIN DAVE'İN DÜKKANI");

	// 2. Almanac & gravestone text overlay disabled: menus still apply, almanac & gravestone plaques skipped
	ContentPatcher::Instance().Clear();
	nlohmann::json noAlmanac = {
		{"translateMenusAndTips", true},
		{"translateAlmanac", false},
		{"translateStoreAndZen", false},
		{"drawGravestoneTextOverlay", false}
	};
	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, noAlmanac));
	ContentPatcher::Instance().EvaluateAll(ctx);
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().count("CLICK_TO_START"), 1u);
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().count("SELECTOR_ADVENTURE"), 0u);
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().count("BANNER_FINAL_WAVE"), 0u);
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().count("PEASHOOTER_DESCRIPTION"), 0u);
	EXPECT_EQ(ContentPatcher::Instance().AppliedStrings().count("STORE"), 0u);

	// 3. Lua script loads cleanly in sandbox
	LuaRuntime::Instance().Initialize();
	EXPECT_TRUE(LuaRuntime::Instance().LoadModScript(mod, allOn, "tr"));
	LuaRuntime::Instance().Shutdown();

	ContentPatcher::Instance().Clear();
	ModVfs::Instance().Clear();
}

TEST(ContentPatcherTest, SpriteSheetDrawWidthHeightSupportsHdAiSprites)
{
	ModVfs::Instance().Clear();
	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	ContentPatcher::Instance().Clear();

	fs::path tmp = fs::temp_directory_path() / "pvz_test_hd_sprite";
	fs::remove_all(tmp);
	fs::create_directories(tmp);
	{
		std::ofstream f(tmp / "content.json");
		f << R"({
			"Format": "1.0",
			"Changes": [{
				"Action": "EditData",
				"Target": "Data/Plants",
				"Entries": {
					"peashooter": {
						"spriteSheet": {
							"image": "images/hd_pea.png",
							"frameWidth": 256,
							"frameHeight": 256,
							"drawWidth": 80,
							"drawHeight": 80,
							"animations": {
								"idle": { "frames": [0, 1, 2, 3], "fps": 8.0, "loop": true }
							}
						}
					}
				}
			}]
		})";
	}

	ModEntry mod;
	mod.manifest.uniqueId = "test.hd_sprite";
	mod.manifest.version = SemVer{1, 0, 0};
	mod.rootPath = tmp.string();
	ASSERT_TRUE(ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath));
	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, nlohmann::json::object()));

	PatchContext ctx;
	ContentPatcher::Instance().EvaluateAll(ctx);

	const auto* pea = ModRegistry::Instance().FindPlant(0);
	ASSERT_NE(pea, nullptr);
	EXPECT_TRUE(pea->spriteSheet.Valid());
	EXPECT_EQ(pea->spriteSheet.frameWidth, 256);
	EXPECT_EQ(pea->spriteSheet.frameHeight, 256);
	EXPECT_EQ(pea->spriteSheet.drawWidth, 80);
	EXPECT_EQ(pea->spriteSheet.drawHeight, 80);

	ContentPatcher::Instance().Clear();
	ModVfs::Instance().Clear();
	fs::remove_all(tmp);
}

TEST(ContentPatcherTest, ReanimPartsAmbientDripSplatAndStatusTintParseCorrectly)
{
	ModVfs::Instance().Clear();
	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	StatusEffectEngine::Instance().Reset();
	ContentPatcher::Instance().Clear();

	fs::path tmp = fs::temp_directory_path() / "pvz_test_reanim_parts";
	fs::remove_all(tmp);
	fs::create_directories(tmp);
	{
		std::ofstream f(tmp / "content.json");
		f << R"({
			"Format": "1.0",
			"Changes": [
				{
					"Action": "EditData",
					"Target": "Data/StatusEffects",
					"Entries": {
						"acid_melt": {
							"maxStacks": 6,
							"tickInterval": 35,
							"damagePerTick": 8,
							"speedMultiplier": 0.85,
							"damageTakenMultiplier": 1.2,
							"tint": "#7BF522"
						}
					}
				},
				{
					"Action": "EditData",
					"Target": "Data/Projectiles",
					"Entries": {
						"acid_glob": {
							"damage": 18,
							"speed": 3.4,
							"statusEffect": "acid_melt",
							"statusDuration": 360,
							"splatColor": "#94F51E",
							"image": "assets/proj_acid.png"
						}
					}
				},
				{
					"Action": "EditData",
					"Target": "Data/Plants",
					"Entries": {
						"acid_peashooter": {
							"name": "Asit Bezelyesi",
							"cost": 175,
							"subClass": 1,
							"projectile": "acid_glob",
							"reanimBase": "peashooter",
							"ambientDripColor": "#9CF51D",
							"muzzleSplashColor": "#6EFF14",
							"shootShake": 1.4,
							"reanimParts": {
								"PeaShooter_Head": "assets/parts/acid_head.png",
								"PeaShooter_mouth": "assets/parts/acid_mouth.png",
								"PeaShooter_headleaf_tip_top": "hidden"
							},
							"reanimShootParts": {
								"PeaShooter_mouth": "assets/parts/acid_mouth_roar.png"
							}
						}
					}
				}
			]
		})";
	}

	ModEntry mod;
	mod.manifest.uniqueId = "test.acid_reanim";
	mod.manifest.version = SemVer{2, 0, 0};
	mod.rootPath = tmp.string();
	ASSERT_TRUE(ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath));
	ASSERT_TRUE(ContentPatcher::Instance().LoadPackForMod(mod, nlohmann::json::object()));

	PatchContext ctx;
	ContentPatcher::Instance().EvaluateAll(ctx);

	const auto* effect = StatusEffectEngine::Instance().FindDef("acid_melt");
	ASSERT_NE(effect, nullptr);
	EXPECT_EQ(effect->tintRgba, 0xFF7BF522u);

	StatusEffectEngine::Instance().Apply({EntityKind::Zombie, 42u}, "acid_melt", 300, 1, "test.acid_reanim");
	auto mods = StatusEffectEngine::Instance().ComputeModifiers({EntityKind::Zombie, 42u});
	EXPECT_TRUE(mods.hasTint);
	EXPECT_EQ(mods.tintRgba, 0xFF7BF522u);

	int32_t projId = ModRegistry::Instance().ResolveProjectileId("test.acid_reanim:acid_glob");
	const auto* proj = ModRegistry::Instance().FindProjectile(projId);
	ASSERT_NE(proj, nullptr);
	EXPECT_EQ(proj->splatColor, 0xFF94F51Eu);

	const auto* plant = ModRegistry::Instance().FindPlantById("test.acid_reanim:acid_peashooter");
	ASSERT_NE(plant, nullptr);
	EXPECT_TRUE(plant->UsesModReanim());
	EXPECT_EQ(plant->reanimBase, "peashooter");
	EXPECT_EQ(plant->reanimBaseSeed, 0);
	EXPECT_EQ(plant->ambientDripColor, 0xFF9CF51Du);
	EXPECT_EQ(plant->muzzleSplashColor, 0xFF6EFF14u);
	EXPECT_FLOAT_EQ(plant->shootShake, 1.4f);
	EXPECT_EQ(plant->reanimParts.size(), 3u);
	EXPECT_EQ(plant->reanimShootParts.size(), 1u);
	EXPECT_EQ(plant->reanimShootParts.at("PeaShooter_mouth"), "assets/parts/acid_mouth_roar.png");
	EXPECT_EQ(plant->reanimParts.at("PeaShooter_Head"), "assets/parts/acid_head.png");
	EXPECT_EQ(plant->reanimParts.at("PeaShooter_headleaf_tip_top"), "hidden");

	ContentPatcher::Instance().Clear();
	StatusEffectEngine::Instance().Reset();
	ModVfs::Instance().Clear();
	fs::remove_all(tmp);
}
