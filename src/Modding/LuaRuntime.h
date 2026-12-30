/*
 * PvZ-SMAPI (LawnLoader) — Sandboxed Lua 5.4/5.5 + Sol2 Mod Runtime
 * Features: per-mod sol::environment, CPU instruction watchdog, circuit breaker,
 *           mod-to-mod API bridge (exposeApi/getApi), GMCM config, i18n, storage, live hot-reload.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_LUARUNTIME_H
#define PVZP_MODDING_LUARUNTIME_H

#include "ModTypes.h"
#include <cstdint>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>
#include <nlohmann/json.hpp>
#include <sol/sol.hpp>

namespace PvzMod
{

class LuaRuntime
{
public:
	static constexpr int kDefaultWatchdogInstructions = 500000;

	static LuaRuntime& Instance();
	~LuaRuntime();

	void Initialize();
	void Shutdown();
	bool IsInitialized() const noexcept { return mInitialized; }

	void SetWatchdogLimit(int instructions) noexcept { mWatchdogLimit = instructions; }

	bool LoadModScript(const ModEntry& mod, const nlohmann::json& config, const std::string& language);
	bool ReloadAll(const std::vector<ModEntry>& mods, const std::string& language);
	void NotifyConfigChanged(const std::string& modId, const nlohmann::json& newConfig);

	sol::object GetExposedApi(const std::string& modId) const;
	size_t LoadedScriptCount() const noexcept { return mModEnvs.size(); }

	// Public conversion helpers for tests and bindings
	static sol::object JsonToLua(sol::state_view lua, const nlohmann::json& j);
	static nlohmann::json LuaToJson(const sol::object& obj, int depth = 0);

private:
	LuaRuntime() = default;

	void SetupSandbox();
	sol::table BuildModApiObject(const ModEntry& mod, const nlohmann::json& config, const std::string& language);
	sol::table LoadI18nTable(const std::string& modId, const std::string& language);
	sol::object LoadModModule(const std::string& modId, sol::environment& env, const std::string& moduleName);

	// Short-signature helpers so Sol2 GC metatable keys never truncate/collide on GCC/Clang
	struct BindCtx;
	void BindLogApi(const BindCtx& c);
	void BindConfigApi(const BindCtx& c);
	void BindI18nApi(const BindCtx& c);
	void BindStorageApi(const BindCtx& c);
	void BindEventsApi(const BindCtx& c);
	void BindRegistryApi(const BindCtx& c);
	void BindStatusDataApi(const BindCtx& c);
	void BindConsoleApi(const BindCtx& c);
	void BindBoardApi(const BindCtx& c);
	void BindDrawAudioApi(const BindCtx& c);
	void BindRequireFn(const BindCtx& c);

	std::unique_ptr<sol::state> mLua;
	bool mInitialized = false;
	int mWatchdogLimit = kDefaultWatchdogInstructions;

	std::unordered_map<std::string, sol::environment> mModEnvs;
	std::unordered_map<std::string, sol::table> mModConfigs;
	std::unordered_map<std::string, sol::object> mExposedApis;
	std::unordered_map<std::string, std::unordered_map<std::string, sol::object>> mModuleCache;
};

} // namespace PvzMod

#endif // PVZP_MODDING_LUARUNTIME_H
