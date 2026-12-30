/*
 * PvZ-SMAPI (LawnLoader) — Interactive Command Console Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModConsole.h"
#include "ModEngine.h"
#include "ModLogger.h"

#include <algorithm>
#include <cctype>
#include <format>

namespace PvzMod
{

static std::string LowerCmd(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
		out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	return out;
}

ModConsole& ModConsole::Instance()
{
	static ModConsole sInstance;
	return sInstance;
}

ModConsole::ModConsole()
{
	RegisterBuiltins();
}

void ModConsole::RegisterBuiltins()
{
	RegisterCommand("SMAPI", "help", "List all available commands", [this](const std::vector<std::string>&) {
		auto list = ListCommands();
		std::string out = "Available commands (" + std::to_string(list.size()) + "):";
		for (const auto& [name, help] : list)
			out += "\n  " + name + " - " + help;
		return out;
	});

	RegisterCommand("SMAPI", "list_mods", "Show loaded and skipped mods", [](const std::vector<std::string>&) {
		const auto& rep = ModEngine::Instance().LastResolveReport();
		std::string out = "Loaded mods (" + std::to_string(rep.orderedLoaded.size()) + "):";
		for (const auto& m : rep.orderedLoaded)
			out += "\n  [OK] " + m.manifest.name + " v" + m.manifest.version.ToString() + " (" + m.manifest.uniqueId + ")";
		if (!rep.skipped.empty())
		{
			out += "\nSkipped (" + std::to_string(rep.skipped.size()) + "):";
			for (const auto& m : rep.skipped)
				out += "\n  [SKIP] " + m.manifest.uniqueId + " - " + m.statusReason;
		}
		return out;
	});

	RegisterCommand("SMAPI", "clear", "Clear live log ring buffer", [](const std::vector<std::string>&) {
		ModLogger::Instance().ClearRing();
		return std::string("Console cleared.");
	});

	RegisterCommand("SMAPI", "sun", "Usage: sun <amount> — set/add sun on board", [this](const std::vector<std::string>& args) {
		if (args.empty()) return std::string("Usage: sun <amount>");
		if (!mSetSun) return std::string("No active game board.");
		try { return mSetSun(std::stoi(args[0])); }
		catch (...) { return std::string("Invalid number: " + args[0]); }
	});

	RegisterCommand("SMAPI", "spawn", "Usage: spawn <zombie_id> [row] — spawn a zombie", [this](const std::vector<std::string>& args) {
		if (args.empty()) return std::string("Usage: spawn <zombie_id> [row 0-5]");
		if (!mSpawnZombie) return std::string("No active game board.");
		int row = -1;
		if (args.size() >= 2)
		{
			try { row = std::stoi(args[1]); } catch (...) { row = -1; }
		}
		return mSpawnZombie(args[0], row);
	});

	RegisterCommand("SMAPI", "plant", "Usage: plant <seed_id> <col> <row> — plant a seed", [this](const std::vector<std::string>& args) {
		if (args.size() < 3) return std::string("Usage: plant <seed_id> <col 0-8> <row 0-5>");
		if (!mPlantSeed) return std::string("No active game board.");
		try { return mPlantSeed(args[0], std::stoi(args[1]), std::stoi(args[2])); }
		catch (...) { return std::string("Invalid col/row coordinates."); }
	});

	RegisterCommand("SMAPI", "speed", "Usage: speed <0.25..5.0> — set game speed multiplier", [this](const std::vector<std::string>& args) {
		if (args.empty()) return std::string("Usage: speed <multiplier>");
		if (!mSetSpeed) return std::string("Speed controller unavailable.");
		try { return mSetSpeed(std::stof(args[0])); }
		catch (...) { return std::string("Invalid speed multiplier: " + args[0]); }
	});

	RegisterCommand("SMAPI", "killall", "Eliminate all enemy zombies on board", [this](const std::vector<std::string>&) {
		return mKillAll ? mKillAll() : std::string("No active game board.");
	});

	RegisterCommand("SMAPI", "win", "Win the current level immediately", [this](const std::vector<std::string>&) {
		return mWinLevel ? mWinLevel() : std::string("No active game board.");
	});

	RegisterCommand("SMAPI", "reload", "Hot-reload Lua mods and config files", [this](const std::vector<std::string>&) {
		return mReloadMods ? mReloadMods() : std::string("Lua runtime not initialized.");
	});
}

void ModConsole::SetBuiltinGameCallbacks(
	std::function<std::string(int)> setSunFn,
	std::function<std::string(const std::string&, int)> spawnZombieFn,
	std::function<std::string(const std::string&, int, int)> plantSeedFn,
	std::function<std::string(float)> setSpeedFn,
	std::function<std::string()> killAllFn,
	std::function<std::string()> winLevelFn,
	std::function<std::string()> reloadModsFn)
{
	std::scoped_lock lock(mMutex);
	mSetSun = std::move(setSunFn);
	mSpawnZombie = std::move(spawnZombieFn);
	mPlantSeed = std::move(plantSeedFn);
	mSetSpeed = std::move(setSpeedFn);
	mKillAll = std::move(killAllFn);
	mWinLevel = std::move(winLevelFn);
	mReloadMods = std::move(reloadModsFn);
}

void ModConsole::ClearCustomCommands()
{
	std::scoped_lock lock(mMutex);
	std::erase_if(mCommands, [](const auto& kv) { return kv.second.ownerModId != "SMAPI"; });
}

void ModConsole::UnregisterModCommands(const std::string& modId)
{
	std::scoped_lock lock(mMutex);
	std::erase_if(mCommands, [&](const auto& kv) { return kv.second.ownerModId == modId; });
}

void ModConsole::RegisterCommand(const std::string& ownerModId, const std::string& name, const std::string& help,
	std::function<std::string(const std::vector<std::string>& args)> handler)
{
	std::string key = LowerCmd(name);
	if (key.empty()) return;
	std::scoped_lock lock(mMutex);
	mCommands[key] = ConsoleCommand{key, ownerModId, help, std::move(handler)};
}

std::vector<std::string> ModConsole::Tokenize(std::string_view line)
{
	std::vector<std::string> tokens;
	std::string cur;
	bool inQuote = false;
	for (size_t i = 0; i < line.size(); ++i)
	{
		char c = line[i];
		if (c == '"')
		{
			inQuote = !inQuote;
		}
		else if (!inQuote && std::isspace(static_cast<unsigned char>(c)))
		{
			if (!cur.empty())
			{
				tokens.push_back(std::move(cur));
				cur.clear();
			}
		}
		else
		{
			cur.push_back(c);
		}
	}
	if (!cur.empty())
		tokens.push_back(std::move(cur));
	return tokens;
}

std::string ModConsole::Execute(std::string_view commandLine)
{
	auto tokens = Tokenize(commandLine);
	if (tokens.empty()) return {};

	std::string cmdName = LowerCmd(tokens[0]);
	std::vector<std::string> args(tokens.begin() + 1, tokens.end());

	std::function<std::string(const std::vector<std::string>&)> fn;
	std::string owner;
	{
		std::scoped_lock lock(mMutex);
		auto it = mCommands.find(cmdName);
		if (it == mCommands.end())
		{
			std::string msg = "Unknown command '" + cmdName + "'. Type 'help' for list.";
			ModLogger::Instance().Warn("Console", msg);
			return msg;
		}
		fn = it->second.handler;
		owner = it->second.ownerModId;
	}

	ModLogger::Instance().Info("Console", "> " + std::string(commandLine));
	try
	{
		std::string res = fn ? fn(args) : std::string{};
		if (!res.empty())
			ModLogger::Instance().Info(owner, res);
		return res;
	}
	catch (const std::exception& ex)
	{
		std::string err = std::string("Command failed: ") + ex.what();
		ModLogger::Instance().Error(owner, err);
		return err;
	}
}

std::vector<std::pair<std::string, std::string>> ModConsole::ListCommands() const
{
	std::scoped_lock lock(mMutex);
	std::vector<std::pair<std::string, std::string>> out;
	out.reserve(mCommands.size());
	for (const auto& [k, v] : mCommands)
		out.emplace_back(k, v.help);
	std::sort(out.begin(), out.end());
	return out;
}

} // namespace PvzMod
