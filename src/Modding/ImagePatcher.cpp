/*
 * PvZ-SMAPI (LawnLoader) — In-Memory PNG Texture Patcher Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ImagePatcher.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <png.h>

namespace PvzMod
{

namespace
{
struct PngMemReader
{
	const uint8_t* data;
	size_t size;
	size_t offset;
};

void PngReadCallback(png_structp pngPtr, png_bytep outBytes, png_size_t byteCount)
{
	auto* reader = static_cast<PngMemReader*>(png_get_io_ptr(pngPtr));
	if (!reader || reader->offset + byteCount > reader->size)
	{
		png_error(pngPtr, "Unexpected EOF reading PNG from memory");
		return;
	}
	std::memcpy(outBytes, reader->data + reader->offset, byteCount);
	reader->offset += byteCount;
}

void PngWriteCallback(png_structp pngPtr, png_bytep data, png_size_t length)
{
	auto* out = static_cast<std::vector<uint8_t>*>(png_get_io_ptr(pngPtr));
	out->insert(out->end(), data, data + length);
}

void PngFlushCallback(png_structp) {}
} // namespace

bool ImagePatcher::DecodePng(const uint8_t* data, size_t size, RgbaImage& outImage)
{
	if (!data || size < 8 || png_sig_cmp(data, 0, 8) != 0)
		return false;

	png_structp pngPtr = png_create_read_struct(PNG_LIBPNG_VER_STRING, nullptr, nullptr, nullptr);
	if (!pngPtr) return false;
	png_infop infoPtr = png_create_info_struct(pngPtr);
	if (!infoPtr)
	{
		png_destroy_read_struct(&pngPtr, nullptr, nullptr);
		return false;
	}

	if (setjmp(png_jmpbuf(pngPtr)))
	{
		png_destroy_read_struct(&pngPtr, &infoPtr, nullptr);
		return false;
	}

	PngMemReader reader{data, size, 0};
	png_set_read_fn(pngPtr, &reader, PngReadCallback);
	png_read_info(pngPtr, infoPtr);

	png_uint_32 w = png_get_image_width(pngPtr, infoPtr);
	png_uint_32 h = png_get_image_height(pngPtr, infoPtr);
	int colorType = png_get_color_type(pngPtr, infoPtr);
	int bitDepth = png_get_bit_depth(pngPtr, infoPtr);

	if (w == 0 || h == 0 || w > 8192 || h > 8192)
	{
		png_destroy_read_struct(&pngPtr, &infoPtr, nullptr);
		return false;
	}

	if (bitDepth == 16) png_set_strip_16(pngPtr);
	if (colorType == PNG_COLOR_TYPE_PALETTE) png_set_palette_to_rgb(pngPtr);
	if (colorType == PNG_COLOR_TYPE_GRAY && bitDepth < 8) png_set_expand_gray_1_2_4_to_8(pngPtr);
	if (png_get_valid(pngPtr, infoPtr, PNG_INFO_tRNS)) png_set_tRNS_to_alpha(pngPtr);
	if (colorType == PNG_COLOR_TYPE_RGB || colorType == PNG_COLOR_TYPE_GRAY || colorType == PNG_COLOR_TYPE_PALETTE)
		png_set_filler(pngPtr, 0xFF, PNG_FILLER_AFTER);
	if (colorType == PNG_COLOR_TYPE_GRAY || colorType == PNG_COLOR_TYPE_GRAY_ALPHA)
		png_set_gray_to_rgb(pngPtr);

	png_read_update_info(pngPtr, infoPtr);

	outImage.width = static_cast<int>(w);
	outImage.height = static_cast<int>(h);
	outImage.pixels.resize(static_cast<size_t>(w) * h * 4);

	std::vector<png_bytep> rowPtrs(h);
	for (png_uint_32 y = 0; y < h; ++y)
		rowPtrs[y] = outImage.pixels.data() + static_cast<size_t>(y) * w * 4;

	png_read_image(pngPtr, rowPtrs.data());
	png_destroy_read_struct(&pngPtr, &infoPtr, nullptr);
	return true;
}

bool ImagePatcher::EncodePng(const RgbaImage& image, std::vector<uint8_t>& outPng)
{
	if (image.Empty()) return false;
	outPng.clear();

	png_structp pngPtr = png_create_write_struct(PNG_LIBPNG_VER_STRING, nullptr, nullptr, nullptr);
	if (!pngPtr) return false;
	png_infop infoPtr = png_create_info_struct(pngPtr);
	if (!infoPtr)
	{
		png_destroy_write_struct(&pngPtr, nullptr);
		return false;
	}

	if (setjmp(png_jmpbuf(pngPtr)))
	{
		png_destroy_write_struct(&pngPtr, &infoPtr);
		outPng.clear();
		return false;
	}

	png_set_write_fn(pngPtr, &outPng, PngWriteCallback, PngFlushCallback);
	png_set_IHDR(pngPtr, infoPtr,
		static_cast<png_uint_32>(image.width),
		static_cast<png_uint_32>(image.height),
		8, PNG_COLOR_TYPE_RGBA,
		PNG_INTERLACE_NONE, PNG_COMPRESSION_TYPE_DEFAULT, PNG_FILTER_TYPE_DEFAULT);
	png_write_info(pngPtr, infoPtr);

	std::vector<png_const_bytep> rowPtrs(static_cast<size_t>(image.height));
	for (int y = 0; y < image.height; ++y)
		rowPtrs[static_cast<size_t>(y)] = image.pixels.data() + static_cast<size_t>(y) * image.width * 4;

	png_write_image(pngPtr, const_cast<png_bytepp>(rowPtrs.data()));
	png_write_end(pngPtr, nullptr);
	png_destroy_write_struct(&pngPtr, &infoPtr);
	return true;
}

bool ImagePatcher::ApplyPatch(
	RgbaImage& target,
	const RgbaImage& source,
	ImageRect fromArea,
	ImageRect toArea,
	PatchBlendMode mode)
{
	if (target.Empty() || source.Empty()) return false;

	if (fromArea.w <= 0) fromArea.w = source.width - fromArea.x;
	if (fromArea.h <= 0) fromArea.h = source.height - fromArea.y;
	if (toArea.w <= 0) toArea.w = fromArea.w;
	if (toArea.h <= 0) toArea.h = fromArea.h;

	int copyW = std::min({fromArea.w, toArea.w, source.width - fromArea.x, target.width - toArea.x});
	int copyH = std::min({fromArea.h, toArea.h, source.height - fromArea.y, target.height - toArea.y});
	if (copyW <= 0 || copyH <= 0) return false;

	for (int dy = 0; dy < copyH; ++dy)
	{
		int sy = fromArea.y + dy;
		int ty = toArea.y + dy;
		if (sy < 0 || ty < 0) continue;

		for (int dx = 0; dx < copyW; ++dx)
		{
			int sx = fromArea.x + dx;
			int tx = toArea.x + dx;
			if (sx < 0 || tx < 0) continue;

			const uint8_t* sp = source.pixels.data() + (static_cast<size_t>(sy) * source.width + sx) * 4;
			uint8_t* dp = target.pixels.data() + (static_cast<size_t>(ty) * target.width + tx) * 4;

			if (mode == PatchBlendMode::Replace)
			{
				dp[0] = sp[0];
				dp[1] = sp[1];
				dp[2] = sp[2];
				dp[3] = sp[3];
			}
			else
			{
				float sa = sp[3] / 255.0f;
				float da = dp[3] / 255.0f;
				float outA = sa + da * (1.0f - sa);
				if (outA <= 0.0001f)
				{
					dp[0] = dp[1] = dp[2] = dp[3] = 0;
				}
				else
				{
					for (int c = 0; c < 3; ++c)
					{
						float sc = sp[c] / 255.0f;
						float dc = dp[c] / 255.0f;
						float oc = (sc * sa + dc * da * (1.0f - sa)) / outA;
						dp[c] = static_cast<uint8_t>(std::clamp(std::lround(oc * 255.0f), 0l, 255l));
					}
					dp[3] = static_cast<uint8_t>(std::clamp(std::lround(outA * 255.0f), 0l, 255l));
				}
			}
		}
	}
	return true;
}

void ImagePatcher::ApplyTint(RgbaImage& target, ImageRect area, float rMul, float gMul, float bMul, float aMul)
{
	if (target.Empty()) return;
	if (area.w <= 0) area.w = target.width - area.x;
	if (area.h <= 0) area.h = target.height - area.y;

	int x0 = std::max(0, area.x);
	int y0 = std::max(0, area.y);
	int x1 = std::min(target.width, area.x + area.w);
	int y1 = std::min(target.height, area.y + area.h);

	for (int y = y0; y < y1; ++y)
	{
		for (int x = x0; x < x1; ++x)
		{
			uint8_t* p = target.pixels.data() + (static_cast<size_t>(y) * target.width + x) * 4;
			p[0] = static_cast<uint8_t>(std::clamp(std::lround(p[0] * rMul), 0l, 255l));
			p[1] = static_cast<uint8_t>(std::clamp(std::lround(p[1] * gMul), 0l, 255l));
			p[2] = static_cast<uint8_t>(std::clamp(std::lround(p[2] * bMul), 0l, 255l));
			p[3] = static_cast<uint8_t>(std::clamp(std::lround(p[3] * aMul), 0l, 255l));
		}
	}
}

} // namespace PvzMod
