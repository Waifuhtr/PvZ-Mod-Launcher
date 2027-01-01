/*
 * PvZ-SMAPI (LawnLoader) — Central Mod Engine Orchestrator
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODENGINE_H
#define PVZP_MODDING_MODENGINE_H

#include "ModTypes.h"
#include "ModHooks.h"
#include <atomic>
#include <string>
#include <string_view>
#include <vector>

namespace PvzMod
{

struct ModLaunchOptions
{
	std::string modsDir;
	std::string profileId = "default";
	std::string profileDir;
	std::string logsDir;
	std::vector<std::string> excludedMods;
	bool safeMode = false;
	bool vanillaMode = false;
	bool showConsoleOverlay = false;
};

class ModEngine
{
public:
	static ModEngine& Instance();

	// Command-line parsing hooks
	bool HandleCmdLineParam(std::string_view paramName, std::string_view paramValue);

	// Lifecycle
	void Bootstrap(const std::string& resourceDir, const std::string& appDataDir);
	void OnStringsLoaded();
	void OnGameLaunched();
	void Shutdown();

	// Inspection & status
	bool IsActive() const noexcept { return mBootstrapped && !mOptions.safeMode && !mOptions.vanillaMode; }
	const ModLaunchOptions& Options() const noexcept { return mOptions; }
	const ModProfileConfig& Profile() const noexcept { return mProfile; }
	const ResolveReport& LastResolveReport() const noexcept { return mResolveReport; }
	const std::string& ProfileCacheHash() const noexcept { return mProfileCacheHash; }

	std::string GetModConfigPath(const std::string& modId) const;
	std::string GetModDataPath(const std::string& modId) const;
	void SetActiveExecutingMod(std::string_view modId);
	std::string GetActiveExecutingMod() const;

	// Discovery helper (exposed for headless unit tests too)
	static std::vector<ModEntry> DiscoverMods(const std::string& modsDir, const ModProfileConfig& profile);

private:
	ModEngine() = default;

	void WriteCrashGuard(const std::string& stage, const std::string& activeMod);
	void ClearCrashGuard();

	ModLaunchOptions mOptions;
	ModProfileConfig mProfile;
	ResolveReport mResolveReport;
	std::string mProfileCacheHash = "vanilla";
	std::string mCrashGuardPath;
	std::string mActiveModId;
	bool mBootstrapped = false;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODENGINE_H
