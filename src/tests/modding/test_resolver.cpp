#include <gtest/gtest.h>
#include "Modding/ModResolver.h"

using namespace PvzMod;

namespace
{
ModEntry MakeMod(const std::string& id, const std::string& ver,
	std::vector<DependencySpec> deps = {},
	std::vector<ConflictSpec> conflicts = {},
	std::optional<SemVer> minApi = std::nullopt)
{
	ModEntry e;
	e.manifest.uniqueId = id;
	e.manifest.name = id;
	e.manifest.version = *SemVer::Parse(ver);
	e.manifest.dependencies = std::move(deps);
	e.manifest.conflicts = std::move(conflicts);
	e.manifest.minimumApiVersion = minApi;
	e.enabled = true;
	return e;
}
} // namespace

TEST(ModResolverTest, TopologicalOrderRespectsDependencies)
{
	auto core = MakeMod("builtin.core", "1.2.0");
	auto fusion = MakeMod("author.fusion", "1.0.0", {{"builtin.core", SemVer::Parse("1.0.0"), true}});
	auto pack = MakeMod("author.pack", "1.0.0", {{"author.fusion", std::nullopt, true}});

	auto report = ModResolver::Resolve({pack, fusion, core}, *SemVer::Parse("1.0.0"));
	ASSERT_EQ(report.orderedLoaded.size(), 3u);
	EXPECT_EQ(report.orderedLoaded[0].manifest.uniqueId, "builtin.core");
	EXPECT_EQ(report.orderedLoaded[1].manifest.uniqueId, "author.fusion");
	EXPECT_EQ(report.orderedLoaded[2].manifest.uniqueId, "author.pack");
	EXPECT_TRUE(report.errors.empty());
}

TEST(ModResolverTest, DetectsCircularDependency)
{
	auto a = MakeMod("mod.a", "1.0.0", {{"mod.b", std::nullopt, true}});
	auto b = MakeMod("mod.b", "1.0.0", {{"mod.a", std::nullopt, true}});

	auto report = ModResolver::Resolve({a, b}, *SemVer::Parse("1.0.0"));
	EXPECT_TRUE(report.orderedLoaded.empty());
	EXPECT_EQ(report.skipped.size(), 2u);
	EXPECT_EQ(report.skipped[0].state, ModState::FailedCyclic);
}

TEST(ModResolverTest, RejectsIncompatibleSemVerAndApiVersion)
{
	auto core = MakeMod("builtin.core", "1.0.0");
	auto needsNewer = MakeMod("author.new", "1.0.0", {{"builtin.core", SemVer::Parse("2.0.0"), true}});
	auto futureApi = MakeMod("author.future", "1.0.0", {}, {}, SemVer::Parse("2.5.0"));

	auto report = ModResolver::Resolve({core, needsNewer, futureApi}, *SemVer::Parse("1.0.0"));
	ASSERT_EQ(report.orderedLoaded.size(), 1u);
	EXPECT_EQ(report.orderedLoaded[0].manifest.uniqueId, "builtin.core");
	EXPECT_EQ(report.skipped.size(), 2u);
}

TEST(ModResolverTest, DetectsExplicitConflictUsingUserLoadOrder)
{
	auto modA = MakeMod("author.a", "1.0.0", {}, {{"author.b", "Incompatible overhaul"}});
	auto modB = MakeMod("author.b", "1.0.0");

	auto report = ModResolver::Resolve({modB, modA}, *SemVer::Parse("1.0.0"), {"author.a", "author.b"});
	ASSERT_EQ(report.orderedLoaded.size(), 1u);
	EXPECT_EQ(report.orderedLoaded[0].manifest.uniqueId, "author.a");
	ASSERT_EQ(report.skipped.size(), 1u);
	EXPECT_EQ(report.skipped[0].state, ModState::FailedConflict);
}
