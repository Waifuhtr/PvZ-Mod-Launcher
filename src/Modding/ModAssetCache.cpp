/*
 * PvZ-SMAPI (LawnLoader) — VFS Texture, SpriteSheet Animation & Custom Audio Cache Implementation
 * Compiled only in full game builds (not headless unit tests).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_HEADLESS_TEST

#include "ModAssetCache.h"
#include "ImagePatcher.h"
#include "ModLogger.h"
#include "ModVfs.h"

#include "../LawnApp.h"
#include "../PvzpLib/PvzpCommon.h"
#include "graphics/Color.h"
#include "graphics/Graphics.h"
#include "graphics/MemoryImage.h"
#include "sound/SoundManager.h"

#include <algorithm>
#include <cmath>
#include <vector>

namespace PvzMod
{

namespace
{
std::string StripAudioExtension(std::string path)
{
	static constexpr std::string_view kExts[] = {".wav", ".ogg", ".mp3", ".au"};
	std::string low = path;
	for (char& c : low)
		if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
	for (auto ext : kExts)
	{
		if (low.ends_with(ext))
			return path.substr(0, path.size() - ext.size());
	}
	return path;
}

Sexy::Color UnpackArgbFromRgba(uint32_t rgba)
{
	int a = static_cast<int>((rgba >> 24) & 0xFF);
	int r = static_cast<int>((rgba >> 16) & 0xFF);
	int g = static_cast<int>((rgba >> 8) & 0xFF);
	int b = static_cast<int>(rgba & 0xFF);
	if (a == 0 && rgba != 0) a = 255;
	return Sexy::Color(r, g, b, a);
}
} // namespace

ModAssetCache& ModAssetCache::Instance()
{
	static ModAssetCache sInstance;
	return sInstance;
}

void ModAssetCache::Clear()
{
	mImages.clear();
	mFailedImages.clear();
	mDirectSoundIds.clear();
}

Sexy::MemoryImage* ModAssetCache::GetWhitePixel()
{
	if (!gSexyAppBase) return nullptr;
	static constexpr const char* kWhiteKey = "__internal_white_4x4__";
	if (auto it = mImages.find(kWhiteKey); it != mImages.end())
		return it->second.get();

	auto bits = std::make_unique<uint32_t[]>(16 + 1);
	for (size_t i = 0; i < 16; ++i) bits[i] = 0xFFFFFFFFu;
	auto img = std::make_unique<Sexy::MemoryImage>(gSexyAppBase);
	img->AdoptBits(std::move(bits), 4, 4, true);
	img->mHasAlpha = true;
	img->mHasTrans = false;
	Sexy::MemoryImage* raw = img.get();
	mImages[kWhiteKey] = std::move(img);
	return raw;
}

Sexy::MemoryImage* ModAssetCache::GetOrLoadImage(std::string_view vfsPath)
{
	if (vfsPath.empty() || !gSexyAppBase) return nullptr;

	std::string key = ModVfs::NormalizeVirtualPath(vfsPath);
	if (key.empty()) return nullptr;

	if (auto it = mImages.find(key); it != mImages.end())
		return it->second.get();
	if (mFailedImages.count(key))
		return nullptr;

	auto bytes = ModVfs::Instance().OpenBytes(key);
	if (!bytes || bytes->empty())
	{
		mFailedImages[key] = true;
		ModLogger::Instance().Warn("AssetCache", "VFS image not found: " + key);
		return nullptr;
	}

	RgbaImage decoded;
	if (!ImagePatcher::DecodePng(bytes->data(), bytes->size(), decoded) || decoded.Empty())
	{
		mFailedImages[key] = true;
		ModLogger::Instance().Warn("AssetCache", "Failed to decode PNG: " + key);
		return nullptr;
	}

	const size_t pixelCount = static_cast<size_t>(decoded.width) * static_cast<size_t>(decoded.height);
	auto argb = std::make_unique<uint32_t[]>(pixelCount + 1);
	for (size_t i = 0; i < pixelCount; ++i)
	{
		const uint8_t r = decoded.pixels[i * 4 + 0];
		const uint8_t g = decoded.pixels[i * 4 + 1];
		const uint8_t b = decoded.pixels[i * 4 + 2];
		const uint8_t a = decoded.pixels[i * 4 + 3];
		argb[i] = (static_cast<uint32_t>(a) << 24) |
			(static_cast<uint32_t>(r) << 16) |
			(static_cast<uint32_t>(g) << 8) |
			static_cast<uint32_t>(b);
	}

	auto img = std::make_unique<Sexy::MemoryImage>(gSexyAppBase);
	img->AdoptBits(std::move(argb), decoded.width, decoded.height, true);
	img->mHasAlpha = true;
	img->mHasTrans = true;

	Sexy::MemoryImage* rawPtr = img.get();
	mImages[key] = std::move(img);
	return rawPtr;
}

bool ModAssetCache::DrawSpriteSheetFrame(
	Sexy::Graphics* g,
	const SpriteSheetSpec& spec,
	std::string_view clipName,
	uint32_t ageTicks,
	float x,
	float y,
	float scaleX,
	float scaleY,
	bool mirror,
	uint32_t tintRgba,
	bool flashWhite,
	int flashAlpha)
{
	if (!g || !spec.Valid()) return false;
	Sexy::MemoryImage* img = GetOrLoadImage(spec.imagePath);
	if (!img) return false;

	const int fw = spec.frameWidth;
	const int fh = spec.frameHeight;
	const int cols = std::max(1, img->mWidth / fw);
	const int rows = std::max(1, img->mHeight / fh);
	const int totalFrames = cols * rows;

	int frameIndex = 0;
	const SpriteAnimClip* activeClip = nullptr;
	if (!clipName.empty())
	{
		if (auto it = spec.clips.find(std::string(clipName)); it != spec.clips.end() && !it->second.frames.empty())
			activeClip = &it->second;
	}
	if (!activeClip && !spec.clips.empty())
	{
		if (auto it = spec.clips.find("idle"); it != spec.clips.end() && !it->second.frames.empty())
			activeClip = &it->second;
		else if (auto it2 = spec.clips.find("walk"); it2 != spec.clips.end() && !it2->second.frames.empty())
			activeClip = &it2->second;
		else
			activeClip = &spec.clips.begin()->second;
	}

	if (activeClip && !activeClip->frames.empty())
	{
		float fps = activeClip->fps > 0.1f ? activeClip->fps : 8.0f;
		// Game ticks at 100 Hz
		size_t step = static_cast<size_t>((static_cast<double>(ageTicks) * fps) / 100.0);
		size_t idx = activeClip->loop
			? (step % activeClip->frames.size())
			: std::min(step, activeClip->frames.size() - 1);
		frameIndex = activeClip->frames[idx];
	}
	else if (totalFrames > 1)
	{
		frameIndex = static_cast<int>((ageTicks / 12u) % static_cast<uint32_t>(totalFrames));
	}

	frameIndex = std::clamp(frameIndex, 0, totalFrames - 1);
	const int col = frameIndex % cols;
	const int row = frameIndex / cols;
	Sexy::Rect srcRect(col * fw, row * fh, fw, fh);

	const float effScaleX = std::abs(scaleX * g->mScaleX);
	const float effScaleY = std::abs(scaleY * g->mScaleY);
	const float baseW = (spec.drawWidth > 0) ? static_cast<float>(spec.drawWidth) : static_cast<float>(fw);
	const float baseH = (spec.drawHeight > 0) ? static_cast<float>(spec.drawHeight) : static_cast<float>(fh);
	const float drawW = baseW * effScaleX;
	const float drawH = baseH * effScaleY;
	const float drawX = x + static_cast<float>(spec.offsetX) * effScaleX;
	const float drawY = y + static_cast<float>(spec.offsetY) * effScaleY;
	Sexy::Rect dstRect(
		static_cast<int>(std::lround(drawX)),
		static_cast<int>(std::lround(drawY)),
		std::max(1, static_cast<int>(std::lround(drawW))),
		std::max(1, static_cast<int>(std::lround(drawH))));

	const bool prevColorize = g->GetColorizeImages();
	const Sexy::Color prevColor = g->GetColor();
	if (tintRgba != 0xFFFFFFFFu && tintRgba != 0u)
	{
		g->SetColorizeImages(true);
		g->SetColor(UnpackArgbFromRgba(tintRgba));
	}

	g->DrawImageMirror(img, dstRect, srcRect, mirror);

	if (flashWhite && flashAlpha > 0)
	{
		g->SetDrawMode(Sexy::Graphics::DRAWMODE_ADDITIVE);
		g->SetColorizeImages(true);
		g->SetColor(Sexy::Color(255, 255, 255, std::clamp(flashAlpha, 0, 255)));
		g->DrawImageMirror(img, dstRect, srcRect, mirror);
		g->SetDrawMode(Sexy::Graphics::DRAWMODE_NORMAL);
	}

	g->SetColorizeImages(prevColorize);
	g->SetColor(prevColor);
	return true;
}

bool ModAssetCache::DrawCustomPlantIcon(
	Sexy::Graphics* g,
	const PlantStatsRecord& rec,
	float x,
	float y,
	float scaleX,
	float scaleY)
{
	if (!g) return false;

	// 1. Dedicated packet icon PNG if provided (SeedPacketDrawSeed already applies 0.5x scale)
	if (!rec.packetIconPath.empty())
	{
		if (Sexy::MemoryImage* icon = GetOrLoadImage(rec.packetIconPath))
		{
			const float dstW = 80.0f * scaleX * g->mScaleX;
			const float dstH = 80.0f * scaleY * g->mScaleY;
			Sexy::Rect dst(
				static_cast<int>(std::lround(x)),
				static_cast<int>(std::lround(y)),
				static_cast<int>(std::lround(dstW)),
				static_cast<int>(std::lround(dstH)));
			Sexy::Rect src(0, 0, icon->mWidth, icon->mHeight);
			g->DrawImage(icon, dst, src);
			return true;
		}
	}

	// 2. Otherwise render frame 0 of the plant's SpriteSheet (SeedPacketDrawSeed applies 0.5x -> ~42px icon)
	if (rec.spriteSheet.Valid())
	{
		const int refW = rec.spriteSheet.drawWidth > 0 ? rec.spriteSheet.drawWidth : rec.spriteSheet.frameWidth;
		const int refH = rec.spriteSheet.drawHeight > 0 ? rec.spriteSheet.drawHeight : rec.spriteSheet.frameHeight;
		float fitScale = 84.0f / static_cast<float>(std::max(refW, refH));
		return DrawSpriteSheetFrame(g, rec.spriteSheet, "idle", 0, x, y, fitScale * scaleX, fitScale * scaleY);
	}

	return false;
}

bool ModAssetCache::DrawCustomZombieIcon(
	Sexy::Graphics* g,
	const ZombieStatsRecord& rec,
	float x,
	float y,
	float scaleX,
	float scaleY)
{
	if (!g || !rec.spriteSheet.Valid()) return false;
	const int refW = rec.spriteSheet.drawWidth > 0 ? rec.spriteSheet.drawWidth : rec.spriteSheet.frameWidth;
	const int refH = rec.spriteSheet.drawHeight > 0 ? rec.spriteSheet.drawHeight : rec.spriteSheet.frameHeight;
	float fitScale = 68.0f / static_cast<float>(std::max(refW, refH));
	return DrawSpriteSheetFrame(g, rec.spriteSheet, "walk", 0, x, y, fitScale * scaleX, fitScale * scaleY, false, rec.tintRgba);
}

bool ModAssetCache::DrawVfsImage(
	Sexy::Graphics* g,
	std::string_view vfsPath,
	int32_t dstX,
	int32_t dstY,
	int32_t dstW,
	int32_t dstH)
{
	if (!g) return false;
	Sexy::MemoryImage* img = GetOrLoadImage(vfsPath);
	if (!img) return false;
	int w = dstW > 0 ? dstW : img->mWidth;
	int h = dstH > 0 ? dstH : img->mHeight;
	Sexy::Rect dst(dstX, dstY, w, h);
	Sexy::Rect src(0, 0, img->mWidth, img->mHeight);
	g->DrawImage(img, dst, src);
	return true;
}

bool ModAssetCache::PlaySound(std::string_view soundIdOrPath)
{
	if (soundIdOrPath.empty() || !gLawnApp || !gLawnApp->mSoundManager)
		return false;

	// 1. Check registered custom audio ID (e.g. "builtin.hybrid:laser_zap")
	if (auto* custom = ModRegistry::Instance().FindAudio(soundIdOrPath))
	{
		if (custom->nativeSoundId < 0 && !custom->virtualPath.empty())
		{
			std::string stem = StripAudioExtension(ModVfs::NormalizeVirtualPath(custom->virtualPath));
			custom->nativeSoundId = gLawnApp->mSoundManager->LoadSound(stem);
			if (custom->nativeSoundId < 0)
			{
				ModLogger::Instance().Warn("AudioCache", "Failed to load mod sound: " + custom->virtualPath);
				return false;
			}
		}
		if (custom->nativeSoundId >= 0)
		{
			gLawnApp->PlaySample(custom->nativeSoundId);
			return true;
		}
		return false;
	}

	// 2. Direct VFS sound path fallback (e.g. "sounds/laser.wav")
	std::string key = StripAudioExtension(ModVfs::NormalizeVirtualPath(soundIdOrPath));
	if (key.empty()) return false;
	auto it = mDirectSoundIds.find(key);
	intptr_t sfxId = -1;
	if (it != mDirectSoundIds.end())
	{
		sfxId = it->second;
	}
	else
	{
		sfxId = gLawnApp->mSoundManager->LoadSound(key);
		mDirectSoundIds[key] = sfxId;
	}
	if (sfxId >= 0)
	{
		gLawnApp->PlaySample(sfxId);
		return true;
	}
	return false;
}

} // namespace PvzMod

#endif // PVZP_MODDING_HEADLESS_TEST
