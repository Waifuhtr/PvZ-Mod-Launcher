/*
 * PvZ-SMAPI (LawnLoader) — VFS Texture, SpriteSheet Animation & Custom Audio Cache
 * Loads mod PNG textures into OpenGL ES 2.0 MemoryImages and mod WAV/OGG audio into SDLSoundManager.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODASSETCACHE_H
#define PVZP_MODDING_MODASSETCACHE_H

#include "ModRegistry.h"

#include <cstdint>
#include <memory>
#include <string>
#include <string_view>
#include <unordered_map>

class Reanimation;
namespace Sexy
{
class Graphics;
class MemoryImage;
}

namespace PvzMod
{

class ModAssetCache
{
public:
	static ModAssetCache& Instance();

	// Releases all cached GPU MemoryImages and resets audio IDs (call on shutdown / hot reload)
	void Clear();

	// Decodes a PNG from ModVfs (once) into a Sexy::MemoryImage with full 32-bit ARGB alpha
	Sexy::MemoryImage* GetOrLoadImage(std::string_view vfsPath);

	// 4x4 opaque white MemoryImage for rotated localized UI plaques
	Sexy::MemoryImage* GetWhitePixel();

	// 24x24 smooth anti-aliased white disc for live acid drips & status bubbles
	Sexy::MemoryImage* GetSoftCircleImage();

	// Applies PlantStatsRecord::reanimParts overrides (both original part-image and track matches) to a Reanimation
	void ApplyReanimParts(Reanimation* reanim, const PlantStatsRecord& rec);

	// Applies base reanimParts layered with PlantStatsRecord::reanimShootParts while firing (e.g. open monster roar jaw)
	void ApplyReanimShootParts(Reanimation* reanim, const PlantStatsRecord& rec);

	// Renders smooth live melting/dripping droplets for plants with ambientDripColor
	void DrawAmbientDrips(
		Sexy::Graphics* g,
		uint32_t colorArgb,
		uint32_t tickCounter,
		uint32_t seedHash,
		float anchorX,
		float anchorY,
		float groundY);

	// Renders live acid/poison/burn fizzing bubbles & melt drips over a status-affected zombie
	void DrawStatusBubbles(
		Sexy::Graphics* g,
		uint32_t colorArgb,
		uint32_t tickCounter,
		uint32_t seedHash,
		float centerX,
		float topY,
		float bottomY);

	// Draws a single frame from a SpriteSheetSpec clip at (x, y) with optional tint/mirror/scale
	bool DrawSpriteSheetFrame(
		Sexy::Graphics* g,
		const SpriteSheetSpec& spec,
		std::string_view clipName,
		uint32_t ageTicks,
		float x,
		float y,
		float scaleX = 1.0f,
		float scaleY = 1.0f,
		bool mirror = false,
		uint32_t tintRgba = 0xFFFFFFFFu,
		bool flashWhite = false,
		int flashAlpha = 0);

	// Draws a custom plant's packet icon (packetIconPath or first frame of spriteSheet) inside a seed packet
	bool DrawCustomPlantIcon(
		Sexy::Graphics* g,
		const PlantStatsRecord& rec,
		float x,
		float y,
		float scaleX = 1.0f,
		float scaleY = 1.0f);

	// Draws a custom zombie preview portrait (for Almanac thumbnails)
	bool DrawCustomZombieIcon(
		Sexy::Graphics* g,
		const ZombieStatsRecord& rec,
		float x,
		float y,
		float scaleX = 1.0f,
		float scaleY = 1.0f);

	// Draws an arbitrary VFS PNG image at destination rect
	bool DrawVfsImage(
		Sexy::Graphics* g,
		std::string_view vfsPath,
		int32_t dstX,
		int32_t dstY,
		int32_t dstW,
		int32_t dstH);

	// Resolves a namespaced audio ID or direct VFS sound path and plays it via SDLSoundManager
	bool PlaySound(std::string_view soundIdOrPath);

private:
	ModAssetCache() = default;

	std::unordered_map<std::string, std::unique_ptr<Sexy::MemoryImage>> mImages;
	std::unordered_map<std::string, bool> mFailedImages;
	std::unordered_map<std::string, intptr_t> mDirectSoundIds;
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODASSETCACHE_H
