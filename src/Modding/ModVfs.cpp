/*
 * PvZ-SMAPI (LawnLoader) — Layered Virtual File System (VFS) Overlay
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModVfs.h"
#include "ModTypes.h"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <filesystem>
#include <format>

namespace PvzMod
{

static uint64_t Fnv1a64Update(uint64_t hash, std::string_view data)
{
	for (unsigned char c : data)
	{
		hash ^= c;
		hash *= 1099511628211ull;
	}
	return hash;
}

static bool ReadDiskBytes(const std::string& path, std::vector<uint8_t>& out)
{
	FILE* fp = std::fopen(path.c_str(), "rb");
	if (!fp) return false;
	std::fseek(fp, 0, SEEK_END);
	long sz = std::ftell(fp);
	if (sz < 0)
	{
		std::fclose(fp);
		return false;
	}
	std::fseek(fp, 0, SEEK_SET);
	out.resize(static_cast<size_t>(sz));
	bool ok = (sz == 0) || (std::fread(out.data(), 1, static_cast<size_t>(sz), fp) == static_cast<size_t>(sz));
	std::fclose(fp);
	if (!ok) out.clear();
	return ok;
}

ModVfs& ModVfs::Instance()
{
	static ModVfs sInstance;
	return sInstance;
}

void ModVfs::Clear()
{
	std::scoped_lock lock(mMutex);
	mLayers.clear();
	mMemoryFiles.clear();
	mModLayerIndex.clear();
}

void ModVfs::ClearMemoryFiles()
{
	std::scoped_lock lock(mMutex);
	mMemoryFiles.clear();
}

std::string ModVfs::NormalizeVirtualPath(std::string_view rawPath)
{
	std::string out;
	out.reserve(rawPath.size());

	size_t i = 0;
	// Strip leading slashes or "./"
	while (i < rawPath.size() && (rawPath[i] == '/' || rawPath[i] == '\\'))
		++i;

	std::vector<std::string> parts;
	while (i < rawPath.size())
	{
		while (i < rawPath.size() && (rawPath[i] == '/' || rawPath[i] == '\\'))
			++i;
		if (i >= rawPath.size()) break;
		size_t start = i;
		while (i < rawPath.size() && rawPath[i] != '/' && rawPath[i] != '\\')
			++i;
		std::string_view seg = rawPath.substr(start, i - start);
		if (seg == "." || seg.empty()) continue;
		if (seg == "..")
		{
			if (!parts.empty()) parts.pop_back();
			continue;
		}
		std::string lower;
		lower.reserve(seg.size());
		for (char c : seg)
			lower.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
		parts.push_back(std::move(lower));
	}

	// If an absolute resource path slipped through (e.g. ".../files/base/images/foo.png"),
	// detect known PvZ resource roots so VFS lookups always match cleanly.
	static constexpr std::string_view kKnownRoots[] = {
		"images", "sounds", "reanim", "particles", "properties", "data", "compiled"
	};
	if (parts.size() >= 2 && !rawPath.empty() && (rawPath.front() == '/' || rawPath.front() == '\\' || (rawPath.size() >= 2 && rawPath[1] == ':')))
	{
		for (size_t p = 0; p + 1 < parts.size(); ++p)
		{
			for (auto root : kKnownRoots)
			{
				if (parts[p] == root)
				{
					parts.erase(parts.begin(), parts.begin() + static_cast<ptrdiff_t>(p));
					goto done_strip;
				}
			}
		}
	}
done_strip:
	for (size_t k = 0; k < parts.size(); ++k)
	{
		if (k > 0) out.push_back('/');
		out += parts[k];
	}
	return out;
}

bool ModVfs::MountDirectory(const std::string& modId, const std::string& rootDir, const std::string& assetSubdir)
{
	std::error_code ec;
	std::filesystem::path root(rootDir);
	if (!std::filesystem::is_directory(root, ec))
		return false;

	Layer layer;
	layer.modId = modId;
	layer.rootDir = root.lexically_normal().string();
	layer.isZip = false;
	layer.assetPrefix = NormalizeVirtualPath(assetSubdir);

	// Index all mod-local files
	for (const auto& entry : std::filesystem::recursive_directory_iterator(
		root, std::filesystem::directory_options::skip_permission_denied, ec))
	{
		if (!entry.is_regular_file(ec)) continue;
		auto rel = entry.path().lexically_relative(root);
		std::string relNorm = NormalizeVirtualPath(rel.generic_string());
		if (relNorm.empty()) continue;
		std::string physPath = entry.path().string();
		layer.localIndex[relNorm] = physPath;

		if (!layer.assetPrefix.empty())
		{
			std::string prefixSlash = layer.assetPrefix + "/";
			if (relNorm.starts_with(prefixSlash))
			{
				std::string vpath = relNorm.substr(prefixSlash.size());
				if (!vpath.empty())
					layer.index[vpath] = physPath;
			}
		}
		else
		{
			layer.index[relNorm] = physPath;
		}
	}

	std::scoped_lock lock(mMutex);
	mModLayerIndex[NormalizeModId(modId)] = mLayers.size();
	mLayers.push_back(std::move(layer));
	return true;
}

bool ModVfs::MountZip(const std::string& modId, const std::string& zipPath, const std::string& assetPrefix)
{
	auto reader = std::make_unique<ZipReader>();
	std::string err;
	if (!reader->Open(zipPath, err))
		return false;

	Layer layer;
	layer.modId = modId;
	layer.rootDir = zipPath;
	layer.isZip = true;
	layer.assetPrefix = NormalizeVirtualPath(assetPrefix);

	auto allPaths = reader->ListPaths();
	// Detect optional single top-level wrapper folder if manifest.json lives inside "<wrap>/manifest.json"
	std::string wrapperPrefix;
	if (!reader->Contains("manifest.json"))
	{
		for (const auto& p : allPaths)
		{
			if (p.ends_with("/manifest.json"))
			{
				size_t slash = p.find('/');
				if (slash != std::string::npos && p.find('/', slash + 1) == std::string::npos)
				{
					wrapperPrefix = p.substr(0, slash + 1);
					break;
				}
			}
		}
	}

	std::string assetPrefixSlash = layer.assetPrefix.empty() ? "" : (layer.assetPrefix + "/");
	for (const auto& rawEntry : allPaths)
	{
		std::string rel = rawEntry;
		if (!wrapperPrefix.empty() && rel.starts_with(wrapperPrefix))
			rel = rel.substr(wrapperPrefix.size());
		if (rel.empty()) continue;

		layer.localIndex[rel] = rawEntry;

		if (!assetPrefixSlash.empty())
		{
			if (rel.starts_with(assetPrefixSlash))
			{
				std::string vpath = rel.substr(assetPrefixSlash.size());
				if (!vpath.empty())
					layer.index[vpath] = rawEntry;
			}
		}
		else
		{
			layer.index[rel] = rawEntry;
		}
	}

	layer.zip = std::move(reader);
	std::scoped_lock lock(mMutex);
	mModLayerIndex[NormalizeModId(modId)] = mLayers.size();
	mLayers.push_back(std::move(layer));
	return true;
}

void ModVfs::RegisterMemoryFile(const std::string& modId, std::string_view virtualPath, std::vector<uint8_t> bytes)
{
	std::string key = NormalizeVirtualPath(virtualPath);
	if (key.empty()) return;
	auto ptr = std::make_shared<const std::vector<uint8_t>>(std::move(bytes));
	std::scoped_lock lock(mMutex);
	mMemoryFiles[key] = MemoryEntry{modId, std::move(ptr)};
}

bool ModVfs::IsModded(std::string_view virtualPath) const
{
	std::string key = NormalizeVirtualPath(virtualPath);
	if (key.empty()) return false;

	std::scoped_lock lock(mMutex);
	if (mMemoryFiles.count(key)) return true;
	for (auto it = mLayers.rbegin(); it != mLayers.rend(); ++it)
	{
		if (it->index.count(key)) return true;
	}
	return false;
}

std::string ModVfs::GetWinningModId(std::string_view virtualPath) const
{
	std::string key = NormalizeVirtualPath(virtualPath);
	if (key.empty()) return {};

	std::scoped_lock lock(mMutex);
	if (auto it = mMemoryFiles.find(key); it != mMemoryFiles.end())
		return it->second.modId;
	for (auto it = mLayers.rbegin(); it != mLayers.rend(); ++it)
	{
		if (it->index.count(key))
			return it->modId;
	}
	return {};
}

std::shared_ptr<const std::vector<uint8_t>> ModVfs::OpenBytes(std::string_view virtualPath) const
{
	std::string key = NormalizeVirtualPath(virtualPath);
	if (key.empty()) return nullptr;

	std::scoped_lock lock(mMutex);
	if (auto it = mMemoryFiles.find(key); it != mMemoryFiles.end())
		return it->second.data;

	for (auto it = mLayers.rbegin(); it != mLayers.rend(); ++it)
	{
		auto found = it->index.find(key);
		if (found == it->index.end()) continue;

		auto buf = std::make_shared<std::vector<uint8_t>>();
		bool ok = false;
		if (it->isZip && it->zip)
			ok = it->zip->ReadEntry(found->second, *buf);
		else
			ok = ReadDiskBytes(found->second, *buf);

		if (ok) return buf;
	}
	return nullptr;
}

bool ModVfs::ReadModLocalFile(const std::string& modId, std::string_view relativePath, std::vector<uint8_t>& outBytes) const
{
	std::string key = NormalizeVirtualPath(relativePath);
	if (key.empty()) return false;

	std::scoped_lock lock(mMutex);
	auto idxIt = mModLayerIndex.find(NormalizeModId(modId));
	if (idxIt == mModLayerIndex.end() || idxIt->second >= mLayers.size())
		return false;

	const Layer& layer = mLayers[idxIt->second];
	auto found = layer.localIndex.find(key);
	if (found == layer.localIndex.end())
		return false;

	if (layer.isZip && layer.zip)
		return layer.zip->ReadEntry(found->second, outBytes);
	return ReadDiskBytes(found->second, outBytes);
}

std::vector<AssetConflict> ModVfs::DetectConflicts() const
{
	std::scoped_lock lock(mMutex);
	std::unordered_map<std::string, std::vector<std::string>> owners;
	for (const auto& layer : mLayers)
	{
		for (const auto& [vpath, _] : layer.index)
			owners[vpath].push_back(layer.modId);
	}
	for (const auto& [vpath, mem] : mMemoryFiles)
		owners[vpath].push_back(mem.modId);

	std::vector<AssetConflict> conflicts;
	for (auto& [vpath, mods] : owners)
	{
		if (mods.size() > 1)
		{
			AssetConflict c;
			c.virtualPath = vpath;
			c.winnerModId = mods.back();
			c.allModIds = std::move(mods);
			conflicts.push_back(std::move(c));
		}
	}
	std::sort(conflicts.begin(), conflicts.end(), [](const auto& a, const auto& b) {
		return a.virtualPath < b.virtualPath;
	});
	return conflicts;
}

std::string ModVfs::ComputeProfileCacheHash(std::string_view profileSalt) const
{
	std::scoped_lock lock(mMutex);
	if (mLayers.empty() && mMemoryFiles.empty())
		return "vanilla";

	uint64_t h = 14695981039346656037ull;
	h = Fnv1a64Update(h, profileSalt);
	for (const auto& layer : mLayers)
	{
		h = Fnv1a64Update(h, "|L:");
		h = Fnv1a64Update(h, layer.modId);
		std::vector<std::string> keys;
		keys.reserve(layer.index.size());
		for (const auto& [k, _] : layer.index) keys.push_back(k);
		std::sort(keys.begin(), keys.end());
		for (const auto& k : keys)
		{
			h = Fnv1a64Update(h, ":");
			h = Fnv1a64Update(h, k);
			if (!layer.isZip)
			{
				std::error_code ec;
				auto ft = std::filesystem::last_write_time(layer.index.at(k), ec);
				if (!ec)
				{
					auto ticks = static_cast<uint64_t>(ft.time_since_epoch().count());
					h ^= ticks;
					h *= 1099511628211ull;
				}
			}
		}
	}
	for (const auto& [k, mem] : mMemoryFiles)
	{
		h = Fnv1a64Update(h, "|M:");
		h = Fnv1a64Update(h, k);
		h ^= mem.data ? static_cast<uint64_t>(mem.data->size()) : 0ull;
		h *= 1099511628211ull;
	}
	return std::format("{:016x}", h);
}

} // namespace PvzMod
