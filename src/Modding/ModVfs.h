/*
 * PvZ-SMAPI (LawnLoader) — Layered Virtual File System (VFS) Overlay
 * Priority: Memory Patches > Active Mods (reverse load order, highest wins) > Base main.pak/disk
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODVFS_H
#define PVZP_MODDING_MODVFS_H

#include "ZipReader.h"
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace PvzMod
{

struct AssetConflict
{
	std::string virtualPath;
	std::string winnerModId;
	std::vector<std::string> allModIds;
};

class ModVfs
{
public:
	static ModVfs& Instance();

	void Clear();

	// Mount order: call in topological load order (first mounted = lowest mod priority,
	// last mounted = highest mod priority, matching SMAPI load-order override semantics).
	bool MountDirectory(const std::string& modId, const std::string& rootDir, const std::string& assetSubdir = "assets");
	bool MountZip(const std::string& modId, const std::string& zipPath, const std::string& assetPrefix = "assets/");

	// Dynamic in-memory virtual files (e.g. Content Patcher ImagePatcher or generated XML/text)
	void RegisterMemoryFile(const std::string& modId, std::string_view virtualPath, std::vector<uint8_t> bytes);
	void ClearMemoryFiles();

	bool IsModded(std::string_view virtualPath) const;
	std::string GetWinningModId(std::string_view virtualPath) const;
	std::shared_ptr<const std::vector<uint8_t>> OpenBytes(std::string_view virtualPath) const;

	// Read raw file directly from a specific mounted mod (e.g., mod-local assets/scripts/i18n)
	bool ReadModLocalFile(const std::string& modId, std::string_view relativePath, std::vector<uint8_t>& outBytes) const;

	std::vector<AssetConflict> DetectConflicts() const;
	std::string ComputeProfileCacheHash(std::string_view profileSalt = "") const;

	static std::string NormalizeVirtualPath(std::string_view rawPath);

private:
	struct Layer
	{
		std::string modId;
		std::string rootDir; // non-empty for directory layer
		bool isZip = false;
		std::string assetPrefix;
		std::unique_ptr<ZipReader> zip;
		// normalizedLowerVirtualPath -> physical full path (dir) or normalized zip entry key (zip)
		std::unordered_map<std::string, std::string> index;
		// mod-local index (relative to mod root, normalized lower)
		std::unordered_map<std::string, std::string> localIndex;
	};

	struct MemoryEntry
	{
		std::string modId;
		std::shared_ptr<const std::vector<uint8_t>> data;
	};

	ModVfs() = default;

	mutable std::mutex mMutex;
	std::vector<Layer> mLayers;
	std::unordered_map<std::string, MemoryEntry> mMemoryFiles;
	std::unordered_map<std::string, size_t> mModLayerIndex;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODVFS_H
