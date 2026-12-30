/*
 * PvZ-SMAPI (LawnLoader) — Interactive Command Console
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODCONSOLE_H
#define PVZP_MODDING_MODCONSOLE_H

#include <functional>
#include <mutex>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace PvzMod
{

struct ConsoleCommand
{
	std::string name;
	std::string ownerModId;
	std::string help;
	std::function<std::string(const std::vector<std::string>& args)> handler;
};

class ModConsole
{
public:
	static ModConsole& Instance();

	void ClearCustomCommands();
	void UnregisterModCommands(const std::string& modId);
	void RegisterCommand(const std::string& ownerModId, const std::string& name, const std::string& help,
		std::function<std::string(const std::vector<std::string>& args)> handler);

	std::string Execute(std::string_view commandLine);
	std::vector<std::pair<std::string, std::string>> ListCommands() const;

	// Live game hooks (wired by game engine when not in headless test)
	void SetBuiltinGameCallbacks(
		std::function<std::string(int)> setSunFn,
		std::function<std::string(const std::string&, int)> spawnZombieFn,
		std::function<std::string(const std::string&, int, int)> plantSeedFn,
		std::function<std::string(float)> setSpeedFn,
		std::function<std::string()> killAllFn,
		std::function<std::string()> winLevelFn,
		std::function<std::string()> reloadModsFn);

	static std::vector<std::string> Tokenize(std::string_view line);

private:
	ModConsole();
	void RegisterBuiltins();

	mutable std::mutex mMutex;
	std::unordered_map<std::string, ConsoleCommand> mCommands;

	std::function<std::string(int)> mSetSun;
	std::function<std::string(const std::string&, int)> mSpawnZombie;
	std::function<std::string(const std::string&, int, int)> mPlantSeed;
	std::function<std::string(float)> mSetSpeed;
	std::function<std::string()> mKillAll;
	std::function<std::string()> mWinLevel;
	std::function<std::string()> mReloadMods;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODCONSOLE_H
