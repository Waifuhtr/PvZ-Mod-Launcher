/*
 * PvZ-SMAPI (LawnLoader) — Sandboxed Lua + Sol2 Runtime Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "LuaRuntime.h"
#include "EventBus.h"
#include "ModConsole.h"
#include "ModEngine.h"
#include "ModGameBridge.h"
#include "ModLogger.h"
#include "ModRegistry.h"
#include "ModVfs.h"
#include "StatusEffectEngine.h"

#include <algorithm>
#include <chrono>
#include <filesystem>
#include <fstream>

namespace PvzMod
{

namespace
{
IModGameBridge* gGameBridge = nullptr;

void LuaWatchdogHook(lua_State* L, lua_Debug*)
{
	luaL_error(L, "Mod script aborted by CPU watchdog (possible infinite loop)");
}

class LuaWatchdogGuard
{
public:
	LuaWatchdogGuard(lua_State* L, int maxInstructions) : mL(L)
	{
		if (mL && maxInstructions > 0)
			lua_sethook(mL, LuaWatchdogHook, LUA_MASKCOUNT, maxInstructions);
	}
	~LuaWatchdogGuard()
	{
		if (mL)
			lua_sethook(mL, nullptr, 0, 0);
	}
private:
	lua_State* mL;
};

EventPriority ParsePriority(const std::string& p)
{
	std::string low = NormalizeModId(p);
	if (low == "highest") return EventPriority::Highest;
	if (low == "high") return EventPriority::High;
	if (low == "low") return EventPriority::Low;
	if (low == "lowest") return EventPriority::Lowest;
	return EventPriority::Normal;
}
} // namespace

void SetActiveGameBridge(IModGameBridge* bridge)
{
	gGameBridge = bridge;
}

IModGameBridge* GetActiveGameBridge()
{
	return gGameBridge;
}

LuaRuntime& LuaRuntime::Instance()
{
	static LuaRuntime sInstance;
	return sInstance;
}

void LuaRuntime::Initialize()
{
	Shutdown();
	mLua = std::make_unique<sol::state>();
	SetupSandbox();
	mInitialized = true;
}

void LuaRuntime::Shutdown()
{
	if (!mInitialized) return;
	EventBus::Instance().Clear();
	ModConsole::Instance().ClearCustomCommands();
	mModuleCache.clear();
	mExposedApis.clear();
	mModConfigs.clear();
	mModEnvs.clear();
	mLua.reset();
	mInitialized = false;
}

void LuaRuntime::SetupSandbox()
{
	sol::state& lua = *mLua;
	lua.open_libraries(
		sol::lib::base,
		sol::lib::math,
		sol::lib::string,
		sol::lib::table,
		sol::lib::utf8,
		sol::lib::coroutine
	);

	// Strictly strip unsafe globals
	lua["dofile"] = sol::nil;
	lua["loadfile"] = sol::nil;
	lua["io"] = sol::nil;
	lua["os"] = sol::nil;
	lua["package"] = sol::nil;
	lua["debug"] = sol::nil;
	lua["collectgarbage"] = sol::nil;

	// Provide minimal safe time table
	sol::table safeTime = lua.create_table();
	safeTime["nowMs"] = []() -> double {
		using namespace std::chrono;
		return static_cast<double>(duration_cast<milliseconds>(system_clock::now().time_since_epoch()).count());
	};
	lua["time"] = safeTime;
}

sol::object LuaRuntime::JsonToLua(sol::state_view lua, const nlohmann::json& j)
{
	if (j.is_null()) return sol::make_object(lua, sol::nil);
	if (j.is_boolean()) return sol::make_object(lua, j.get<bool>());
	if (j.is_number_integer()) return sol::make_object(lua, j.get<int64_t>());
	if (j.is_number_unsigned()) return sol::make_object(lua, static_cast<double>(j.get<uint64_t>()));
	if (j.is_number_float()) return sol::make_object(lua, j.get<double>());
	if (j.is_string()) return sol::make_object(lua, j.get<std::string>());
	if (j.is_array())
	{
		sol::table t = lua.create_table(static_cast<int>(j.size()), 0);
		int idx = 1;
		for (const auto& item : j)
			t[idx++] = JsonToLua(lua, item);
		return t;
	}
	if (j.is_object())
	{
		sol::table t = lua.create_table(0, static_cast<int>(j.size()));
		for (auto& [k, v] : j.items())
			t[k] = JsonToLua(lua, v);
		return t;
	}
	return sol::make_object(lua, sol::nil);
}

nlohmann::json LuaRuntime::LuaToJson(const sol::object& obj, int depth)
{
	if (depth > 16 || !obj.valid() || obj.is<sol::nil_t>()) return nullptr;
	switch (obj.get_type())
	{
	case sol::type::boolean: return obj.as<bool>();
	case sol::type::number:
	{
		double d = obj.as<double>();
		if (static_cast<double>(static_cast<int64_t>(d)) == d)
			return static_cast<int64_t>(d);
		return d;
	}
	case sol::type::string: return obj.as<std::string>();
	case sol::type::table:
	{
		sol::table t = obj.as<sol::table>();
		bool isArray = true;
		size_t count = 0;
		for (auto& kv : t)
		{
			count++;
			if (!kv.first.is<int64_t>())
			{
				isArray = false;
				break;
			}
		}
		if (isArray && count > 0)
		{
			nlohmann::json arr = nlohmann::json::array();
			for (size_t i = 1; i <= count; ++i)
				arr.push_back(LuaToJson(t[i], depth + 1));
			return arr;
		}
		nlohmann::json out = nlohmann::json::object();
		for (auto& kv : t)
		{
			if (kv.first.is<std::string>())
				out[kv.first.as<std::string>()] = LuaToJson(kv.second, depth + 1);
			else if (kv.first.is<int64_t>())
				out[std::to_string(kv.first.as<int64_t>())] = LuaToJson(kv.second, depth + 1);
		}
		return out;
	}
	default:
		return nullptr;
	}
}

sol::table LuaRuntime::LoadI18nTable(const std::string& modId, const std::string& language)
{
	sol::state& lua = *mLua;
	sol::table tbl = lua.create_table();
	auto loadOne = [&](const std::string& code) {
		std::vector<uint8_t> bytes;
		if (!ModVfs::Instance().ReadModLocalFile(modId, "i18n/" + code + ".json", bytes))
			return;
		try
		{
			auto doc = nlohmann::json::parse(bytes.begin(), bytes.end());
			if (!doc.is_object()) return;
			for (auto& [k, v] : doc.items())
				if (v.is_string()) tbl[k] = v.get<std::string>();
		}
		catch (...) {}
	};
	loadOne("default");
	loadOne("en");
	if (!language.empty() && language != "en")
		loadOne(NormalizeModId(language));
	return tbl;
}

sol::object LuaRuntime::LoadModModule(const std::string& modId, sol::environment& env, const std::string& moduleName)
{
	std::string normMod = NormalizeModId(modId);
	if (auto it = mModuleCache[normMod].find(moduleName); it != mModuleCache[normMod].end())
		return it->second;

	// Convert "foo.bar" -> "foo/bar.lua", reject traversal
	std::string rel = moduleName;
	std::replace(rel.begin(), rel.end(), '.', '/');
	if (!rel.ends_with(".lua")) rel += ".lua";
	if (rel.find("..") != std::string::npos || rel.starts_with("/"))
	{
		ModLogger::Instance().Error(modId, "Blocked unsafe require path: " + moduleName);
		return sol::make_object(*mLua, sol::nil);
	}

	std::vector<uint8_t> bytes;
	if (!ModVfs::Instance().ReadModLocalFile(modId, rel, bytes))
	{
		ModLogger::Instance().Error(modId, "Module not found: " + rel);
		return sol::make_object(*mLua, sol::nil);
	}

	std::string src(bytes.begin(), bytes.end());
	LuaWatchdogGuard guard(mLua->lua_state(), mWatchdogLimit);
	sol::protected_function_result res = mLua->safe_script(src, env, sol::script_pass_on_error, "@" + modId + "/" + rel);
	if (!res.valid())
	{
		sol::error err = res;
		ModLogger::Instance().Error(modId, std::string("Error in require('") + moduleName + "'): " + err.what());
		return sol::make_object(*mLua, sol::nil);
	}
	sol::object val = res.get<sol::object>();
	mModuleCache[normMod][moduleName] = val;
	return val;
}

sol::table LuaRuntime::BuildModApiObject(const ModEntry& mod, const nlohmann::json& config, const std::string& language)
{
	sol::state& lua = *mLua;
	const std::string modId = mod.manifest.uniqueId;
	const std::string normModId = NormalizeModId(modId);

	sol::table api = lua.create_table();

	// 1. manifest
	sol::table manifestTbl = lua.create_table();
	manifestTbl["uniqueId"] = mod.manifest.uniqueId;
	manifestTbl["name"] = mod.manifest.name;
	manifestTbl["author"] = mod.manifest.author;
	manifestTbl["version"] = mod.manifest.version.ToString();
	manifestTbl["apiVersion"] = kModApiVersion;
	api["manifest"] = manifestTbl;

	// 2. log
	sol::table logTbl = lua.create_table();
	logTbl["trace"] = [modId](sol::variadic_args va) {
		std::string s;
		for (auto v : va) { if (!s.empty()) s += " "; s += v.as<std::string>(); }
		ModLogger::Instance().Trace(modId, s);
	};
	logTbl["debug"] = [modId](const std::string& msg) { ModLogger::Instance().Debug(modId, msg); };
	logTbl["info"]  = [modId](const std::string& msg) { ModLogger::Instance().Info(modId, msg); };
	logTbl["warn"]  = [modId](const std::string& msg) { ModLogger::Instance().Warn(modId, msg); };
	logTbl["error"] = [modId](const std::string& msg) { ModLogger::Instance().Error(modId, msg); };
	api["log"] = logTbl;

	// 3. config + saveConfig
	sol::table cfgTbl = config.is_object() ? JsonToLua(lua, config).as<sol::table>() : lua.create_table();
	mModConfigs[normModId] = cfgTbl;
	api["config"] = cfgTbl;
	api["saveConfig"] = [this, modId, normModId]() -> bool {
		auto it = mModConfigs.find(normModId);
		if (it == mModConfigs.end()) return false;
		nlohmann::json j = LuaToJson(it->second);
		std::string path = ModEngine::Instance().GetModConfigPath(modId);
		std::error_code ec;
		std::filesystem::create_directories(std::filesystem::path(path).parent_path(), ec);
		std::ofstream out(path, std::ios::binary | std::ios::trunc);
		if (!out) return false;
		out << j.dump(2) << "\n";
		return out.good();
	};

	// 4. i18n
	sol::table i18nDict = LoadI18nTable(modId, language);
	sol::table i18nTbl = lua.create_table();
	i18nTbl["language"] = language;
	i18nTbl["get"] = [i18nDict](const std::string& key, sol::optional<std::string> fallback) -> std::string {
		sol::optional<std::string> found = i18nDict[key];
		if (found) return *found;
		return fallback.value_or(key);
	};
	api["i18n"] = i18nTbl;

	// 5. storage (persistent per-mod JSON)
	sol::table storageTbl = lua.create_table();
	storageTbl["load"] = [this, modId]() -> sol::object {
		std::string path = ModEngine::Instance().GetModDataPath(modId);
		std::ifstream in(path, std::ios::binary);
		if (!in) return mLua->create_table();
		try
		{
			auto j = nlohmann::json::parse(in);
			return JsonToLua(*mLua, j);
		}
		catch (...)
		{
			return mLua->create_table();
		}
	};
	storageTbl["save"] = [modId](sol::object val) -> bool {
		std::string path = ModEngine::Instance().GetModDataPath(modId);
		std::error_code ec;
		std::filesystem::create_directories(std::filesystem::path(path).parent_path(), ec);
		std::ofstream out(path, std::ios::binary | std::ios::trunc);
		if (!out) return false;
		out << LuaToJson(val).dump(2) << "\n";
		return out.good();
	};
	api["storage"] = storageTbl;

	// 6. events
	sol::table eventsTbl = lua.create_table();
	eventsTbl["on"] = [this, modId](const std::string& eventName, sol::protected_function cb, sol::optional<sol::table> opts) -> uint64_t {
		auto evType = EventBus::ParseEventName(eventName);
		if (!evType)
		{
			ModLogger::Instance().Warn(modId, "Unknown event name: " + eventName);
			return 0;
		}
		EventPriority prio = EventPriority::Normal;
		if (opts && (*opts)["priority"].valid())
			prio = ParsePriority((*opts)["priority"].get<std::string>());

		int watchdog = mWatchdogLimit;
		return EventBus::Instance().Subscribe(modId, *evType, [this, modId, cb, watchdog](ModEventPayload& p) {
			sol::state& L = *mLua;
			sol::table ev = L.create_table();
			ev["type"] = EventBus::EventName(p.type);
			ev["cancelled"] = p.cancelled;
			ev["intA"] = p.intA;
			ev["intB"] = p.intB;
			ev["intC"] = p.intC;
			ev["flags"] = p.flags;
			ev["floatA"] = p.floatA;
			ev["floatB"] = p.floatB;
			ev["text"] = p.text;
			// Friendly domain aliases
			ev["col"] = p.intA;
			ev["row"] = p.intB;
			ev["damage"] = p.intA;
			ev["amount"] = p.intA;
			ev["seedType"] = p.intC;
			ev["zombieType"] = p.intB;
			ev["x"] = p.intA;
			ev["y"] = p.intB;
			ev["cancel"] = [&p, ev]() mutable {
				p.cancelled = true;
				ev["cancelled"] = true;
			};
			ev["setResult"] = [&p](int32_t res) {
				p.overrideResult = true;
				p.intResult = res;
			};

			LuaWatchdogGuard guard(L.lua_state(), watchdog);
			sol::protected_function_result r = cb(ev);
			if (!r.valid())
			{
				sol::error err = r;
				throw std::runtime_error(err.what());
			}
			// Sync mutable fields back to C++ payload
			if (ev["cancelled"].is<bool>()) p.cancelled = ev["cancelled"].get<bool>();
			if (ev["damage"].is<int32_t>() && p.type == EventType::ZombieDamaged)
				p.intA = ev["damage"].get<int32_t>();
			else if (ev["intA"].is<int32_t>())
				p.intA = ev["intA"].get<int32_t>();
			if (ev["intB"].is<int32_t>()) p.intB = ev["intB"].get<int32_t>();
			if (ev["intC"].is<int32_t>()) p.intC = ev["intC"].get<int32_t>();
			if (ev["floatA"].is<float>()) p.floatA = ev["floatA"].get<float>();
			if (ev["text"].is<std::string>()) p.text = ev["text"].get<std::string>();
		}, prio);
	};
	eventsTbl["off"] = [](uint64_t subId) { EventBus::Instance().Unsubscribe(subId); };
	api["events"] = eventsTbl;

	// 7. registry (custom plants/zombies/projectiles/fusions + mod-to-mod GetApi/ExposeApi)
	sol::table regTbl = lua.create_table();
	regTbl["exposeApi"] = [this, normModId](sol::object exported) {
		mExposedApis[normModId] = exported;
	};
	regTbl["getApi"] = [this](const std::string& targetModId) -> sol::object {
		auto it = mExposedApis.find(NormalizeModId(targetModId));
		if (it != mExposedApis.end()) return it->second;
		return sol::make_object(*mLua, sol::nil);
	};
	regTbl["isModLoaded"] = [](const std::string& targetId) -> bool {
		std::string norm = NormalizeModId(targetId);
		for (const auto& m : ModEngine::Instance().LastResolveReport().orderedLoaded)
			if (NormalizeModId(m.manifest.uniqueId) == norm) return true;
		return false;
	};
	regTbl["registerPlant"] = [modId](sol::table def) -> int32_t {
		PlantStatsRecord rec;
		rec.namespacedId = def.get_or<std::string>("id", "custom_plant");
		rec.displayName = def.get_or<std::string>("name", rec.namespacedId);
		rec.description = def.get_or<std::string>("description", "");
		rec.flavorText = def.get_or<std::string>("flavor", "");
		rec.cost = def.get_or<int32_t>("cost", 100);
		rec.refreshTime = def.get_or<int32_t>("refreshTime", 750);
		rec.maxHealth = def.get_or<int32_t>("health", 300);
		rec.launchRate = def.get_or<int32_t>("launchRate", 150);
		rec.subClass = def.get_or<int32_t>("subClass", 1);
		rec.isNocturnal = def.get_or<bool>("isNocturnal", false);
		rec.isAquatic = def.get_or<bool>("isAquatic", false);
		rec.packetIconPath = def.get_or<std::string>("packetIcon", "");
		if (def["spriteSheet"].is<sol::table>())
		{
			sol::table ss = def["spriteSheet"];
			rec.spriteSheet.imagePath = ss.get_or<std::string>("image", "");
			rec.spriteSheet.frameWidth = ss.get_or<int>("frameWidth", 80);
			rec.spriteSheet.frameHeight = ss.get_or<int>("frameHeight", 80);
		}
		return ModRegistry::Instance().RegisterCustomPlant(modId, std::move(rec));
	};
	regTbl["registerZombie"] = [modId](sol::table def) -> int32_t {
		ZombieStatsRecord rec;
		rec.namespacedId = def.get_or<std::string>("id", "custom_zombie");
		rec.displayName = def.get_or<std::string>("name", rec.namespacedId);
		rec.description = def.get_or<std::string>("description", "");
		rec.bodyHealth = def.get_or<int32_t>("health", 270);
		rec.helmHealth = def.get_or<int32_t>("helmHealth", 0);
		rec.shieldHealth = def.get_or<int32_t>("shieldHealth", 0);
		rec.speedMultiplier = def.get_or<float>("speedMultiplier", 1.0f);
		rec.pickWeight = def.get_or<int32_t>("pickWeight", 1000);
		rec.startingLevel = def.get_or<int32_t>("startingLevel", 1);
		return ModRegistry::Instance().RegisterCustomZombie(modId, std::move(rec));
	};
	regTbl["registerFusion"] = [modId](sol::table def) -> bool {
		auto& reg = ModRegistry::Instance();
		FusionRecipe r;
		r.id = ModRegistry::MakeNamespacedId(modId, def.get_or<std::string>("id", "fusion"));
		r.ownerModId = modId;
		r.baseSeed = reg.ResolveSeedId(def.get_or<std::string>("base", ""));
		r.catalystSeed = reg.ResolveSeedId(def.get_or<std::string>("catalyst", ""));
		r.resultSeed = reg.ResolveSeedId(def.get_or<std::string>("result", ""));
		r.extraSunCost = def.get_or<int32_t>("extraSunCost", 0);
		if (r.baseSeed < 0 || r.catalystSeed < 0 || r.resultSeed < 0) return false;
		reg.RegisterFusion(std::move(r));
		return true;
	};
	regTbl["resolveSeed"] = [](const std::string& name) { return ModRegistry::Instance().ResolveSeedId(name); };
	regTbl["resolveZombie"] = [](const std::string& name) { return ModRegistry::Instance().ResolveZombieId(name); };
	api["registry"] = regTbl;

	// 8. status effects & entity mod data
	sol::table statusTbl = lua.create_table();
	statusTbl["apply"] = [modId](int kind, uint32_t entityId, const std::string& effectId, int32_t duration, sol::optional<int32_t> stacks) {
		return StatusEffectEngine::Instance().Apply(
			EntityKey{static_cast<EntityKind>(kind), entityId}, effectId, duration, stacks.value_or(1), modId);
	};
	statusTbl["remove"] = [](int kind, uint32_t entityId, const std::string& effectId) {
		StatusEffectEngine::Instance().Remove(EntityKey{static_cast<EntityKind>(kind), entityId}, effectId);
	};
	statusTbl["has"] = [](int kind, uint32_t entityId, const std::string& effectId) {
		return StatusEffectEngine::Instance().HasEffect(EntityKey{static_cast<EntityKind>(kind), entityId}, effectId);
	};
	api["status"] = statusTbl;

	sol::table dataTbl = lua.create_table();
	dataTbl["set"] = [](int kind, uint32_t entityId, const std::string& field, sol::object val) {
		EntityModDataStore::Instance().Set(EntityKey{static_cast<EntityKind>(kind), entityId}, field, LuaToJson(val));
	};
	dataTbl["get"] = [this](int kind, uint32_t entityId, const std::string& field) -> sol::object {
		return JsonToLua(*mLua, EntityModDataStore::Instance().Get(EntityKey{static_cast<EntityKind>(kind), entityId}, field));
	};
	api["data"] = dataTbl;

	// 9. console
	sol::table consoleTbl = lua.create_table();
	consoleTbl["registerCommand"] = [this, modId](const std::string& name, const std::string& help, sol::protected_function fn) {
		int watchdog = mWatchdogLimit;
		ModConsole::Instance().RegisterCommand(modId, name, help, [this, fn, watchdog](const std::vector<std::string>& args) -> std::string {
			sol::table argTbl = mLua->create_table(static_cast<int>(args.size()), 0);
			for (size_t i = 0; i < args.size(); ++i) argTbl[i + 1] = args[i];
			LuaWatchdogGuard guard(mLua->lua_state(), watchdog);
			sol::protected_function_result r = fn(argTbl);
			if (!r.valid())
			{
				sol::error err = r;
				throw std::runtime_error(err.what());
			}
			if (r.get_type() == sol::type::string) return r.get<std::string>();
			return {};
		});
	};
	consoleTbl["exec"] = [](const std::string& cmd) { return ModConsole::Instance().Execute(cmd); };
	api["console"] = consoleTbl;

	// 10. live board / audio / draw bindings (safe no-op if headless)
	sol::table boardTbl = lua.create_table();
	boardTbl["getState"] = [this]() -> sol::table {
		sol::table t = mLua->create_table();
		auto* b = GetActiveGameBridge();
		LiveBoardState s = b ? b->GetBoardState() : LiveBoardState{};
		t["active"] = s.active;
		t["level"] = s.level;
		t["sun"] = s.sun;
		t["wave"] = s.currentWave;
		t["totalWaves"] = s.totalWaves;
		t["stage"] = s.stageName;
		t["paused"] = s.paused;
		t["speed"] = s.speedMultiplier;
		return t;
	};
	boardTbl["addSun"] = [](int32_t delta) { return gGameBridge ? gGameBridge->AddSun(delta) : false; };
	boardTbl["setSun"] = [](int32_t val) { return gGameBridge ? gGameBridge->SetSun(val) : false; };
	boardTbl["setSpeed"] = [](float mult) { return gGameBridge ? gGameBridge->SetGameSpeed(mult) : false; };
	boardTbl["setViewportMode"] = [](int32_t mode) { if (gGameBridge) gGameBridge->SetViewportMode(mode); };
	boardTbl["displayAdvice"] = [](const std::string& txt) { if (gGameBridge) gGameBridge->DisplayAdvice(txt); };
	boardTbl["shake"] = [](int32_t x, int32_t y) { if (gGameBridge) gGameBridge->ShakeBoard(x, y); };
	boardTbl["collectAll"] = [](sol::optional<int32_t> minAge) {
		return gGameBridge ? gGameBridge->CollectAllCoinsAndSun(minAge.value_or(0)) : 0;
	};
	boardTbl["spawnPlant"] = [](const std::string& seedName, int32_t col, int32_t row) -> uint32_t {
		int32_t id = ModRegistry::Instance().ResolveSeedId(seedName);
		return (gGameBridge && id >= 0) ? gGameBridge->SpawnPlant(id, col, row) : 0u;
	};
	boardTbl["spawnZombie"] = [](const std::string& zombieName, int32_t row) -> uint32_t {
		int32_t id = ModRegistry::Instance().ResolveZombieId(zombieName);
		return (gGameBridge && id >= 0) ? gGameBridge->SpawnZombie(id, row) : 0u;
	};
	boardTbl["damageZombie"] = [](uint32_t zombieId, int32_t dmg, sol::optional<uint32_t> flags) {
		return gGameBridge ? gGameBridge->DamageZombie(zombieId, dmg, flags.value_or(0u)) : false;
	};
	boardTbl["getPlants"] = [this]() -> sol::table {
		sol::table out = mLua->create_table();
		if (!gGameBridge) return out;
		int idx = 1;
		for (const auto& p : gGameBridge->GetPlants())
		{
			sol::table t = mLua->create_table();
			t["id"] = p.id; t["seedType"] = p.seedType; t["col"] = p.col; t["row"] = p.row;
			t["x"] = p.x; t["y"] = p.y; t["health"] = p.health; t["maxHealth"] = p.maxHealth;
			t["asleep"] = p.asleep;
			out[idx++] = t;
		}
		return out;
	};
	boardTbl["getZombies"] = [this]() -> sol::table {
		sol::table out = mLua->create_table();
		if (!gGameBridge) return out;
		int idx = 1;
		for (const auto& z : gGameBridge->GetZombies())
		{
			sol::table t = mLua->create_table();
			t["id"] = z.id; t["zombieType"] = z.zombieType; t["row"] = z.row;
			t["x"] = z.x; t["y"] = z.y; t["health"] = z.bodyHealth; t["maxHealth"] = z.bodyMaxHealth;
			t["helmHealth"] = z.helmHealth; t["shieldHealth"] = z.shieldHealth;
			t["chilled"] = z.chilled; t["frozen"] = z.frozen; t["mindControlled"] = z.mindControlled;
			out[idx++] = t;
		}
		return out;
	};
	boardTbl["getZombiesInRow"] = [this](int32_t row) -> sol::table {
		sol::table out = mLua->create_table();
		if (!gGameBridge) return out;
		int idx = 1;
		for (const auto& z : gGameBridge->GetZombiesInRow(row))
		{
			sol::table t = mLua->create_table();
			t["id"] = z.id; t["zombieType"] = z.zombieType; t["row"] = z.row;
			t["x"] = z.x; t["y"] = z.y; t["health"] = z.bodyHealth; t["maxHealth"] = z.bodyMaxHealth;
			t["helmHealth"] = z.helmHealth; t["shieldHealth"] = z.shieldHealth;
			out[idx++] = t;
		}
		return out;
	};
	api["board"] = boardTbl;

	sol::table drawTbl = lua.create_table();
	drawTbl["fillRect"] = [](int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) {
		if (gGameBridge) gGameBridge->DrawFillRect(x, y, w, h, rgba);
	};
	drawTbl["rect"] = [](int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) {
		if (gGameBridge) gGameBridge->DrawRect(x, y, w, h, rgba);
	};
	drawTbl["line"] = [](int32_t x1, int32_t y1, int32_t x2, int32_t y2, uint32_t rgba) {
		if (gGameBridge) gGameBridge->DrawLine(x1, y1, x2, y2, rgba);
	};
	drawTbl["text"] = [](const std::string& txt, int32_t x, int32_t y, uint32_t rgba) {
		if (gGameBridge) gGameBridge->DrawText(txt, x, y, rgba);
	};
	drawTbl["healthBar"] = [](int32_t x, int32_t y, int32_t w, int32_t h, float ratio, uint32_t fg, uint32_t bg) {
		if (gGameBridge) gGameBridge->DrawHealthBar(x, y, w, h, ratio, fg, bg);
	};
	api["draw"] = drawTbl;

	sol::table audioTbl = lua.create_table();
	audioTbl["playSound"] = [](const std::string& id) { return gGameBridge ? gGameBridge->PlaySound(id) : false; };
	audioTbl["playMusic"] = [](const std::string& id) { return gGameBridge ? gGameBridge->PlayCustomMusic(id) : false; };
	api["audio"] = audioTbl;

	return api;
}

bool LuaRuntime::LoadModScript(const ModEntry& mod, const nlohmann::json& config, const std::string& language)
{
	if (!mInitialized) Initialize();

	std::string entryPath = mod.manifest.entryLua;
	if (entryPath.empty())
	{
		// Auto-detect main.lua if present
		std::vector<uint8_t> probe;
		if (ModVfs::Instance().ReadModLocalFile(mod.manifest.uniqueId, "main.lua", probe))
			entryPath = "main.lua";
		else
			return true; // pure content pack / asset pack without Lua script
	}

	std::vector<uint8_t> bytes;
	if (!ModVfs::Instance().ReadModLocalFile(mod.manifest.uniqueId, entryPath, bytes))
	{
		ModLogger::Instance().Error(mod.manifest.uniqueId, "EntryLua not found: " + entryPath);
		return false;
	}

	sol::state& lua = *mLua;
	std::string normId = NormalizeModId(mod.manifest.uniqueId);

	sol::environment env(lua, sol::create, lua.globals());
	sol::table modApi = BuildModApiObject(mod, config, language);
	env["mod"] = modApi;
	env["require"] = [this, id = mod.manifest.uniqueId, normId](const std::string& modName) -> sol::object {
		auto it = mModEnvs.find(normId);
		if (it == mModEnvs.end()) return sol::make_object(*mLua, sol::nil);
		return LoadModModule(id, it->second, modName);
	};
	mModEnvs[normId] = env;

	std::string src(bytes.begin(), bytes.end());
	ModEngine::Instance().SetActiveExecutingMod(mod.manifest.uniqueId);
	LuaWatchdogGuard guard(lua.lua_state(), mWatchdogLimit);

	sol::load_result chunk = lua.load(src, "@" + mod.manifest.uniqueId + "/" + entryPath);
	if (!chunk.valid())
	{
		sol::error err = chunk;
		ModLogger::Instance().Error(mod.manifest.uniqueId, std::string("Lua syntax error: ") + err.what());
		ModEngine::Instance().SetActiveExecutingMod("");
		return false;
	}

	sol::protected_function fn = chunk;
	env.set_on(fn);
	sol::protected_function_result res = fn(modApi);
	ModEngine::Instance().SetActiveExecutingMod("");

	if (!res.valid())
	{
		sol::error err = res;
		ModLogger::Instance().Error(mod.manifest.uniqueId, std::string("Lua runtime error: ") + err.what());
		return false;
	}

	ModLogger::Instance().Info("LuaVM", "Loaded script '" + entryPath + "' for " + mod.manifest.uniqueId);
	return true;
}

bool LuaRuntime::ReloadAll(const std::vector<ModEntry>& mods, const std::string& language)
{
	ModLogger::Instance().Info("LuaVM", "Hot-reloading all Lua mods...");
	Initialize();

	bool allOk = true;
	for (const auto& mod : mods)
	{
		nlohmann::json cfg = nlohmann::json::object();
		std::ifstream in(ModEngine::Instance().GetModConfigPath(mod.manifest.uniqueId), std::ios::binary);
		if (in)
		{
			try { cfg = nlohmann::json::parse(in); } catch (...) {}
		}
		if (!LoadModScript(mod, cfg, language))
			allOk = false;
	}

	ModEventPayload ev{};
	ev.type = EventType::ModsReloaded;
	EventBus::Instance().Dispatch(ev);
	return allOk;
}

void LuaRuntime::NotifyConfigChanged(const std::string& modId, const nlohmann::json& newConfig)
{
	if (!mInitialized) return;
	std::string normId = NormalizeModId(modId);
	if (auto it = mModConfigs.find(normId); it != mModConfigs.end() && newConfig.is_object())
	{
		for (auto& [k, v] : newConfig.items())
			it->second[k] = JsonToLua(*mLua, v);
	}
	ModEventPayload ev{};
	ev.type = EventType::ConfigChanged;
	ev.text = modId;
	EventBus::Instance().Dispatch(ev);
}

sol::object LuaRuntime::GetExposedApi(const std::string& modId) const
{
	auto it = mExposedApis.find(NormalizeModId(modId));
	if (it != mExposedApis.end()) return it->second;
	return sol::nil;
}

} // namespace PvzMod
