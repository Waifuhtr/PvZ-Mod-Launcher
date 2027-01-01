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
#include "../Lawn/Plant.h"
#include "../PvzpLib/Definition.h"
#include "../PvzpLib/PvzpCommon.h"
#include "../PvzpLib/Reanimator.h"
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

Sexy::MemoryImage* ModAssetCache::GetSoftCircleImage()
{
	if (!gSexyAppBase) return nullptr;
	static constexpr const char* kCircleKey = "__internal_soft_circle_24x24__";
	if (auto it = mImages.find(kCircleKey); it != mImages.end())
		return it->second.get();

	constexpr int kSize = 24;
	auto bits = std::make_unique<uint32_t[]>(kSize * kSize + 1);
	const float half = (kSize - 1) * 0.5f;
	const float maxR = half - 0.5f;
	for (int y = 0; y < kSize; ++y)
	{
		for (int x = 0; x < kSize; ++x)
		{
			float dx = (static_cast<float>(x) - half) / maxR;
			float dy = (static_cast<float>(y) - half) / maxR;
			float d = std::sqrt(dx * dx + dy * dy);
			float alpha = 0.0f;
			if (d <= 0.72f) alpha = 1.0f;
			else if (d < 1.0f)
			{
				float t = (1.0f - d) / 0.28f;
				alpha = t * t * (3.0f - 2.0f * t);
			}
			uint32_t a = static_cast<uint32_t>(std::clamp(static_cast<int>(std::lround(alpha * 255.0f)), 0, 255));
			bits[y * kSize + x] = (a << 24) | 0x00FFFFFFu;
		}
	}
	auto img = std::make_unique<Sexy::MemoryImage>(gSexyAppBase);
	img->AdoptBits(std::move(bits), kSize, kSize, true);
	img->mHasAlpha = true;
	img->mHasTrans = true;
	Sexy::MemoryImage* raw = img.get();
	mImages[kCircleKey] = std::move(img);
	return raw;
}

void ModAssetCache::ApplyReanimParts(Reanimation* reanim, const PlantStatsRecord& rec)
{
	if (!reanim || (rec.reanimParts.empty() && rec.reanimShootParts.empty()))
		return;

	reanim->ClearModImageOverrides();
	auto applyMap = [this, reanim](const std::unordered_map<std::string, std::string>& partMap) {
		auto toLowerAscii = [](std::string_view sv) {
			std::string out;
			out.reserve(sv.size());
			for (char c : sv)
				out.push_back((c >= 'A' && c <= 'Z') ? static_cast<char>(c - 'A' + 'a') : c);
			return out;
		};
		auto toUpperAscii = [](std::string_view sv) {
			std::string out;
			out.reserve(sv.size());
			for (char c : sv)
				out.push_back((c >= 'a' && c <= 'z') ? static_cast<char>(c - 'a' + 'A') : c);
			return out;
		};

		for (const auto& [rawKey, rawPath] : partMap)
		{
			if (rawKey.empty()) continue;
			std::string lowPath = toLowerAscii(rawPath);
			bool hidePart = lowPath.empty() || lowPath == "hidden" || lowPath == "none";
			Sexy::MemoryImage* modImg = hidePart ? nullptr : GetOrLoadImage(rawPath);
			if (!hidePart && !modImg)
				continue;

			std::string cleanKey = rawKey;
			if (auto slash = cleanKey.find_last_of("/\\"); slash != std::string::npos)
				cleanKey = cleanKey.substr(slash + 1);
			if (cleanKey.size() > 4 && toLowerAscii(cleanKey.substr(cleanKey.size() - 4)) == ".png")
				cleanKey.resize(cleanKey.size() - 4);

			std::string upperKey = toUpperAscii(cleanKey);
			Sexy::Image* origImg = nullptr;
			std::vector<std::string> candidates;
			if (upperKey.rfind("IMAGE_", 0) == 0)
			{
				candidates.push_back(upperKey);
			}
			else
			{
				candidates.push_back("IMAGE_REANIM_" + upperKey);
				candidates.push_back("IMAGE_" + upperKey);
			}
			for (const auto& resId : candidates)
			{
				Sexy::Image* candidateImg = nullptr;
				if (DefinitionLoadImage(&candidateImg, resId) && candidateImg != nullptr)
				{
					origImg = candidateImg;
					break;
				}
			}

			if (origImg != nullptr)
			{
				reanim->SetModImageOverride(origImg, modImg);
			}

			if (reanim->TrackExists(rawKey.c_str()))
			{
				if (hidePart)
					reanim->AssignRenderGroupToTrack(rawKey.c_str(), RENDER_GROUP_HIDDEN);
				else
				{
					reanim->AssignRenderGroupToTrack(rawKey.c_str(), RENDER_GROUP_NORMAL);
					if (origImg == nullptr)
						reanim->SetModTrackImageOverride(rawKey.c_str(), modImg, true);
				}
			}
			else if (cleanKey != rawKey && reanim->TrackExists(cleanKey.c_str()))
			{
				if (hidePart)
					reanim->AssignRenderGroupToTrack(cleanKey.c_str(), RENDER_GROUP_HIDDEN);
				else
				{
					reanim->AssignRenderGroupToTrack(cleanKey.c_str(), RENDER_GROUP_NORMAL);
					if (origImg == nullptr)
						reanim->SetModTrackImageOverride(cleanKey.c_str(), modImg, true);
				}
			}
		}
	};

	applyMap(rec.reanimParts);
}

