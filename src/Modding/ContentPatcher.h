/*
 * PvZ-SMAPI (LawnLoader) — Declarative Content Patcher (JSON + When Conditions + i18n)
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_CONTENTPATCHER_H
#define PVZP_MODDING_CONTENTPATCHER_H

#include "ModTypes.h"
#include <functional>
#include <string>
#include <unordered_map>
#include <vector>
#include <nlohmann/json.hpp>

namespace PvzMod
{

struct PatchContext
{
	std::string stage = "Day";       // Day, Night, Pool, Fog, Roof, Boss
	std::string gameMode = "Adventure";
	std::string language = "tr";
	int32_t level = 1;
	int32_t wave = 0;
	bool isHugeWave = false;
	std::unordered_map<std::string, bool> loadedModIds;
};

class ContentPatcher
{
public:
	using StringSetterFn = std::function<void(const std::string& key, const std::string& value)>;
	using BaseAssetReaderFn = std::function<bool(const std::string& virtualPath, std::vector<uint8_t>& outBytes)>;

	static ContentPatcher& Instance();

	void Clear();
	void SetStringSetter(StringSetterFn setter) { mStringSetter = std::move(setter); }
	void SetBaseAssetReader(BaseAssetReaderFn reader) { mBaseAssetReader = std::move(reader); }

	bool LoadPackForMod(const ModEntry& mod, const nlohmann::json& modConfig);
	void ApplyI18nForMod(const ModEntry& mod, const std::string& language);
	void EvaluateAll(const PatchContext& ctx);

	const std::unordered_map<std::string, std::string>& AppliedStrings() const noexcept { return mAppliedStrings; }
	size_t PatchCount() const noexcept { return mPatches.size(); }

private:
	struct ParsedPatch
	{
		std::string modId;
		std::string action; // Load, EditData, EditImage, EditStrings
		std::string target;
		std::string fromFile;
		nlohmann::json entries;
		nlohmann::json when;
		nlohmann::json fromArea;
		nlohmann::json toArea;
		std::string patchMode = "Overlay"; // Overlay, Replace, Tint
		nlohmann::json tint;
		nlohmann::json modConfig;
	};

	ContentPatcher() = default;

	bool MatchesWhen(const nlohmann::json& when, const PatchContext& ctx, const nlohmann::json& modConfig) const;
	std::string SubstituteTokens(const std::string& input, const PatchContext& ctx, const nlohmann::json& modConfig) const;
	void ApplyEditData(const ParsedPatch& patch, const PatchContext& ctx);
	void ApplyEditImage(const ParsedPatch& patch, const PatchContext& ctx);
	void ApplyLoad(const ParsedPatch& patch, const PatchContext& ctx);
	void ApplyEditStrings(const ParsedPatch& patch, const PatchContext& ctx);

	std::vector<ParsedPatch> mPatches;
	std::unordered_map<std::string, std::string> mAppliedStrings;
	StringSetterFn mStringSetter;
	BaseAssetReaderFn mBaseAssetReader;
};

} // namespace PvzMod

#endif // PVZP_MODDING_CONTENTPATCHER_H
