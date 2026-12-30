#include <gtest/gtest.h>
#include "Modding/EventBus.h"
#include "Modding/LuaRuntime.h"
#include "Modding/ModConsole.h"
#include "Modding/ModRegistry.h"
#include "Modding/ModVfs.h"

#include <filesystem>
#include <fstream>

using namespace PvzMod;
namespace fs = std::filesystem;

namespace
{
ModEntry WriteTempLuaMod(const fs::path& dir, const std::string& id, const std::string& code)
{
	fs::create_directories(dir);
	std::ofstream(dir / "main.lua") << code;
	ModEntry m;
	m.manifest.uniqueId = id;
	m.manifest.name = id;
	m.manifest.version = {1, 0, 0, ""};
	m.manifest.entryLua = "main.lua";
	m.rootPath = dir.string();
	ModVfs::Instance().MountDirectory(id, dir.string());
	return m;
}
} // namespace

TEST(LuaSandboxTest, BlocksUnsafeGlobalsAndRunsWatchdogOnInfiniteLoop)
{
	fs::path tmp = fs::temp_directory_path() / "pvz_lua_sandbox";
	fs::remove_all(tmp);
	ModVfs::Instance().Clear();
	LuaRuntime::Instance().Initialize();
	LuaRuntime::Instance().SetWatchdogLimit(50000);

	auto safeMod = WriteTempLuaMod(tmp / "safe", "test.safe", R"(
		local mod = ...
		assert(os == nil, "os must be nil")
		assert(io == nil, "io must be nil")
		assert(dofile == nil, "dofile must be nil")
		assert(package == nil, "package must be nil")
		mod.registry.exposeApi({ ping = function(x) return x * 2 end })
	)");
	ASSERT_TRUE(LuaRuntime::Instance().LoadModScript(safeMod, {}, "tr"));

	auto consumerMod = WriteTempLuaMod(tmp / "consumer", "test.consumer", R"(
		local mod = ...
		local api = mod.registry.getApi("test.safe")
		assert(api ~= nil and api.ping(21) == 42, "mod-to-mod GetApi failed")
		mod.console.registerCommand("double", "Double a number", function(args)
			return tostring(api.ping(tonumber(args[1]) or 0))
		end)
	)");
	ASSERT_TRUE(LuaRuntime::Instance().LoadModScript(consumerMod, {}, "tr"));
	EXPECT_EQ(ModConsole::Instance().Execute("double 15"), "30");

	// Infinite loop mod must be aborted cleanly by CPU watchdog
	auto loopMod = WriteTempLuaMod(tmp / "loop", "test.loop", R"(
		while true do end
	)");
	EXPECT_FALSE(LuaRuntime::Instance().LoadModScript(loopMod, {}, "tr"));

	LuaRuntime::Instance().Shutdown();
	ModVfs::Instance().Clear();
	fs::remove_all(tmp);
}

TEST(LuaSandboxTest, CircuitBreakerSuspendsRepeatedlyCrashingEventListener)
{
	fs::path tmp = fs::temp_directory_path() / "pvz_lua_breaker";
	fs::remove_all(tmp);
	ModVfs::Instance().Clear();
	LuaRuntime::Instance().Initialize();

	auto badMod = WriteTempLuaMod(tmp / "bad", "test.bad", R"(
		local mod = ...
		mod.events.on("ZombieDamaged", function(e)
			error("intentional mod bug")
		end, { priority = "High" })
	)");
	auto goodMod = WriteTempLuaMod(tmp / "good", "test.good", R"(
		local mod = ...
		mod.events.on("ZombieDamaged", function(e)
			e.damage = e.damage + 10
		end, { priority = "Low" })
	)");

	ASSERT_TRUE(LuaRuntime::Instance().LoadModScript(badMod, {}, "tr"));
	ASSERT_TRUE(LuaRuntime::Instance().LoadModScript(goodMod, {}, "tr"));

	// Fire 12 times: badMod fails 10 times then circuit breaker suspends it; goodMod keeps working every time
	for (int i = 0; i < 12; ++i)
	{
		ModEventPayload ev{};
		ev.type = EventType::ZombieDamaged;
		ev.intA = 20;
		EventBus::Instance().Dispatch(ev);
		EXPECT_EQ(ev.intA, 30);
	}

	LuaRuntime::Instance().Shutdown();
	ModVfs::Instance().Clear();
	fs::remove_all(tmp);
}
