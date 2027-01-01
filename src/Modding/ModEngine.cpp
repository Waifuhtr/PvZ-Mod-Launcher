/*
 * PvZ-SMAPI (LawnLoader) — Central Mod Engine Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModEngine.h"
#include "ContentPatcher.h"
#include "EventBus.h"
#include "LuaRuntime.h"
#include "ModConsole.h"
#include "ModGameBridge.h"
#include "ModLogger.h"
#include "ModRegistry.h"
#include "ModResolver.h"
#include "ModVfs.h"
#include "StatusEffectEngine.h"
#include "ZipReader.h"

#include <algorithm>
#include <chrono>
#include <filesystem>
#include <fstream>
#include <unordered_set>

namespace PvzMod
{

bool IsModdingEnabled() noexcept
{
#ifdef PVZP_MODDING
	return true;
#else
	return false;
#endif
}

ModEngine& ModEngine::Instance()
{
	static ModEngine sInstance;
	return sInstance;
}

bool ModEngine::HandleCmdLineParam(std::string_view paramName, std::string_view paramValue)
{
	if (paramName == "-modsdir")
	{
		mOptions.modsDir = std::string(paramValue);
		return true;
	}
	if (paramName == "-modprofile")
	{
		mOptions.profileId = std::string(paramValue);
		return true;
	}
	if (paramName == "-profiledir")
	{
		mOptions.profileDir = std::string(paramValue);
		return true;
	}
	if (paramName == "-modlogsdir")
	{
		mOptions.logsDir = std::string(paramValue);
		return true;
	}
	if (paramName == "-safemode")
	{
		mOptions.safeMode = true;
		return true;
	}
	if (paramName == "-vanilla")
	{
		mOptions.vanillaMode = true;
		return true;
	}
	if (paramName == "-modconsole")
	{
		mOptions.showConsoleOverlay = true;
		return true;
	}
	if (paramName == "-excludemods")
	{
		std::string raw(paramValue);
		size_t start = 0;
		while (start < raw.size())
		{
			size_t comma = raw.find(',', start);
			std::string token = (comma == std::string::npos) ? raw.substr(start) : raw.substr(start, comma - start);
			std::string norm = NormalizeModId(token);
			if (!norm.empty())
				mOptions.excludedMods.push_back(std::move(norm));
			if (comma == std::string::npos) break;
			start = comma + 1;
		}
		return true;
	}
	return false;
}

static nlohmann::json LoadModConfigWithDefaults(const ModEntry& mod, const std::string& configPath)
{
	nlohmann::json cfg = nlohmann::json::object();

	// 1. Apply defaults from config_schema.json if present
	std::string schemaFile = mod.manifest.configSchema.empty() ? "config_schema.json" : mod.manifest.configSchema;
	std::vector<uint8_t> schemaBytes;
	if (ModVfs::Instance().ReadModLocalFile(mod.manifest.uniqueId, schemaFile, schemaBytes))
	{
		try
		{
			auto schema = nlohmann::json::parse(schemaBytes.begin(), schemaBytes.end());
			if (schema.is_object() && schema.contains("fields") && schema["fields"].is_array())
			{
				for (const auto& f : schema["fields"])
				{
					if (f.is_object() && f.contains("key") && f.contains("default"))
						cfg[f["key"].get<std::string>()] = f["default"];
				}
			}
		}
		catch (...) {}
	}

	// 2. Overlay user's saved config.json for this profile
	std::ifstream in(configPath, std::ios::binary);
	if (in)
	{
		try
		{
			auto userCfg = nlohmann::json::parse(in);
			if (userCfg.is_object())
			{
				for (auto& [k, v] : userCfg.items())
					cfg[k] = v;
			}
		}
		catch (...) {}
	}
	return cfg;
}

std::vector<ModEntry> ModEngine::DiscoverMods(const std::string& modsDir, const ModProfileConfig& profile)
{
	std::vector<ModEntry> entries;
	std::error_code ec;
	std::filesystem::path root(modsDir);
	if (!std::filesystem::is_directory(root, ec))
		return entries;

	const bool useExplicitEnabledList = !profile.enabledMods.empty();
	std::unordered_set<std::string> enabledSet;
	for (const auto& id : profile.enabledMods)
		enabledSet.insert(NormalizeModId(id));

	for (const auto& item : std::filesystem::directory_iterator(root, ec))
	{
		std::string name = item.path().filename().string();
		if (name.empty() || name[0] == '.') continue;

		if (item.is_directory(ec))
		{
			auto manifestPath = item.path() / "manifest.json";
			if (!std::filesystem::exists(manifestPath, ec)) continue;

			std::string err;
			auto manifest = ModManifest::LoadFromFile(manifestPath.string(), err);
			if (!manifest)
			{
				ModLogger::Instance().Error("SMAPI", "Invalid manifest in '" + name + "': " + err);
				continue;
			}
			ModEntry e;
			e.manifest = std::move(*manifest);
			e.rootPath = item.path().string();
			e.isArchive = false;
			e.enabled = !useExplicitEnabledList || enabledSet.count(NormalizeModId(e.manifest.uniqueId)) > 0;
			entries.push_back(std::move(e));
		}
		else if (item.is_regular_file(ec))
		{
			std::string ext = item.path().extension().string();
			std::transform(ext.begin(), ext.end(), ext.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
			if (ext != ".pvzmod" && ext != ".zip") continue;

			ZipReader zr;
			std::string err;
			if (!zr.Open(item.path().string(), err))
			{
				ModLogger::Instance().Error("SMAPI", "Cannot read mod archive '" + name + "': " + err);
				continue;
			}

			std::string manifestKey = "manifest.json";
			if (!zr.Contains(manifestKey))
			{
				for (const auto& p : zr.ListPaths())
				{
					if (p.ends_with("/manifest.json") && p.find('/') == p.rfind('/'))
					{
						manifestKey = p;
						break;
					}
				}
			}

			std::vector<uint8_t> bytes;
			if (!zr.ReadEntry(manifestKey, bytes))
			{
				ModLogger::Instance().Warn("SMAPI", "Archive '" + name + "' has no manifest.json; skipped.");
				continue;
			}

			try
			{
				auto j = nlohmann::json::parse(bytes.begin(), bytes.end());
				auto manifest = ModManifest::ParseJson(j, err);
				if (!manifest)
				{
					ModLogger::Instance().Error("SMAPI", "Invalid archive manifest '" + name + "': " + err);
					continue;
				}
				ModEntry e;
				e.manifest = std::move(*manifest);
				e.rootPath = item.path().string();
				e.isArchive = true;
				e.enabled = !useExplicitEnabledList || enabledSet.count(NormalizeModId(e.manifest.uniqueId)) > 0;
				entries.push_back(std::move(e));
			}
			catch (const std::exception& ex)
			{
				ModLogger::Instance().Error("SMAPI", "JSON error in '" + name + "': " + ex.what());
			}
		}
	}

	return entries;
}

void ModEngine::Bootstrap(const std::string& resourceDir, const std::string& appDataDir)
{
	if (mBootstrapped) return;

	namespace fs = std::filesystem;
	if (mOptions.modsDir.empty())
		mOptions.modsDir = (fs::path(appDataDir) / "mods").string();
	if (mOptions.profileDir.empty())
		mOptions.profileDir = appDataDir;
	if (mOptions.logsDir.empty())
		mOptions.logsDir = (fs::path(appDataDir) / "logs").string();

	ModLogger::Instance().InitFile(mOptions.logsDir);
	ModLogger::Instance().Info("SMAPI", std::string("PvZ-SMAPI (LawnLoader) v") + kModApiVersion + " starting...");
	ModLogger::Instance().Info("SMAPI", "ResourceDir=" + resourceDir + " | ModsDir=" + mOptions.modsDir + " | Profile=" + mOptions.profileId);

	ModRegistry::Instance().Reset();
	ModRegistry::Instance().SeedVanillaDefaults();
	StatusEffectEngine::Instance().Reset();
	EntityModDataStore::Instance().ClearAll();
	ContentPatcher::Instance().Clear();

	mCrashGuardPath = (fs::path(mOptions.logsDir) / "crash-guard.lock").string();

	std::error_code ec;
	fs::create_directories(mOptions.modsDir, ec);
	fs::create_directories(fs::path(mOptions.profileDir) / "configs", ec);
	fs::create_directories(fs::path(mOptions.profileDir) / "moddata", ec);

	mProfile = ModProfileConfig::LoadFromFile((fs::path(mOptions.profileDir) / "profile.json").string());
	mProfile.profileId = mOptions.profileId;

	if (mOptions.safeMode || mOptions.vanillaMode || mProfile.safeMode || mProfile.vanillaMode)
	{
		ModLogger::Instance().Warn("SMAPI", "Running in Safe/Vanilla mode — all mods skipped.");
		ModVfs::Instance().Clear();
		mProfileCacheHash = "vanilla";
		mBootstrapped = true;
		return;
	}

	WriteCrashGuard("bootstrap", "SMAPI");

	auto discovered = DiscoverMods(mOptions.modsDir, mProfile);
	if (!mOptions.excludedMods.empty())
	{
		std::unordered_set<std::string> excludedSet(mOptions.excludedMods.begin(), mOptions.excludedMods.end());
		for (auto& mod : discovered)
		{
			if (excludedSet.count(NormalizeModId(mod.manifest.uniqueId)) > 0)
			{
				mod.enabled = false;
				mod.statusReason = "Excluded by pre-launch validation";
				ModLogger::Instance().Warn("SMAPI", "Pre-launch quarantined mod skipped: " + mod.manifest.uniqueId);
			}
		}
	}
	auto apiVer = SemVer::Parse(kModApiVersion).value_or(SemVer{1, 0, 0, ""});
	mResolveReport = ModResolver::Resolve(std::move(discovered), apiVer, mProfile.loadOrder);

	for (const auto& w : mResolveReport.warnings)
		ModLogger::Instance().Warn("SMAPI", w);
	for (const auto& err : mResolveReport.errors)
		ModLogger::Instance().Error("SMAPI", err);

	ModVfs::Instance().Clear();
	for (const auto& mod : mResolveReport.orderedLoaded)
	{
		WriteCrashGuard("mount_vfs", mod.manifest.uniqueId);
		bool ok = mod.isArchive
			? ModVfs::Instance().MountZip(mod.manifest.uniqueId, mod.rootPath)
			: ModVfs::Instance().MountDirectory(mod.manifest.uniqueId, mod.rootPath);
		if (ok)
			ModLogger::Instance().Info("SMAPI", "Mounted " + mod.manifest.name + " v" + mod.manifest.version.ToString() + " (" + mod.manifest.uniqueId + ")");
		else
			ModLogger::Instance().Warn("SMAPI", "Failed to mount VFS for " + mod.manifest.uniqueId);
	}

	auto conflicts = ModVfs::Instance().DetectConflicts();
	for (const auto& c : conflicts)
	{
		ModLogger::Instance().Warn("SMAPI", "Asset overlap on '" + c.virtualPath + "' — winner: " + c.winnerModId);
	}

	mProfileCacheHash = ModVfs::Instance().ComputeProfileCacheHash(mOptions.profileId);
	ModLogger::Instance().Info("SMAPI", "Loaded " + std::to_string(mResolveReport.orderedLoaded.size()) +
		" mod(s), skipped " + std::to_string(mResolveReport.skipped.size()) +
		" | CacheHash=" + mProfileCacheHash);

	WriteCrashGuard("running", "");
	mBootstrapped = true;
}

void ModEngine::OnStringsLoaded()
{
	if (!IsActive()) return;

	// Runs on LoadingThreadProc (worker thread): defer SetGameString mutations to main thread
	// in OnGameLaunched() so mStringProperties cannot rehash concurrently with TitleScreen::Draw.
	ContentPatcher::Instance().SetStringSetter(nullptr);

	PatchContext ctx{};
	ctx.language = "tr";
	for (auto& mod : mResolveReport.orderedLoaded)
	{
		WriteCrashGuard("content_patcher", mod.manifest.uniqueId);
		ctx.loadedModIds[NormalizeModId(mod.manifest.uniqueId)] = true;
		auto cfg = LoadModConfigWithDefaults(mod, GetModConfigPath(mod.manifest.uniqueId));
		ContentPatcher::Instance().ApplyI18nForMod(mod, ctx.language);
		if (!ContentPatcher::Instance().LoadPackForMod(mod, cfg))
		{
			mod.state = ModState::FailedRuntime;
			mod.statusReason = "content.json load error";
			ModLogger::Instance().Error("SMAPI", "Quarantined broken content pack for " + mod.manifest.uniqueId);
		}
	}

	ContentPatcher::Instance().EvaluateAll(ctx);
	WriteCrashGuard("running", "");
	ModLogger::Instance().Info("ContentPatcher",
		"Evaluated " + std::to_string(ContentPatcher::Instance().PatchCount()) + " declarative patch(es).");
}

void ModEngine::OnGameLaunched()
{
	if (!IsActive()) return;

	// Now safely on the main thread: flush all i18n and EditStrings patches into SexyAppBase.
	if (auto* bridge = GetActiveGameBridge())
	{
		ContentPatcher::Instance().SetStringSetter([bridge](const std::string& k, const std::string& v) {
			bridge->SetGameString(k, v);
		});
		for (const auto& [k, v] : ContentPatcher::Instance().AppliedStrings())
		{
			bridge->SetGameString(k, v);
		}
	}

	WriteCrashGuard("lua_init", "LuaVM");
	LuaRuntime::Instance().Initialize();

	for (auto& mod : mResolveReport.orderedLoaded)
	{
		if (mod.state == ModState::FailedRuntime)
			continue;
		WriteCrashGuard("lua_load", mod.manifest.uniqueId);
		auto cfg = LoadModConfigWithDefaults(mod, GetModConfigPath(mod.manifest.uniqueId));
		if (!LuaRuntime::Instance().LoadModScript(mod, cfg, "tr"))
		{
			mod.state = ModState::FailedRuntime;
			mod.statusReason = "Lua script load error";
			ModLogger::Instance().Error("SMAPI", "Disabled Lua script after load failure: " + mod.manifest.uniqueId);
		}
	}

	WriteCrashGuard("running", "");
	ModEventPayload ev{};
	ev.type = EventType::GameLaunched;
	EventBus::Instance().Dispatch(ev);
	ModLogger::Instance().Info("SMAPI", "GameLaunched event dispatched to " +
		std::to_string(LuaRuntime::Instance().LoadedScriptCount()) + " Lua script(s).");
}

void ModEngine::Shutdown()
{
	if (!mBootstrapped) return;
	ModLogger::Instance().Info("SMAPI", "PvZ-SMAPI shutting down cleanly.");
	LuaRuntime::Instance().Shutdown();
	EventBus::Instance().Clear();
	ContentPatcher::Instance().Clear();
	ClearCrashGuard();
	ModVfs::Instance().Clear();
	ModLogger::Instance().Shutdown();
	mBootstrapped = false;
}

std::string ModEngine::GetModConfigPath(const std::string& modId) const
{
	return (std::filesystem::path(mOptions.profileDir) / "configs" / (NormalizeModId(modId) + ".json")).string();
}

std::string ModEngine::GetModDataPath(const std::string& modId) const
{
	return (std::filesystem::path(mOptions.profileDir) / "moddata" / (NormalizeModId(modId) + ".json")).string();
}

void ModEngine::SetActiveExecutingMod(std::string_view modId)
{
	mActiveModId = std::string(modId);
}

std::string ModEngine::GetActiveExecutingMod() const
{
	return mActiveModId;
}

void ModEngine::WriteCrashGuard(const std::string& stage, const std::string& activeMod)
{
	if (mCrashGuardPath.empty()) return;
	nlohmann::json j{
		{"profileId", mOptions.profileId},
		{"stage", stage},
		{"activeMod", activeMod},
		{"timestampMs", std::chrono::duration_cast<std::chrono::milliseconds>(
			std::chrono::system_clock::now().time_since_epoch()).count()}
	};
	std::ofstream out(mCrashGuardPath, std::ios::binary | std::ios::trunc);
	if (out) out << j.dump(2) << "\n";
}

void ModEngine::ClearCrashGuard()
{
	if (mCrashGuardPath.empty()) return;
	std::error_code ec;
	std::filesystem::remove(mCrashGuardPath, ec);
}

} // namespace PvzMod
