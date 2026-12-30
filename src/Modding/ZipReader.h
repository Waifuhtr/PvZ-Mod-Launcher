/*
 * PvZ-SMAPI (LawnLoader) — Minimal Zlib-based Read-Only ZIP Archive Reader
 * Supports Stored (0) and Deflate (8) entries with strict path-traversal rejection.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_ZIPREADER_H
#define PVZP_MODDING_ZIPREADER_H

#include <cstdint>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace PvzMod
{

struct ZipEntryMeta
{
	std::string normalizedPath;
	uint16_t compressionMethod = 0;
	uint32_t compressedSize = 0;
	uint32_t uncompressedSize = 0;
	uint32_t localHeaderOffset = 0;
};

class ZipReader
{
public:
	static constexpr uint32_t kMaxEntryBytes = 64u * 1024u * 1024u; // 64 MB safety cap

	bool Open(const std::string& archivePath, std::string& outError);
	bool IsOpen() const noexcept { return !mArchivePath.empty() && !mEntries.empty(); }

	bool Contains(std::string_view normalizedLowerPath) const;
	bool ReadEntry(std::string_view normalizedLowerPath, std::vector<uint8_t>& outBytes) const;
	std::vector<std::string> ListPaths() const;

	static bool IsSafeRelativeZipPath(std::string_view rawPath, std::string& outNormalizedLower);

private:
	std::string mArchivePath;
	std::unordered_map<std::string, ZipEntryMeta> mEntries;
};

} // namespace PvzMod

#endif // PVZP_MODDING_ZIPREADER_H