void ModAssetCache::ApplyReanimShootParts(Reanimation* reanim, const PlantStatsRecord& rec)
{
	if (!reanim || rec.reanimShootParts.empty())
		return;

	// Build merged map (base reanimParts overlaid with reanimShootParts) and apply cleanly
	PlantStatsRecord merged = rec;
	for (const auto& [k, v] : rec.reanimShootParts)
		merged.reanimParts[k] = v;
	ApplyReanimParts(reanim, merged);
}

void ModAssetCache::DrawAmbientDrips(
	Sexy::Graphics* g,
	uint32_t colorArgb,
	uint32_t tickCounter,
	uint32_t seedHash,
	float anchorX,
	float anchorY,
	float groundY)
{
	if (!g || colorArgb == 0u) return;
	Sexy::MemoryImage* circle = GetSoftCircleImage();
	if (!circle) return;

	const Sexy::Color baseCol = UnpackArgbFromRgba(colorArgb);
	const Sexy::Color darkCol(baseCol.mRed / 3, baseCol.mGreen / 2, baseCol.mBlue / 3, 255);
	const Sexy::Color hiCol(
		std::min(255, baseCol.mRed + 85),
		std::min(255, baseCol.mGreen + 70),
		std::min(255, baseCol.mBlue + 85),
		255);
	const Sexy::Rect src(0, 0, circle->mWidth, circle->mHeight);

	const bool prevColorize = g->GetColorizeImages();
	const Sexy::Color prevCol = g->GetColor();
	g->SetColorizeImages(true);

	// 3 staggered organic melting drops: form at chin/mouth, stretch, fall with gravity, splash on lawn
	static constexpr float kDropOffsetsX[3] = { 16.0f, 34.0f, 48.0f };
	static constexpr float kDropOffsetsY[3] = { 6.0f, 10.0f, 4.0f };
	static constexpr uint32_t kPeriods[3] = { 130u, 105u, 155u };

	for (int i = 0; i < 3; ++i)
	{
		const uint32_t period = kPeriods[i];
		const uint32_t phase = (tickCounter + seedHash * 29u + static_cast<uint32_t>(i * 47)) % period;
		const float t = static_cast<float>(phase) / static_cast<float>(period);

		const float startX = anchorX + kDropOffsetsX[i];
		const float startY = anchorY + kDropOffsetsY[i];
		const float fallDist = std::max(14.0f, groundY - startY);

		if (t < 0.36f)
		{
			// Hanging droplet swelling before detaching
			float grow = t / 0.36f;
			float w = 3.0f + grow * 3.8f;
			float h = 3.5f + grow * 6.5f;
			float dy = startY + grow * 5.0f;
			int a = static_cast<int>(150 + grow * 95);
			g->SetColor(Sexy::Color(darkCol.mRed, darkCol.mGreen, darkCol.mBlue, a));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.5f - 1.0f), static_cast<int>(dy - 1.0f), static_cast<int>(w + 2.0f), static_cast<int>(h + 2.0f)), src);
			g->SetColor(Sexy::Color(baseCol.mRed, baseCol.mGreen, baseCol.mBlue, a));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.5f), static_cast<int>(dy), static_cast<int>(w), static_cast<int>(h)), src);
			g->SetColor(Sexy::Color(hiCol.mRed, hiCol.mGreen, hiCol.mBlue, std::min(255, a)));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.25f), static_cast<int>(dy + h * 0.18f), std::max(2, static_cast<int>(w * 0.4f)), std::max(2, static_cast<int>(h * 0.35f))), src);
		}
		else if (t < 0.80f)
		{
			// Falling droplet accelerating downward
			float u = (t - 0.36f) / 0.44f;
			float dy = startY + 5.0f + (u * u) * (fallDist - 5.0f);
			float w = 5.4f - u * 1.1f;
			float h = 8.2f + u * 3.0f;
			g->SetColor(Sexy::Color(darkCol.mRed, darkCol.mGreen, darkCol.mBlue, 235));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.5f - 1.0f), static_cast<int>(dy - 1.0f), static_cast<int>(w + 2.0f), static_cast<int>(h + 2.0f)), src);
			g->SetColor(Sexy::Color(baseCol.mRed, baseCol.mGreen, baseCol.mBlue, 245));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.5f), static_cast<int>(dy), static_cast<int>(w), static_cast<int>(h)), src);
			g->SetColor(Sexy::Color(hiCol.mRed, hiCol.mGreen, hiCol.mBlue, 230));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - w * 0.2f), static_cast<int>(dy + h * 0.25f), std::max(2, static_cast<int>(w * 0.4f)), std::max(2, static_cast<int>(h * 0.3f))), src);
		}
		else
		{
			// Expanding acid sizzle puddle on lawn before fading out
			float s = (t - 0.80f) / 0.20f;
			float rw = 7.0f + s * 11.0f;
			float rh = 3.2f + s * 2.8f;
			int a = static_cast<int>((1.0f - s) * 210.0f);
			if (a > 8)
			{
				g->SetColor(Sexy::Color(baseCol.mRed, baseCol.mGreen, baseCol.mBlue, a));
				g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - rw * 0.5f), static_cast<int>(groundY - rh * 0.5f), static_cast<int>(rw), static_cast<int>(rh)), src);
				g->SetColor(Sexy::Color(hiCol.mRed, hiCol.mGreen, hiCol.mBlue, a));
				g->DrawImage(circle, Sexy::Rect(static_cast<int>(startX - rw * 0.25f), static_cast<int>(groundY - rh * 0.3f), std::max(2, static_cast<int>(rw * 0.5f)), std::max(2, static_cast<int>(rh * 0.45f))), src);
			}
		}
	}

	g->SetColorizeImages(prevColorize);
	g->SetColor(prevCol);
}

