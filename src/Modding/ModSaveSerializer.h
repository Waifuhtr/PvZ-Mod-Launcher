/*
 * PvZ-SMAPI (LawnLoader) — Backwards-Compatible v4 TLV Mod Save Serializer
 * Writes SAVE4_CHUNK_MOD_METADATA (100) and SAVE4_CHUNK_MOD_DATA (101).
 * Vanilla PvZ-Portable safely skips unknown chunks in ReadChunkV4.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODSAVESERIALIZER_H
#define PVZP_MODDING_MODSAVESERIALIZER_H

#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>

namespace PvzMod
{

inline constexpr uint32_t kSaveChunkModMetadata = 100u;
inline constexpr uint32_t kSaveChunkModData = 101u;

struct SaveIdRemapTable
{
	// savedRuntimeId -> currentRuntimeId (-1 if mod/type no longer installed)
	std::unordered_map<int32_t, int32_t> seedRemap;
	std::unordered_map<int32_t, int32_t> zombieRemap;
	std::vector<std::string> missingMods;
};

class ModSaveSerializer
{
public:
	static std::vector<uint8_t> BuildMetadataChunk();
	static std::vector<uint8_t> BuildModDataChunk();

	static bool ParseMetadataChunk(const uint8_t* data, size_t size, SaveIdRemapTable& outRemap);
	static bool ParseModDataChunk(const uint8_t* data, size_t size);
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODSAVESERIALIZER_H
