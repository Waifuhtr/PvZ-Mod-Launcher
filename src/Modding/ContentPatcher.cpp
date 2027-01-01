/*
 * PvZ-SMAPI (LawnLoader) — Declarative Content Patcher Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ContentPatcher.h"
#include "ImagePatcher.h"
#include "ModLogger.h"
#include "ModRegistry.h"
#include "ModVfs.h"
#include "StatusEffectEngine.h"

#include <algorithm>
#include <cctype>

namespace PvzMod
{

static std::string ToLowerStr(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
		out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	return out;
}

static std::string ToUpperStr(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
		out.push_back(static_cast<char>(std::toupper(static_cast<unsigned char>(c))));
	return out;
}

ContentPatcher& ContentPatcher::Instance()
{
	static ContentPatcher sInstance;
	return sInstance;
}

void ContentPatcher::Clear()
{
	mPatches.clear();
	mAppliedStrings.clear();
}

bool ContentPatcher::LoadPackForMod(const ModEntry& mod, const nlohmann::json& modConfig)
{
	std::string contentFile = mod.manifest.contentFile.empty() ? "content.json" : mod.manifest.contentFile;
	std::vector<uint8_t> bytes;
	if (!ModVfs::Instance().ReadModLocalFile(mod.manifest.uniqueId, contentFile, bytes))
	{
		if (mod.manifest.contentFile.empty())
			return true; // Pure Lua / asset mod with no content.json
		ModLogger::Instance().Error(mod.manifest.uniqueId, "ContentFile not found: " + contentFile);
		return false;
	}

	try
	{
		auto doc = nlohmann::json::parse(bytes.begin(), bytes.end());
		if (!doc.is_object() || !doc.contains("Changes") || !doc["Changes"].is_array())
		{
			ModLogger::Instance().Warn(mod.manifest.uniqueId, "content.json missing 'Changes' array.");
			return false;
		}

		for (const auto& ch : doc["Changes"])
		{
			if (!ch.is_object()) continue;
			ParsedPatch p;
			p.modId = mod.manifest.uniqueId;
			p.action = ch.value("Action", "");
			p.target = ch.value("Target", "");
			p.fromFile = ch.value("FromFile", "");
			if (ch.contains("Entries")) p.entries = ch["Entries"];
			if (ch.contains("When")) p.when = ch["When"];
			if (ch.contains("FromArea")) p.fromArea = ch["FromArea"];
			if (ch.contains("ToArea")) p.toArea = ch["ToArea"];
			p.patchMode = ch.value("PatchMode", "Overlay");
			if (ch.contains("Tint")) p.tint = ch["Tint"];
			p.modConfig = modConfig;

			if (!p.action.empty() && !p.target.empty())
				mPatches.push_back(std::move(p));
		}
		return true;
	}
	catch (const std::exception& ex)
	{
		ModLogger::Instance().Error(mod.manifest.uniqueId, std::string("Failed to parse content.json: ") + ex.what());
		return false;
	}
}

void ContentPatcher::ApplyI18nForMod(const ModEntry& mod, const std::string& language)
{
	auto loadLangFile = [&](const std::string& langCode) {
		std::vector<uint8_t> bytes;
		if (!ModVfs::Instance().ReadModLocalFile(mod.manifest.uniqueId, "i18n/" + langCode + ".json", bytes))
			return;
		try
		{
			auto doc = nlohmann::json::parse(bytes.begin(), bytes.end());
			if (!doc.is_object()) return;
			for (auto& [k, v] : doc.items())
			{
				if (!v.is_string()) continue;
				std::string upKey = ToUpperStr(k);
				std::string val = v.get<std::string>();
				mAppliedStrings[upKey] = val;
				if (mStringSetter) mStringSetter(upKey, val);
			}
		}
		catch (const std::exception& ex)
		{
			ModLogger::Instance().Warn(mod.manifest.uniqueId, "i18n/" + langCode + ".json parse error: " + ex.what());
		}
	};

	// Load default English fallback first, then override with active language (e.g., "tr")
	loadLangFile("default");
	loadLangFile("en");
	if (!language.empty() && language != "en")
		loadLangFile(ToLowerStr(language));
}

static std::string JsonValueToString(const nlohmann::json& v)
{
	if (v.is_string()) return v.get<std::string>();
	if (v.is_boolean()) return v.get<bool>() ? "true" : "false";
	if (v.is_number_integer()) return std::to_string(v.get<int64_t>());
	if (v.is_number_float()) return std::to_string(v.get<double>());
	return {};
}

bool ContentPatcher::MatchesWhen(const nlohmann::json& when, const PatchContext& ctx, const nlohmann::json& modConfig) const
{
	if (when.is_null() || !when.is_object() || when.empty())
		return true;

	for (auto& [rawKey, expected] : when.items())
	{
		std::string actual;
		std::string keyLower = ToLowerStr(rawKey);
		if (keyLower == "stage") actual = ctx.stage;
		else if (keyLower == "gamemode") actual = ctx.gameMode;
		else if (keyLower == "language") actual = ctx.language;
		else if (keyLower == "level") actual = std::to_string(ctx.level);
		else if (keyLower == "wave") actual = std::to_string(ctx.wave);
		else if (keyLower == "ishugewave") actual = ctx.isHugeWave ? "true" : "false";
		else if (keyLower.starts_with("hasmod:"))
		{
			std::string id = NormalizeModId(rawKey.substr(7));
			actual = ctx.loadedModIds.count(id) ? "true" : "false";
		}
		else if (keyLower.starts_with("config."))
		{
			std::string cfgKey = rawKey.substr(7);
			if (modConfig.is_object() && modConfig.contains(cfgKey))
				actual = JsonValueToString(modConfig[cfgKey]);
		}

		// Compare case-insensitively; expected can be scalar or comma-separated/array of values
		std::string actualLow = ToLowerStr(actual);
		bool matched = false;
		if (expected.is_array())
		{
			for (const auto& item : expected)
			{
				if (ToLowerStr(JsonValueToString(item)) == actualLow)
				{
					matched = true;
					break;
				}
			}
		}
		else
		{
			matched = (ToLowerStr(JsonValueToString(expected)) == actualLow);
		}
		if (!matched) return false;
	}
	return true;
}

std::string ContentPatcher::SubstituteTokens(const std::string& input, const PatchContext& ctx, const nlohmann::json& modConfig) const
{
	std::string out = input;
	auto replaceAll = [&](const std::string& token, const std::string& val) {
		size_t pos = 0;
		while ((pos = out.find(token, pos)) != std::string::npos)
		{
			out.replace(pos, token.size(), val);
			pos += val.size();
		}
	};
	replaceAll("{{Stage}}", ctx.stage);
	replaceAll("{{GameMode}}", ctx.gameMode);
	replaceAll("{{Language}}", ctx.language);
	replaceAll("{{Level}}", std::to_string(ctx.level));
	replaceAll("{{Wave}}", std::to_string(ctx.wave));
	if (modConfig.is_object())
	{
		for (auto& [k, v] : modConfig.items())
			replaceAll("{{Config." + k + "}}", JsonValueToString(v));
	}
	return out;
}

void ContentPatcher::EvaluateAll(const PatchContext& ctx)
{
	for (const auto& p : mPatches)
	{
		if (!MatchesWhen(p.when, ctx, p.modConfig))
			continue;

		std::string act = ToLowerStr(p.action);
		if (act == "load") ApplyLoad(p, ctx);
		else if (act == "editdata") ApplyEditData(p, ctx);
		else if (act == "editimage") ApplyEditImage(p, ctx);
		else if (act == "editstrings") ApplyEditStrings(p, ctx);
	}
}

void ContentPatcher::ApplyLoad(const ParsedPatch& patch, const PatchContext& ctx)
{
	std::string from = SubstituteTokens(patch.fromFile, ctx, patch.modConfig);
	std::string target = SubstituteTokens(patch.target, ctx, patch.modConfig);
	std::vector<uint8_t> bytes;
	if (ModVfs::Instance().ReadModLocalFile(patch.modId, from, bytes))
	{
		ModVfs::Instance().RegisterMemoryFile(patch.modId, target, std::move(bytes));
	}
	else
	{
		ModLogger::Instance().Warn(patch.modId, "ContentPatcher Load failed, missing file: " + from);
	}
}

void ContentPatcher::ApplyEditImage(const ParsedPatch& patch, const PatchContext& ctx)
{
	std::string target = SubstituteTokens(patch.target, ctx, patch.modConfig);
	std::vector<uint8_t> targetBytes;
	if (auto vfsBytes = ModVfs::Instance().OpenBytes(target))
	{
		targetBytes = *vfsBytes;
	}
	else if (!mBaseAssetReader || !mBaseAssetReader(target, targetBytes))
	{
		ModLogger::Instance().Warn(patch.modId, "EditImage target not found: " + target);
		return;
	}

	RgbaImage dstImg;
	if (!ImagePatcher::DecodePng(targetBytes.data(), targetBytes.size(), dstImg))
		return;

	auto parseRect = [](const nlohmann::json& j) -> ImageRect {
		ImageRect r{};
		if (j.is_object())
		{
			r.x = j.value("X", j.value("x", 0));
			r.y = j.value("Y", j.value("y", 0));
			r.w = j.value("Width", j.value("w", 0));
			r.h = j.value("Height", j.value("h", 0));
		}
		return r;
	};

	std::string modeLow = ToLowerStr(patch.patchMode);
	if (modeLow == "tint" && patch.tint.is_object())
	{
		float r = patch.tint.value("r", 1.0f);
		float g = patch.tint.value("g", 1.0f);
		float b = patch.tint.value("b", 1.0f);
		float a = patch.tint.value("a", 1.0f);
		ImagePatcher::ApplyTint(dstImg, parseRect(patch.toArea), r, g, b, a);
	}
	else
	{
		std::string from = SubstituteTokens(patch.fromFile, ctx, patch.modConfig);
		std::vector<uint8_t> srcBytes;
		if (!ModVfs::Instance().ReadModLocalFile(patch.modId, from, srcBytes))
			return;
		RgbaImage srcImg;
		if (!ImagePatcher::DecodePng(srcBytes.data(), srcBytes.size(), srcImg))
			return;
		auto blend = (modeLow == "replace") ? PatchBlendMode::Replace : PatchBlendMode::Overlay;
		ImagePatcher::ApplyPatch(dstImg, srcImg, parseRect(patch.fromArea), parseRect(patch.toArea), blend);
	}

	std::vector<uint8_t> encoded;
	if (ImagePatcher::EncodePng(dstImg, encoded))
		ModVfs::Instance().RegisterMemoryFile(patch.modId, target, std::move(encoded));
}

void ContentPatcher::ApplyEditStrings(const ParsedPatch& patch, const PatchContext& ctx)
{
	if (!patch.entries.is_object()) return;
	for (auto& [k, v] : patch.entries.items())
	{
		if (!v.is_string()) continue;
		std::string upKey = ToUpperStr(k);
		std::string val = SubstituteTokens(v.get<std::string>(), ctx, patch.modConfig);
		mAppliedStrings[upKey] = val;
		if (mStringSetter) mStringSetter(upKey, val);
		// Preserve exact-case keys too (e.g. AchievementsScreen uses "Home Lawn Security", "%s Achievement!")
		if (k != upKey)
		{
			mAppliedStrings[k] = val;
			if (mStringSetter) mStringSetter(k, val);
		}
	}
}

static uint32_t ParseColorArgb(const nlohmann::json& j, uint32_t fallback = 0u)
{
	if (j.is_number_unsigned()) return j.get<uint32_t>();
	if (j.is_number_integer()) return static_cast<uint32_t>(j.get<int64_t>());
	if (!j.is_string()) return fallback;
	std::string s = j.get<std::string>();
	while (!s.empty() && std::isspace(static_cast<unsigned char>(s.front()))) s.erase(s.begin());
	while (!s.empty() && std::isspace(static_cast<unsigned char>(s.back()))) s.pop_back();
	if (s.empty()) return fallback;
	if (s[0] == '#') s.erase(0, 1);
	else if (s.size() >= 2 && s[0] == '0' && (s[1] == 'x' || s[1] == 'X')) s.erase(0, 2);
	if (s.size() != 6 && s.size() != 8) return fallback;
	uint32_t v = 0;
	for (char c : s)
	{
		v <<= 4;
		if (c >= '0' && c <= '9') v |= static_cast<uint32_t>(c - '0');
		else if (c >= 'a' && c <= 'f') v |= static_cast<uint32_t>(c - 'a' + 10);
		else if (c >= 'A' && c <= 'F') v |= static_cast<uint32_t>(c - 'A' + 10);
		else return fallback;
	}
	// Stored in engine ARGB order (0xAARRGGBB), matching StatusEffectEngine & ModAssetCache
	if (s.size() == 6) v |= 0xFF000000u;
	return v;
}

static SpriteSheetSpec ParseSpriteSheet(const nlohmann::json& j)
{
	SpriteSheetSpec s{};
	if (!j.is_object()) return s;
	s.imagePath = j.value("image", j.value("Image", ""));
	s.frameWidth = j.value("frameWidth", j.value("FrameWidth", 80));
	s.frameHeight = j.value("frameHeight", j.value("FrameHeight", 80));
	s.drawWidth = j.value("drawWidth", j.value("DrawWidth", 0));
	s.drawHeight = j.value("drawHeight", j.value("DrawHeight", 0));
	s.offsetX = j.value("offsetX", 0);
	s.offsetY = j.value("offsetY", 0);
	const auto* anims = j.contains("animations") ? &j["animations"] : (j.contains("Animations") ? &j["Animations"] : nullptr);
	if (anims && anims->is_object())
	{
		for (auto& [clipName, clipJson] : anims->items())
		{
			if (!clipJson.is_object()) continue;
			SpriteAnimClip clip;
			if (clipJson.contains("frames") && clipJson["frames"].is_array())
				clip.frames = clipJson["frames"].get<std::vector<int>>();
			clip.fps = clipJson.value("fps", 10.0f);
			clip.loop = clipJson.value("loop", true);
			s.clips[clipName] = std::move(clip);
		}
	}
	return s;
}

void ContentPatcher::ApplyEditData(const ParsedPatch& patch, const PatchContext& ctx)
{
	if (!patch.entries.is_object()) return;
	auto& reg = ModRegistry::Instance();
	std::string targetLow = ToLowerStr(SubstituteTokens(patch.target, ctx, patch.modConfig));

	if (targetLow == "data/plants")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			PlantStatsRecord* existing = reg.FindPlantById(key);
			PlantStatsRecord rec = existing ? *existing : PlantStatsRecord{};
			if (!existing) rec.namespacedId = key;

			if (obj.contains("name")) rec.displayName = obj["name"].get<std::string>();
			if (obj.contains("description")) rec.description = obj["description"].get<std::string>();
			if (obj.contains("flavor")) rec.flavorText = obj["flavor"].get<std::string>();
			if (obj.contains("cost")) rec.cost = obj["cost"].get<int32_t>();
			if (obj.contains("refreshTime")) rec.refreshTime = obj["refreshTime"].get<int32_t>();
			if (obj.contains("health")) rec.maxHealth = obj["health"].get<int32_t>();
			if (obj.contains("launchRate")) rec.launchRate = obj["launchRate"].get<int32_t>();
			if (obj.contains("subClass")) rec.subClass = obj["subClass"].get<int32_t>();
			if (obj.contains("burstCount")) rec.burstCount = obj["burstCount"].get<int32_t>();
			if (obj.contains("producesSun")) rec.producesSunAmount = obj["producesSun"].get<int32_t>();
			if (obj.contains("thornsDamage")) rec.thornsDamage = obj["thornsDamage"].get<int32_t>();
			if (obj.contains("contactStatus")) rec.contactStatusEffect = obj["contactStatus"].get<std::string>();
			if (obj.contains("contactStatusDuration")) rec.contactStatusDuration = obj["contactStatusDuration"].get<int32_t>();
			if (obj.contains("fireSound")) rec.fireSoundId = obj["fireSound"].get<std::string>();
			if (obj.contains("isNocturnal")) rec.isNocturnal = obj["isNocturnal"].get<bool>();
			if (obj.contains("isAquatic")) rec.isAquatic = obj["isAquatic"].get<bool>();
			if (obj.contains("isFungus")) rec.isFungus = obj["isFungus"].get<bool>();
			if (obj.contains("isFlying")) rec.isFlying = obj["isFlying"].get<bool>();
			if (obj.contains("packetIcon")) rec.packetIconPath = obj["packetIcon"].get<std::string>();
			if (obj.contains("spriteSheet")) rec.spriteSheet = ParseSpriteSheet(obj["spriteSheet"]);
			if (obj.contains("reanimBase") && obj["reanimBase"].is_string())
			{
				rec.reanimBase = obj["reanimBase"].get<std::string>();
				std::string baseClean = ToLowerStr(rec.reanimBase);
				int32_t baseId = reg.ResolveSeedId(baseClean);
				if (baseId < 0)
				{
					std::string compact;
					for (char c : baseClean)
						if (std::isalnum(static_cast<unsigned char>(c))) compact.push_back(c);
					baseId = reg.ResolveSeedId(compact);
				}
				rec.reanimBaseSeed = baseId;
			}
			if (obj.contains("reanimParts") && obj["reanimParts"].is_object())
			{
				for (auto& [partKey, partVal] : obj["reanimParts"].items())
				{
					if (partVal.is_string())
						rec.reanimParts[partKey] = SubstituteTokens(partVal.get<std::string>(), ctx, patch.modConfig);
					else if (partVal.is_null() || (partVal.is_boolean() && !partVal.get<bool>()))
						rec.reanimParts[partKey] = "";
				}
			}
			if (obj.contains("reanimShootParts") && obj["reanimShootParts"].is_object())
			{
				for (auto& [partKey, partVal] : obj["reanimShootParts"].items())
				{
					if (partVal.is_string())
						rec.reanimShootParts[partKey] = SubstituteTokens(partVal.get<std::string>(), ctx, patch.modConfig);
					else if (partVal.is_null() || (partVal.is_boolean() && !partVal.get<bool>()))
						rec.reanimShootParts[partKey] = "";
				}
			}
			if (obj.contains("ambientDripColor"))
				rec.ambientDripColor = ParseColorArgb(obj["ambientDripColor"], 0u);
			if (obj.contains("muzzleSplashColor"))
				rec.muzzleSplashColor = ParseColorArgb(obj["muzzleSplashColor"], 0u);
			if (obj.contains("shootShake"))
				rec.shootShake = obj["shootShake"].get<float>();
			if (obj.contains("projectile"))
			{
				std::string pKey = obj["projectile"].get<std::string>();
				int32_t pid = reg.ResolveProjectileId(pKey);
				if (pid < 0) pid = reg.ResolveProjectileId(ModRegistry::MakeNamespacedId(patch.modId, pKey));
				if (pid >= 0) rec.projectileType = pid;
			}

			if (existing) *existing = std::move(rec);
			else reg.RegisterCustomPlant(patch.modId, std::move(rec));
		}
	}
	else if (targetLow == "data/zombies")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			ZombieStatsRecord* existing = reg.FindZombieById(key);
			ZombieStatsRecord rec = existing ? *existing : ZombieStatsRecord{};
			if (!existing) rec.namespacedId = key;

			if (obj.contains("name")) rec.displayName = obj["name"].get<std::string>();
			if (obj.contains("description")) rec.description = obj["description"].get<std::string>();
			if (obj.contains("health")) rec.bodyHealth = obj["health"].get<int32_t>();
			if (obj.contains("helmHealth")) rec.helmHealth = obj["helmHealth"].get<int32_t>();
			if (obj.contains("shieldHealth")) rec.shieldHealth = obj["shieldHealth"].get<int32_t>();
			if (obj.contains("speedMultiplier")) rec.speedMultiplier = obj["speedMultiplier"].get<float>();
			if (obj.contains("pickWeight")) rec.pickWeight = obj["pickWeight"].get<int32_t>();
			if (obj.contains("startingLevel")) rec.startingLevel = obj["startingLevel"].get<int32_t>();
			if (obj.contains("firstAllowedWave")) rec.firstAllowedWave = obj["firstAllowedWave"].get<int32_t>();
			if (obj.contains("zombieValue")) rec.zombieValue = obj["zombieValue"].get<int32_t>();
			if (obj.contains("scale")) rec.scale = obj["scale"].get<float>();
			if (obj.contains("tint")) rec.tintRgba = ParseColorArgb(obj["tint"], 0xFFFFFFFFu);
			if (obj.contains("deathSound")) rec.deathSoundId = obj["deathSound"].get<std::string>();
			if (obj.contains("spriteSheet")) rec.spriteSheet = ParseSpriteSheet(obj["spriteSheet"]);

			if (existing) *existing = std::move(rec);
			else reg.RegisterCustomZombie(patch.modId, std::move(rec));
		}
	}
	else if (targetLow == "data/projectiles")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			int32_t existingId = reg.ResolveProjectileId(key);
			ProjectileStatsRecord* existing = existingId >= 0 ? reg.FindProjectile(existingId) : nullptr;
			ProjectileStatsRecord rec = existing ? *existing : ProjectileStatsRecord{};
			if (!existing) rec.namespacedId = key;

			if (obj.contains("damage")) rec.damage = obj["damage"].get<int32_t>();
			if (obj.contains("speed")) rec.speed = obj["speed"].get<float>();
			if (obj.contains("pierceCount")) rec.pierceCount = obj["pierceCount"].get<int32_t>();
			if (obj.contains("splashRadius")) rec.splashRadius = obj["splashRadius"].get<int32_t>();
			if (obj.contains("splashDamage")) rec.splashDamage = obj["splashDamage"].get<int32_t>();
			if (obj.contains("statusEffect")) rec.statusEffectId = obj["statusEffect"].get<std::string>();
			if (obj.contains("statusDuration")) rec.statusDurationTicks = obj["statusDuration"].get<int32_t>();
			if (obj.contains("tint")) rec.tintRgba = ParseColorArgb(obj["tint"], 0xFFFFFFFFu);
			if (obj.contains("splatColor")) rec.splatColor = ParseColorArgb(obj["splatColor"], 0u);
			if (obj.contains("rotationSpeed")) rec.rotationSpeed = obj["rotationSpeed"].get<float>();
			if (obj.contains("scale")) rec.scale = obj["scale"].get<float>();
			if (obj.contains("isLobbed")) rec.isLobbed = obj["isLobbed"].get<bool>();
			if (obj.contains("hitSound")) rec.hitSoundId = obj["hitSound"].get<std::string>();
			if (obj.contains("image")) rec.imagePath = obj["image"].get<std::string>();

			if (existing) *existing = std::move(rec);
			else reg.RegisterCustomProjectile(patch.modId, std::move(rec));
		}
	}
	else if (targetLow == "data/fusions")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			FusionRecipe r;
			r.id = ModRegistry::MakeNamespacedId(patch.modId, key);
			r.ownerModId = patch.modId;
			r.baseSeed = reg.ResolveSeedId(obj.value("base", ""));
			r.catalystSeed = reg.ResolveSeedId(obj.value("catalyst", ""));
			r.resultSeed = reg.ResolveSeedId(obj.value("result", ""));
			r.extraSunCost = obj.value("extraSunCost", 0);
			r.particleEffect = obj.value("particleEffect", -1);
			r.soundId = obj.value("sound", "");
			if (r.baseSeed >= 0 && r.catalystSeed >= 0 && r.resultSeed >= 0)
				reg.RegisterFusion(std::move(r));
		}
	}
	else if (targetLow == "data/statuseffects")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			StatusEffectDef def;
			def.id = key;
			def.maxStacks = obj.value("maxStacks", 5);
			def.tickInterval = obj.value("tickInterval", 50);
			def.damagePerTick = obj.value("damagePerTick", 0);
			def.speedMultiplier = obj.value("speedMultiplier", 1.0f);
			def.damageTakenMultiplier = obj.value("damageTakenMultiplier", 1.0f);
			def.stunned = obj.value("stunned", false);
			if (obj.contains("tint"))
				def.tintRgba = ParseColorArgb(obj["tint"], 0xFFFFFFFFu);
			StatusEffectEngine::Instance().RegisterEffect(std::move(def));
		}
	}
	else if (targetLow == "data/audio")
	{
		for (auto& [key, obj] : patch.entries.items())
		{
			if (!obj.is_object()) continue;
			CustomAudioDef a;
			a.namespacedId = key;
			a.ownerModId = patch.modId;
			a.virtualPath = obj.value("file", obj.value("path", ""));
			a.isMusic = obj.value("isMusic", false);
			a.defaultVolume = obj.value("volume", 1.0f);
			if (!a.virtualPath.empty())
				reg.RegisterAudio(std::move(a));
		}
	}
}

} // namespace PvzMod
