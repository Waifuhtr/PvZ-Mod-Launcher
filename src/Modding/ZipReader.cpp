/*
 * PvZ-SMAPI (LawnLoader) — Minimal Zlib-based Read-Only ZIP Archive Reader
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ZipReader.h"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstring>
#include <zlib.h>

namespace PvzMod
{

static uint16_t ReadLE16(const uint8_t* p)
{
	return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

static uint32_t ReadLE32(const uint8_t* p)
{
	return static_cast<uint32_t>(p[0]) |
		(static_cast<uint32_t>(p[1]) << 8) |
		(static_cast<uint32_t>(p[2]) << 16) |
		(static_cast<uint32_t>(p[3]) << 24);
}

bool ZipReader::IsSafeRelativeZipPath(std::string_view rawPath, std::string& outNormalizedLower)
{
	if (rawPath.empty()) return false;
	if (rawPath.front() == '/' || rawPath.front() == '\\') return false;
	if (rawPath.size() >= 2 && rawPath[1] == ':') return false; // Windows drive letter

	std::string out;
	out.reserve(rawPath.size());
	size_t i = 0;
	while (i < rawPath.size())
	{
		while (i < rawPath.size() && (rawPath[i] == '/' || rawPath[i] == '\\'))
			++i;
		if (i >= rawPath.size()) break;
		size_t start = i;
		while (i < rawPath.size() && rawPath[i] != '/' && rawPath[i] != '\\')
			++i;
		std::string_view seg = rawPath.substr(start, i - start);
		if (seg == ".") continue;
		if (seg == "..") return false; // reject ZIP-Slip traversal
		for (char c : seg)
		{
			if (c == '\0') return false;
		}
		if (!out.empty()) out.push_back('/');
		for (char c : seg)
			out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	}
	if (out.empty()) return false;
	outNormalizedLower = std::move(out);
	return true;
}

bool ZipReader::Open(const std::string& archivePath, std::string& outError)
{
	mArchivePath.clear();
	mEntries.clear();

	FILE* fp = std::fopen(archivePath.c_str(), "rb");
	if (!fp)
	{
		outError = "Failed to open archive: " + archivePath;
		return false;
	}

	std::fseek(fp, 0, SEEK_END);
	long fileSizeL = std::ftell(fp);
	if (fileSizeL < 22)
	{
		std::fclose(fp);
		outError = "Archive too small to be a valid ZIP";
		return false;
	}
	size_t fileSize = static_cast<size_t>(fileSizeL);

	// Search EOCD signature 0x06054b50 in the trailing 64KB + 22 bytes
	size_t searchLen = std::min<size_t>(fileSize, 65536 + 22);
	std::vector<uint8_t> tail(searchLen);
	std::fseek(fp, static_cast<long>(fileSize - searchLen), SEEK_SET);
	if (std::fread(tail.data(), 1, searchLen, fp) != searchLen)
	{
		std::fclose(fp);
		outError = "Failed to read ZIP tail";
		return false;
	}

	long eocdOffsetInTail = -1;
	for (long pos = static_cast<long>(searchLen) - 22; pos >= 0; --pos)
	{
		if (ReadLE32(tail.data() + pos) == 0x06054b50u)
		{
			eocdOffsetInTail = pos;
			break;
		}
	}
	if (eocdOffsetInTail < 0)
	{
		std::fclose(fp);
		outError = "ZIP EOCD record not found";
		return false;
	}

	const uint8_t* eocd = tail.data() + eocdOffsetInTail;
	uint16_t totalEntries = ReadLE16(eocd + 10);
	uint32_t cdSize = ReadLE32(eocd + 12);
	uint32_t cdOffset = ReadLE32(eocd + 16);

	if (static_cast<uint64_t>(cdOffset) + cdSize > fileSize)
	{
		std::fclose(fp);
		outError = "Corrupt ZIP central directory bounds";
		return false;
	}

	std::vector<uint8_t> cd(cdSize);
	std::fseek(fp, static_cast<long>(cdOffset), SEEK_SET);
	if (cdSize > 0 && std::fread(cd.data(), 1, cdSize, fp) != cdSize)
	{
		std::fclose(fp);
		outError = "Failed to read ZIP central directory";
		return false;
	}
	std::fclose(fp);

	size_t pos = 0;
	for (uint16_t idx = 0; idx < totalEntries && pos + 46 <= cd.size(); ++idx)
	{
		const uint8_t* h = cd.data() + pos;
		if (ReadLE32(h) != 0x02014b50u)
		{
			outError = "Invalid ZIP central directory entry signature";
			return false;
		}
		uint16_t method = ReadLE16(h + 10);
		uint32_t compSize = ReadLE32(h + 20);
		uint32_t uncompSize = ReadLE32(h + 24);
		uint16_t nameLen = ReadLE16(h + 28);
		uint16_t extraLen = ReadLE16(h + 30);
		uint16_t commentLen = ReadLE16(h + 32);
		uint32_t localOffset = ReadLE32(h + 42);

		if (pos + 46 + nameLen + extraLen + commentLen > cd.size())
			break;

		std::string_view rawName(reinterpret_cast<const char*>(h + 46), nameLen);
		pos += 46 + nameLen + extraLen + commentLen;

		if (rawName.empty() || rawName.back() == '/' || rawName.back() == '\\')
			continue; // directory entry

		std::string normLower;
		if (!IsSafeRelativeZipPath(rawName, normLower))
		{
			outError = "Unsafe ZIP path rejected: " + std::string(rawName);
			mEntries.clear();
			return false;
		}
		if (uncompSize > kMaxEntryBytes)
			continue;
		if (method != 0 && method != 8)
			continue;

		ZipEntryMeta meta;
		meta.normalizedPath = normLower;
		meta.compressionMethod = method;
		meta.compressedSize = compSize;
		meta.uncompressedSize = uncompSize;
		meta.localHeaderOffset = localOffset;
		mEntries[normLower] = std::move(meta);
	}

	mArchivePath = archivePath;
	return true;
}

bool ZipReader::Contains(std::string_view normalizedLowerPath) const
{
	return mEntries.find(std::string(normalizedLowerPath)) != mEntries.end();
}

bool ZipReader::ReadEntry(std::string_view normalizedLowerPath, std::vector<uint8_t>& outBytes) const
{
	auto it = mEntries.find(std::string(normalizedLowerPath));
	if (it == mEntries.end())
		return false;

	const auto& meta = it->second;
	FILE* fp = std::fopen(mArchivePath.c_str(), "rb");
	if (!fp) return false;

	uint8_t lfh[30];
	if (std::fseek(fp, static_cast<long>(meta.localHeaderOffset), SEEK_SET) != 0 ||
		std::fread(lfh, 1, sizeof(lfh), fp) != sizeof(lfh) ||
		ReadLE32(lfh) != 0x04034b50u)
	{
		std::fclose(fp);
		return false;
	}

	uint16_t nameLen = ReadLE16(lfh + 26);
	uint16_t extraLen = ReadLE16(lfh + 28);
	if (std::fseek(fp, static_cast<long>(meta.localHeaderOffset) + 30 + nameLen + extraLen, SEEK_SET) != 0)
	{
		std::fclose(fp);
		return false;
	}

	std::vector<uint8_t> compBuf(meta.compressedSize);
	if (meta.compressedSize > 0 && std::fread(compBuf.data(), 1, meta.compressedSize, fp) != meta.compressedSize)
	{
		std::fclose(fp);
		return false;
	}
	std::fclose(fp);

	if (meta.compressionMethod == 0)
	{
		outBytes = std::move(compBuf);
		return true;
	}
	if (meta.compressionMethod == 8)
	{
		outBytes.resize(meta.uncompressedSize);
		z_stream zs{};
		zs.next_in = compBuf.data();
		zs.avail_in = static_cast<uInt>(compBuf.size());
		zs.next_out = outBytes.data();
		zs.avail_out = static_cast<uInt>(outBytes.size());

		if (inflateInit2(&zs, -MAX_WBITS) != Z_OK)
			return false;

		int rc = inflate(&zs, Z_FINISH);
		inflateEnd(&zs);
		if (rc != Z_STREAM_END && !(meta.uncompressedSize == 0 && rc == Z_OK))
		{
			outBytes.clear();
			return false;
		}
		outBytes.resize(zs.total_out);
		return true;
	}
	return false;
}

std::vector<std::string> ZipReader::ListPaths() const
{
	std::vector<std::string> paths;
	paths.reserve(mEntries.size());
	for (const auto& [k, _] : mEntries)
		paths.push_back(k);
	std::sort(paths.begin(), paths.end());
	return paths;
}

} // namespace PvzMod
