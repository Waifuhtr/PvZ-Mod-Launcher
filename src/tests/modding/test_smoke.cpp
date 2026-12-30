#include <gtest/gtest.h>
#include <nlohmann/json.hpp>
#include <sol/sol.hpp>
#include "Modding/ModHooks.h"

TEST(ModdingSmokeTest, ApiVersionAndEnabledFlag)
{
	EXPECT_TRUE(PvzMod::IsModdingEnabled());
	EXPECT_STREQ(PvzMod::kModApiVersion, "1.0.0");
}

TEST(ModdingSmokeTest, JsonAndLuaRuntimeWork)
{
	auto doc = nlohmann::json::parse(R"({"UniqueID":"test.mod","Version":"1.0.0"})");
	EXPECT_EQ(doc["UniqueID"], "test.mod");

	sol::state lua;
	lua.open_libraries(sol::lib::base, sol::lib::math, sol::lib::string, sol::lib::table);
	int result = lua.script("return 20 + 22");
	EXPECT_EQ(result, 42);
}
