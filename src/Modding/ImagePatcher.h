/*
 * PvZ-SMAPI (LawnLoader) — In-Memory PNG Texture Patcher (Content Patcher EditImage)
 * Allows multiple mods to patch non-overlapping regions or overlay/tint the same PNG without conflicts.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_IMAGEPATCHER_H
#define PVZP_MODDING_IMAGEPATCHER_H

#include <cstdint>
#include <vector>

namespace PvzMod
{

struct RgbaImage
{
	int width = 0;
	int height = 0;
	std::vector<uint8_t> pixels; // RGBA8888, size = width * height * 4

	bool Empty() const noexcept { return width <= 0 || height <= 0 || pixels.size() != static_cast<size_t>(width) * height * 4; }
};

enum class PatchBlendMode : uint8_t
{
	Replace, // overwrite target rect pixels directly
	Overlay  // Porter-Duff source-over alpha blend
};

struct ImageRect
{
	int x = 0;
	int y = 0;
	int w = 0;
	int h = 0;
};

class ImagePatcher
{
public:
	static bool DecodePng(const uint8_t* data, size_t size, RgbaImage& outImage);
	static bool EncodePng(const RgbaImage& image, std::vector<uint8_t>& outPng);

	static bool ApplyPatch(
		RgbaImage& target,
		const RgbaImage& source,
		ImageRect fromArea,
		ImageRect toArea,
		PatchBlendMode mode = PatchBlendMode::Overlay);

	static void ApplyTint(RgbaImage& target, ImageRect area, float rMul, float gMul, float bMul, float aMul = 1.0f);
};

} // namespace PvzMod

#endif // PVZP_MODDING_IMAGEPATCHER_H
