/*
 * PvZ-SMAPI (LawnLoader) — ModTypes & Dependency/Load-Order Resolver
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModResolver.h"

#include <algorithm>
#include <cctype>
#include <fstream>
#include <queue>
#include <unordered_map>
#include <unordered_set>

namespace PvzMod
{

std::string NormalizeModId(std::string_view id)
{
	std::string out;
	out.reserve(id.size());
	for (char c : id)
		out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	return out;
}

std::optional<SemVer> SemVer::Parse(std::string_view text)
{
	if (text.empty())
		return std::nullopt;

	while (!text.empty() && (text.front() == ' ' || text.front() == 'v' || text.front() == 'V'))
		text.remove_prefix(1);
	while (!text.empty() && text.back() == ' ')
		text.remove_suffix(1);

	SemVer v{};
	auto dashPos = text.find('-');
	std::string_view core = dashPos == std::string_view::npos ? text : text.substr(0, dashPos);
	if (dashPos != std::string_view::npos)
		v.prerelease = std::string(text.substr(dashPos + 1));

	auto parsePart = [](std::string_view s, int& out) -> bool {
		if (s.empty()) return false;
		int val = 0;
		for (char c : s)
		{
			if (c < '0' || c > '9') return false;
			if (val > 100000000) return false;
			val = val * 10 + (c - '0');
		}
		out = val;
		return true;
	};

	size_t d1 = core.find('.');
	if (d1 == std::string_view::npos)
	{
		if (!parsePart(core, v.major)) return std::nullopt;
		return v;
	}
	if (!parsePart(core.substr(0, d1), v.major)) return std::nullopt;

	std::string_view rest = core.substr(d1 + 1);
	size_t d2 = rest.find('.');
	if (d2 == std::string_view::npos)
	{
		if (!parsePart(rest, v.minor)) return std::nullopt;
		return v;
	}
	if (!parsePart(rest.substr(0, d2), v.minor)) return std::nullopt;
	if (!parsePart(rest.substr(d2 + 1), v.patch)) return std::nullopt;
	return v;
}

std::string SemVer::ToString() const
{
	std::string s = std::to_string(major) + "." + std::to_string(minor) + "." + std::to_string(patch);
	if (!prerelease.empty())
		s += "-" + prerelease;
	return s;
}

bool SemVer::operator==(const SemVer& other) const noexcept
{
	return major == other.major && minor == other.minor && patch == other.patch && prerelease == other.prerelease;
}

bool SemVer::operator<(const SemVer& other) const noexcept
{
	if (major != other.major) return major < other.major;
	if (minor != other.minor) return minor < other.minor;
	if (patch != other.patch) return patch < other.patch;
	if (prerelease.empty() != other.prerelease.empty())
		return !prerelease.empty(); // prerelease < stable
	return prerelease < other.prerelease;
}

static bool IsValidModId(std::string_view id)
{
	if (id.empty() || id.size() > 128) return false;
	for (char c : id)
	{
		if (!(std::isalnum(static_cast<unsigned char>(c)) || c == '.' || c == '_' || c == '-'))
			return false;
	}
	return true;
}

std::optional<ModManifest> ModManifest::ParseJson(const nlohmann::json& j, std::string& outError)
{
	if (!j.is_object())
	{
		outError = "manifest.json root must be a JSON object";
		return std::nullopt;
	}

	ModManifest m{};
	m.schemaVersion = j.value("SchemaVersion", 1);
	m.uniqueId = j.value("UniqueID", "");
	m.name = j.value("Name", "");
	m.author = j.value("Author", "Unknown");
	m.description = j.value("Description", "");
	m.entryLua = j.value("EntryLua", "");
	m.contentFile = j.value("ContentFile", "");
	m.configSchema = j.value("ConfigSchema", "");
	m.contentPackFor = j.value("ContentPackFor", "");

	if (!IsValidModId(m.uniqueId))
	{
		outError = "Invalid or missing UniqueID";
		return std::nullopt;
	}
	if (m.name.empty())
		m.name = m.uniqueId;

	std::string verStr = j.value("Version", "1.0.0");
	auto parsedVer = SemVer::Parse(verStr);
	if (!parsedVer)
	{
		outError = "Invalid Version: " + verStr;
		return std::nullopt;
	}
	m.version = *parsedVer;

	if (j.contains("MinimumApiVersion") && j["MinimumApiVersion"].is_string())
	{
		auto apiVer = SemVer::Parse(j["MinimumApiVersion"].get<std::string>());
		if (!apiVer)
		{
			outError = "Invalid MinimumApiVersion";
			return std::nullopt;
		}
		m.minimumApiVersion = *apiVer;
	}

	if (j.contains("Dependencies") && j["Dependencies"].is_array())
	{
		for (const auto& dep : j["Dependencies"])
		{
			if (!dep.is_object()) continue;
			DependencySpec spec{};
			spec.uniqueId = dep.value("UniqueID", "");
			if (spec.uniqueId.empty()) continue;
			spec.isRequired = dep.value("IsRequired", true);
			if (dep.contains("MinimumVersion") && dep["MinimumVersion"].is_string())
				spec.minimumVersion = SemVer::Parse(dep["MinimumVersion"].get<std::string>());
			m.dependencies.push_back(std::move(spec));
		}
	}

	if (j.contains("Conflicts") && j["Conflicts"].is_array())
	{
		for (const auto& c : j["Conflicts"])
		{
			if (!c.is_object()) continue;
			ConflictSpec spec{};
			spec.uniqueId = c.value("UniqueID", "");
			spec.reason = c.value("Reason", "Declared conflict");
			if (!spec.uniqueId.empty())
				m.conflicts.push_back(std::move(spec));
		}
	}

	if (j.contains("UpdateKeys") && j["UpdateKeys"].is_array())
	{
		for (const auto& k : j["UpdateKeys"])
			if (k.is_string()) m.updateKeys.push_back(k.get<std::string>());
	}

	if (j.contains("Tags") && j["Tags"].is_array())
	{
		for (const auto& t : j["Tags"])
			if (t.is_string()) m.tags.push_back(t.get<std::string>());
	}

	return m;
}

std::optional<ModManifest> ModManifest::LoadFromFile(const std::string& filePath, std::string& outError)
{
	std::ifstream in(filePath, std::ios::binary);
	if (!in)
	{
		outError = "Cannot open manifest file: " + filePath;
		return std::nullopt;
	}
	try
	{
		nlohmann::json j = nlohmann::json::parse(in);
		return ParseJson(j, outError);
	}
	catch (const std::exception& e)
	{
		outError = std::string("JSON parse error: ") + e.what();
		return std::nullopt;
	}
}

ModProfileConfig ModProfileConfig::LoadFromFile(const std::string& filePath)
{
	ModProfileConfig cfg{};
	std::ifstream in(filePath, std::ios::binary);
	if (!in) return cfg;
	try
	{
		nlohmann::json j = nlohmann::json::parse(in);
		cfg.profileId = j.value("profileId", "default");
		cfg.displayName = j.value("displayName", "Default");
		cfg.safeMode = j.value("safeMode", false);
		cfg.vanillaMode = j.value("vanillaMode", false);
		if (j.contains("enabledMods") && j["enabledMods"].is_array())
			cfg.enabledMods = j["enabledMods"].get<std::vector<std::string>>();
		if (j.contains("loadOrder") && j["loadOrder"].is_array())
			cfg.loadOrder = j["loadOrder"].get<std::vector<std::string>>();
	}
	catch (...) {}
	return cfg;
}

bool ModProfileConfig::SaveToFile(const std::string& filePath) const
{
	nlohmann::json j{
		{"profileId", profileId},
		{"displayName", displayName},
		{"safeMode", safeMode},
		{"vanillaMode", vanillaMode},
		{"enabledMods", enabledMods},
		{"loadOrder", loadOrder}
	};
	std::ofstream out(filePath, std::ios::binary);
	if (!out) return false;
	out << j.dump(2) << "\n";
	return out.good();
}

ResolveReport ModResolver::Resolve(
	std::vector<ModEntry> discovered,
	const SemVer& currentApiVersion,
	const std::vector<std::string>& userLoadOrder)
{
	ResolveReport report;

	std::unordered_map<std::string, int> userOrderRank;
	for (size_t i = 0; i < userLoadOrder.size(); ++i)
		userOrderRank[NormalizeModId(userLoadOrder[i])] = static_cast<int>(i);

	// Deduplicate by normalized UniqueID (keep highest version if duplicate)
	std::unordered_map<std::string, ModEntry> candidates;
	for (auto& entry : discovered)
	{
		std::string key = NormalizeModId(entry.manifest.uniqueId);
		if (auto it = userOrderRank.find(key); it != userOrderRank.end())
			entry.userOrder = it->second;
		else
			entry.userOrder = 100000 + static_cast<int>(candidates.size());

		if (!entry.enabled)
		{
			entry.state = ModState::Disabled;
			entry.statusReason = "Disabled by profile";
			report.skipped.push_back(std::move(entry));
			continue;
		}

		if (entry.manifest.minimumApiVersion && currentApiVersion < *entry.manifest.minimumApiVersion)
		{
			entry.state = ModState::FailedApiVersion;
			entry.statusReason = "Requires API >= " + entry.manifest.minimumApiVersion->ToString() +
				" (current: " + currentApiVersion.ToString() + ")";
			report.errors.push_back(entry.manifest.uniqueId + ": " + entry.statusReason);
			report.skipped.push_back(std::move(entry));
			continue;
		}

		auto [it, inserted] = candidates.emplace(key, entry);
		if (!inserted)
		{
			if (entry.manifest.version > it->second.manifest.version)
			{
				report.warnings.push_back("Duplicate mod '" + entry.manifest.uniqueId + "'; keeping newer v" + entry.manifest.version.ToString());
				it->second = std::move(entry);
			}
			else
			{
				report.warnings.push_back("Duplicate mod '" + entry.manifest.uniqueId + "'; skipping v" + entry.manifest.version.ToString());
			}
		}
	}

	// Check explicit conflicts: lower userOrder (higher priority) wins; skip conflicting later mod.
	std::vector<std::string> orderedKeys;
	orderedKeys.reserve(candidates.size());
	for (const auto& [k, _] : candidates)
		orderedKeys.push_back(k);
	std::sort(orderedKeys.begin(), orderedKeys.end(), [&](const std::string& a, const std::string& b) {
		const auto& ea = candidates.at(a);
		const auto& eb = candidates.at(b);
		if (ea.userOrder != eb.userOrder) return ea.userOrder < eb.userOrder;
		return a < b;
	});

	std::unordered_set<std::string> removed;
	for (const auto& key : orderedKeys)
	{
		if (removed.count(key)) continue;
		const auto& mod = candidates.at(key);
		for (const auto& conflict : mod.manifest.conflicts)
		{
			std::string cKey = NormalizeModId(conflict.uniqueId);
			if (cKey == key || removed.count(cKey)) continue;
			if (candidates.count(cKey))
			{
				auto& loser = candidates.at(cKey);
				loser.state = ModState::FailedConflict;
				loser.statusReason = "Conflicts with " + mod.manifest.uniqueId + ": " + conflict.reason;
				report.errors.push_back(loser.manifest.uniqueId + ": " + loser.statusReason);
				report.skipped.push_back(loser);
				removed.insert(cKey);
			}
		}
	}
	for (const auto& r : removed)
		candidates.erase(r);

	// Iteratively prune mods with missing or version-mismatched required dependencies (cascade)
	bool pruned = true;
	while (pruned)
	{
		pruned = false;
		std::vector<std::string> toDrop;
		for (auto& [key, mod] : candidates)
		{
			for (const auto& dep : mod.manifest.dependencies)
			{
				if (!dep.isRequired) continue;
				std::string dKey = NormalizeModId(dep.uniqueId);
				auto depIt = candidates.find(dKey);
				if (depIt == candidates.end())
				{
					mod.state = ModState::FailedDependency;
					mod.statusReason = "Missing required dependency: " + dep.uniqueId;
					report.errors.push_back(mod.manifest.uniqueId + ": " + mod.statusReason);
					toDrop.push_back(key);
					break;
				}
				if (dep.minimumVersion && depIt->second.manifest.version < *dep.minimumVersion)
				{
					mod.state = ModState::FailedDependency;
					mod.statusReason = "Dependency " + dep.uniqueId + " requires >= " +
						dep.minimumVersion->ToString() + " (found " + depIt->second.manifest.version.ToString() + ")";
					report.errors.push_back(mod.manifest.uniqueId + ": " + mod.statusReason);
					toDrop.push_back(key);
					break;
				}
			}
		}
		for (const auto& k : toDrop)
		{
			report.skipped.push_back(std::move(candidates.at(k)));
			candidates.erase(k);
			pruned = true;
		}
	}

	// Build DAG (dep -> dependent) for Kahn's topological sort using priority queue by userOrder
	std::unordered_map<std::string, std::vector<std::string>> adj;
	std::unordered_map<std::string, int> inDegree;
	for (const auto& [k, _] : candidates)
		inDegree[k] = 0;

	for (const auto& [key, mod] : candidates)
	{
		std::unordered_set<std::string> seenDeps;
		for (const auto& dep : mod.manifest.dependencies)
		{
			std::string dKey = NormalizeModId(dep.uniqueId);
			if (dKey == key) continue;
			if (candidates.count(dKey) && seenDeps.insert(dKey).second)
			{
				adj[dKey].push_back(key);
				inDegree[key]++;
			}
		}
		if (!mod.manifest.contentPackFor.empty())
		{
			std::string hostKey = NormalizeModId(mod.manifest.contentPackFor);
			if (hostKey != key && candidates.count(hostKey) && seenDeps.insert(hostKey).second)
			{
				adj[hostKey].push_back(key);
				inDegree[key]++;
			}
		}
	}

	auto cmp = [&](const std::string& a, const std::string& b) {
		const auto& ea = candidates.at(a);
		const auto& eb = candidates.at(b);
		if (ea.userOrder != eb.userOrder) return ea.userOrder > eb.userOrder; // min-heap
		return a > b;
	};
	std::priority_queue<std::string, std::vector<std::string>, decltype(cmp)> ready(cmp);
	for (const auto& [k, deg] : inDegree)
	{
		if (deg == 0) ready.push(k);
	}

	while (!ready.empty())
	{
		std::string cur = ready.top();
		ready.pop();
		ModEntry entry = candidates.at(cur);
		entry.state = ModState::Loaded;
		report.orderedLoaded.push_back(std::move(entry));

		for (const auto& next : adj[cur])
		{
			if (--inDegree[next] == 0)
				ready.push(next);
		}
	}

	// Any remaining nodes are part of or blocked by a dependency cycle
	if (report.orderedLoaded.size() < candidates.size())
	{
		std::unordered_set<std::string> loadedIds;
		for (const auto& e : report.orderedLoaded)
			loadedIds.insert(NormalizeModId(e.manifest.uniqueId));

		for (auto& [k, mod] : candidates)
		{
			if (!loadedIds.count(k))
			{
				mod.state = ModState::FailedCyclic;
				mod.statusReason = "Cyclic dependency detected";
				report.errors.push_back(mod.manifest.uniqueId + ": Cyclic dependency detected");
				report.skipped.push_back(std::move(mod));
			}
		}
	}

	return report;
}

} // namespace PvzMod
