/*
 * PvZ-SMAPI (LawnLoader) — Android JNI Bridge for In-Game Floating Console & GMCM Overlay
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifdef __ANDROID__

#include <jni.h>
#include <nlohmann/json.hpp>
#include <string>

#include "LuaRuntime.h"
#include "ModConsole.h"
#include "ModEngine.h"
#include "ModGameBridge.h"
#include "ModLogger.h"

namespace PvzMod
{
void EnqueueConsoleCommandFromThread(const std::string& cmd);
float GetGameSpeedMultiplier() noexcept;
}

extern "C" {

JNIEXPORT jstring JNICALL
Java_io_github_wszqkzqk_pvzportable_game_PvzModBridge_nativeExecuteCommand(
	JNIEnv* env, jclass, jstring jCmd)
{
	if (!jCmd) return env->NewStringUTF("");
	const char* chars = env->GetStringUTFChars(jCmd, nullptr);
	std::string cmd = chars ? chars : "";
	if (chars) env->ReleaseStringUTFChars(jCmd, chars);

	// Queue onto game main thread so Board/Lua mutations are 100% thread-safe
	PvzMod::EnqueueConsoleCommandFromThread(cmd);
	return env->NewStringUTF("Queued");
}

JNIEXPORT jstring JNICALL
Java_io_github_wszqkzqk_pvzportable_game_PvzModBridge_nativeGetRecentLogsJson(
	JNIEnv* env, jclass, jlong afterSeq)
{
	auto entries = PvzMod::ModLogger::Instance().GetEntriesSince(static_cast<uint64_t>(afterSeq));
	nlohmann::json arr = nlohmann::json::array();
	for (const auto& e : entries)
	{
		arr.push_back({
			{"seq", e.seq},
			{"ts", e.timestampMs},
			{"level", static_cast<int>(e.level)},
			{"levelName", PvzMod::ModLogger::LevelName(e.level)},
			{"source", e.source},
			{"message", e.message}
		});
	}
	std::string s = arr.dump();
	return env->NewStringUTF(s.c_str());
}

JNIEXPORT jstring JNICALL
Java_io_github_wszqkzqk_pvzportable_game_PvzModBridge_nativeGetStatusJson(
	JNIEnv* env, jclass)
{
	const auto& rep = PvzMod::ModEngine::Instance().LastResolveReport();
	auto stateName = [](PvzMod::ModState s) -> const char* {
		switch (s)
		{
		case PvzMod::ModState::Loaded: return "Loaded";
		case PvzMod::ModState::Disabled: return "Disabled";
		case PvzMod::ModState::FailedManifest: return "FailedManifest";
		case PvzMod::ModState::FailedApiVersion: return "FailedApiVersion";
		case PvzMod::ModState::FailedDependency: return "FailedDependency";
		case PvzMod::ModState::FailedConflict: return "FailedConflict";
		case PvzMod::ModState::FailedCyclic: return "FailedCyclic";
		case PvzMod::ModState::FailedRuntime: return "FailedRuntime";
		case PvzMod::ModState::SuspendedByCircuitBreaker: return "Suspended";
		default: return "Discovered";
		}
	};
	nlohmann::json mods = nlohmann::json::array();
	for (const auto& m : rep.orderedLoaded)
	{
		mods.push_back({
			{"id", m.manifest.uniqueId},
			{"name", m.manifest.name.empty() ? m.manifest.uniqueId : m.manifest.name},
			{"version", m.manifest.version.ToString()},
			{"author", m.manifest.author},
			{"state", static_cast<int>(m.state)},
			{"stateName", stateName(m.state)},
			{"reason", m.statusReason}
		});
	}
	nlohmann::json skipped = nlohmann::json::array();
	for (const auto& m : rep.skipped)
	{
		skipped.push_back({
			{"id", m.manifest.uniqueId},
			{"name", m.manifest.name.empty() ? m.manifest.uniqueId : m.manifest.name},
			{"version", m.manifest.version.ToString()},
			{"state", static_cast<int>(m.state)},
			{"stateName", stateName(m.state)},
			{"reason", m.statusReason}
		});
	}
	auto* bridge = PvzMod::GetActiveGameBridge();
	PvzMod::LiveBoardState bs = bridge ? bridge->GetBoardState() : PvzMod::LiveBoardState{};
	nlohmann::json doc{
		{"apiVersion", PvzMod::kModApiVersion},
		{"profileId", PvzMod::ModEngine::Instance().Options().profileId},
		{"loadedCount", rep.orderedLoaded.size()},
		{"skippedCount", rep.skipped.size()},
		{"speed", PvzMod::GetGameSpeedMultiplier()},
		{"boardActive", bs.active},
		{"sun", bs.sun},
		{"wave", bs.currentWave},
		{"totalWaves", bs.totalWaves},
		{"mods", mods},
		{"skippedMods", skipped}
	};
	std::string s = doc.dump();
	return env->NewStringUTF(s.c_str());
}

JNIEXPORT void JNICALL
Java_io_github_wszqkzqk_pvzportable_game_PvzModBridge_nativeNotifyConfigUpdated(
	JNIEnv* env, jclass, jstring jModId, jstring jConfigJson)
{
	if (!jModId || !jConfigJson) return;
	const char* idC = env->GetStringUTFChars(jModId, nullptr);
	const char* cfgC = env->GetStringUTFChars(jConfigJson, nullptr);
	std::string modId = idC ? idC : "";
	std::string cfgStr = cfgC ? cfgC : "{}";
	if (idC) env->ReleaseStringUTFChars(jModId, idC);
	if (cfgC) env->ReleaseStringUTFChars(jConfigJson, cfgC);

	try
	{
		auto j = nlohmann::json::parse(cfgStr);
		PvzMod::LuaRuntime::Instance().NotifyConfigChanged(modId, j);
	}
	catch (...) {}
}

} // extern "C"

#endif // __ANDROID__