void ModAssetCache::DrawStatusBubbles(
	Sexy::Graphics* g,
	uint32_t colorArgb,
	uint32_t tickCounter,
	uint32_t seedHash,
	float centerX,
	float topY,
	float bottomY)
{
	if (!g || colorArgb == 0u) return;
	Sexy::MemoryImage* circle = GetSoftCircleImage();
	if (!circle) return;

	const Sexy::Color baseCol = UnpackArgbFromRgba(colorArgb);
	const Sexy::Color hiCol(
		std::min(255, baseCol.mRed + 95),
		std::min(255, baseCol.mGreen + 75),
		std::min(255, baseCol.mBlue + 95),
		255);
	const Sexy::Rect src(0, 0, circle->mWidth, circle->mHeight);

	const bool prevColorize = g->GetColorizeImages();
	const Sexy::Color prevCol = g->GetColor();
	g->SetColorizeImages(true);

	const float spanY = std::max(24.0f, bottomY - topY);
	// 4 fizzing acid bubbles rising & popping along zombie torso
	for (int i = 0; i < 4; ++i)
	{
		const uint32_t period = 65u + static_cast<uint32_t>(i * 19);
		const uint32_t phase = (tickCounter + seedHash * 17u + static_cast<uint32_t>(i * 31)) % period;
		const float t = static_cast<float>(phase) / static_cast<float>(period);
		const float sway = std::sin(t * 6.28318f + static_cast<float>(i) * 1.7f) * 4.5f;
		const float bx = centerX + (static_cast<float>(i) - 1.5f) * 11.0f + sway;
		const float by = bottomY - spanY * (0.20f + 0.65f * t);
		const float size = 4.5f + std::sin(t * 3.14159f) * 4.8f;
		const int alpha = static_cast<int>(std::sin(t * 3.14159f) * 215.0f);
		if (alpha > 10)
		{
			g->SetColor(Sexy::Color(baseCol.mRed, baseCol.mGreen, baseCol.mBlue, alpha));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(bx - size * 0.5f), static_cast<int>(by - size * 0.5f), std::max(2, static_cast<int>(size)), std::max(2, static_cast<int>(size))), src);
			g->SetColor(Sexy::Color(hiCol.mRed, hiCol.mGreen, hiCol.mBlue, std::min(255, alpha + 30)));
			g->DrawImage(circle, Sexy::Rect(static_cast<int>(bx - size * 0.25f), static_cast<int>(by - size * 0.30f), std::max(2, static_cast<int>(size * 0.42f)), std::max(2, static_cast<int>(size * 0.42f))), src);
		}
	}

	g->SetColorizeImages(prevColorize);
	g->SetColor(prevCol);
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
	img->mRenderFlags |= Sexy::RenderImageFlag_Mipmap;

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
	const bool prevFastStretch = g->GetFastStretch();
	const bool prevLinearBlend = g->GetLinearBlend();
	g->SetFastStretch(false);
	g->SetLinearBlend(true);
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
	g->SetFastStretch(prevFastStretch);
	g->SetLinearBlend(prevLinearBlend);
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
			const float sx = scaleX * g->mScaleX;
			const float sy = scaleY * g->mScaleY;
			const float dstW = 68.0f * sx;
			const float dstH = 68.0f * sy;
			Sexy::Rect dst(
				static_cast<int>(std::lround(x + 6.0f * sx)),
				static_cast<int>(std::lround(y + 2.0f * sy)),
				std::max(1, static_cast<int>(std::lround(dstW))),
				std::max(1, static_cast<int>(std::lround(dstH))));
			Sexy::Rect src(0, 0, icon->mWidth, icon->mHeight);
			g->DrawImage(icon, dst, src);
			return true;
		}
	}

	// 2. Render frame 0 of the plant's SpriteSheet (SeedPacketDrawSeed applies 0.5x -> ~36px icon)
	if (rec.spriteSheet.Valid())
	{
		const int refW = rec.spriteSheet.drawWidth > 0 ? rec.spriteSheet.drawWidth : rec.spriteSheet.frameWidth;
		const int refH = rec.spriteSheet.drawHeight > 0 ? rec.spriteSheet.drawHeight : rec.spriteSheet.frameHeight;
		float fitScale = 72.0f / static_cast<float>(std::max(refW, refH));
		return DrawSpriteSheetFrame(g, rec.spriteSheet, "idle", 0, x + 4.0f * g->mScaleX, y + 2.0f * g->mScaleY, fitScale * scaleX, fitScale * scaleY);
	}

	// 3. Reanim-based custom plant without dedicated packet icon: draw live reanim base frame with parts applied
	if (rec.UsesModReanim())
	{
		const PlantDefinition& def = GetPlantDefinition(static_cast<SeedType>(rec.seedType));
		if (def.mReanimationType != ReanimationType::REANIM_NONE)
		{
			Reanimation aReanim;
			aReanim.ReanimationInitializeType(x, y, def.mReanimationType);
			if (aReanim.TrackExists("anim_full_idle"))
				aReanim.SetFramesForLayer("anim_full_idle");
			else if (aReanim.TrackExists("anim_idle"))
				aReanim.SetFramesForLayer("anim_idle");
			ApplyReanimParts(&aReanim, rec);
			if (g->GetColorizeImages())
				aReanim.mColorOverride = g->GetColor();
			aReanim.OverrideScale(scaleX * g->mScaleX, scaleY * g->mScaleY);
			aReanim.Draw(g);
			return true;
		}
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
