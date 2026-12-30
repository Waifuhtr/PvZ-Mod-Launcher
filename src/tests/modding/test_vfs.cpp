#include <gtest/gtest.h>
#include "Modding/ModVfs.h"
#include "Modding/ImagePatcher.h"
#include "Modding/ZipReader.h"

#include <cstdio>
#include <filesystem>
#include <fstream>
#include <zlib.h>

namespace fs = std::filesystem;

namespace
{

// Minimal valid Stored ZIP writer for unit testing ZipReader & ModVfs::MountZip
void WriteTestZip(const fs::path& zipPath, const std::vector<std::pair<std::string, std::string>>& files)
{
	std::vector<uint8_t> out;
	auto push16 = [&](uint16_t v) { out.push_back(v & 0xFF); out.push_back((v >> 8) & 0xFF); };
	auto push32 = [&](uint32_t v) {
		out.push_back(v & 0xFF); out.push_back((v >> 8) & 0xFF);
		out.push_back((v >> 16) & 0xFF); out.push_back((v >> 24) & 0xFF);
	};

	struct Rec { std::string name; uint32_t crc; uint32_t size; uint32_t offset; };
	std::vector<Rec> recs;

	for (const auto& [name, content] : files)
	{
		uint32_t offset = static_cast<uint32_t>(out.size());
		uint32_t crc = static_cast<uint32_t>(crc32(0, reinterpret_cast<const Bytef*>(content.data()), static_cast<uInt>(content.size())));
		uint32_t sz = static_cast<uint32_t>(content.size());
		recs.push_back({name, crc, sz, offset});

		push32(0x04034b50u); // local file header
		push16(20); push16(0); push16(0); // stored
		push16(0); push16(0);
		push32(crc); push32(sz); push32(sz);
		push16(static_cast<uint16_t>(name.size())); push16(0);
		out.insert(out.end(), name.begin(), name.end());
		out.insert(out.end(), content.begin(), content.end());
	}

	uint32_t cdOffset = static_cast<uint32_t>(out.size());
	for (const auto& r : recs)
	{
		push32(0x02014b50u); // central dir header
		push16(20); push16(20); push16(0); push16(0);
		push16(0); push16(0);
		push32(r.crc); push32(r.size); push32(r.size);
		push16(static_cast<uint16_t>(r.name.size())); push16(0); push16(0);
		push16(0); push16(0); push32(0); push32(r.offset);
		out.insert(out.end(), r.name.begin(), r.name.end());
	}
	uint32_t cdSize = static_cast<uint32_t>(out.size()) - cdOffset;

	push32(0x06054b50u); // EOCD
	push16(0); push16(0);
	push16(static_cast<uint16_t>(recs.size()));
	push16(static_cast<uint16_t>(recs.size()));
	push32(cdSize); push32(cdOffset); push16(0);

	std::ofstream f(zipPath, std::ios::binary);
	f.write(reinterpret_cast<const char*>(out.data()), static_cast<std::streamsize>(out.size()));
}

} // namespace

TEST(ModVfsTest, OverlayOverridesByLoadOrderAndDetectsConflicts)
{
	fs::path tmp = fs::temp_directory_path() / "pvz_test_vfs_overlay";
	fs::remove_all(tmp);
	fs::create_directories(tmp / "modA" / "assets" / "images");
	fs::create_directories(tmp / "modB" / "assets" / "images");

	{
		std::ofstream(tmp / "modA" / "assets" / "images" / "Pea.png") << "FROM_MOD_A";
		std::ofstream(tmp / "modB" / "assets" / "images" / "pea.png") << "FROM_MOD_B";
	}

	auto& vfs = PvzMod::ModVfs::Instance();
	vfs.Clear();
	ASSERT_TRUE(vfs.MountDirectory("author.modA", (tmp / "modA").string()));
	ASSERT_TRUE(vfs.MountDirectory("author.modB", (tmp / "modB").string()));

	EXPECT_TRUE(vfs.IsModded("Images\\PEA.PNG"));
	EXPECT_EQ(vfs.GetWinningModId("images/pea.png"), "author.modB");

	auto bytes = vfs.OpenBytes("images/pea.png");
	ASSERT_NE(bytes, nullptr);
	std::string content(bytes->begin(), bytes->end());
	EXPECT_EQ(content, "FROM_MOD_B");

	auto conflicts = vfs.DetectConflicts();
	ASSERT_EQ(conflicts.size(), 1u);
	EXPECT_EQ(conflicts[0].virtualPath, "images/pea.png");
	EXPECT_EQ(conflicts[0].winnerModId, "author.modB");

	// Memory patch overrides everything
	vfs.RegisterMemoryFile("author.patcher", "images/pea.png", {'P', 'A', 'T', 'C', 'H'});
	auto patched = vfs.OpenBytes("images/pea.png");
	ASSERT_NE(patched, nullptr);
	EXPECT_EQ(std::string(patched->begin(), patched->end()), "PATCH");

	std::string h1 = vfs.ComputeProfileCacheHash("default");
	EXPECT_NE(h1, "vanilla");

	vfs.Clear();
	fs::remove_all(tmp);
}

TEST(ModVfsTest, ZipLayerReadsCaseInsensitiveAndBlocksTraversal)
{
	fs::path tmp = fs::temp_directory_path() / "pvz_test_zip";
	fs::remove_all(tmp);
	fs::create_directories(tmp);

	fs::path goodZip = tmp / "good.pvzmod";
	WriteTestZip(goodZip, {
		{"WrapperDir/manifest.json", R"({"UniqueID":"test.zipmod","Version":"1.0.0"})"},
		{"WrapperDir/assets/reanim/PeaShooterSingle.reanim", "<reanim/>"}
	});

	auto& vfs = PvzMod::ModVfs::Instance();
	vfs.Clear();
	ASSERT_TRUE(vfs.MountZip("test.zipmod", goodZip.string()));
	EXPECT_TRUE(vfs.IsModded("reanim/peashootersingle.reanim"));
	auto data = vfs.OpenBytes("REANIM\\PeaShooterSingle.reanim");
	ASSERT_NE(data, nullptr);
	EXPECT_EQ(std::string(data->begin(), data->end()), "<reanim/>");

	// Malicious ZIP-Slip archive must be rejected
	fs::path badZip = tmp / "evil.pvzmod";
	WriteTestZip(badZip, {
		{"../../etc/passwd", "hacked"}
	});
	PvzMod::ZipReader zr;
	std::string err;
	EXPECT_FALSE(zr.Open(badZip.string(), err));
	EXPECT_FALSE(err.empty());

	vfs.Clear();
	fs::remove_all(tmp);
}

TEST(ImagePatcherTest, BlendsTwoRegionsAndRoundTripsPng)
{
	PvzMod::RgbaImage base{4, 4, std::vector<uint8_t>(4 * 4 * 4, 0)};
	for (size_t i = 0; i < base.pixels.size(); i += 4)
	{
		base.pixels[i + 0] = 10;
		base.pixels[i + 1] = 20;
		base.pixels[i + 2] = 30;
		base.pixels[i + 3] = 255;
	}

	PvzMod::RgbaImage redPatch{2, 2, std::vector<uint8_t>(2 * 2 * 4, 0)};
	for (size_t i = 0; i < redPatch.pixels.size(); i += 4)
	{
		redPatch.pixels[i + 0] = 255;
		redPatch.pixels[i + 3] = 255;
	}

	ASSERT_TRUE(PvzMod::ImagePatcher::ApplyPatch(base, redPatch, {0, 0, 2, 2}, {2, 2, 2, 2}, PvzMod::PatchBlendMode::Replace));

	std::vector<uint8_t> encoded;
	ASSERT_TRUE(PvzMod::ImagePatcher::EncodePng(base, encoded));

	PvzMod::RgbaImage decoded;
	ASSERT_TRUE(PvzMod::ImagePatcher::DecodePng(encoded.data(), encoded.size(), decoded));
	EXPECT_EQ(decoded.width, 4);
	EXPECT_EQ(decoded.height, 4);
	// Top-left untouched
	EXPECT_EQ(decoded.pixels[0], 10);
	// Bottom-right patched to red
	size_t idx = (3 * 4 + 3) * 4;
	EXPECT_EQ(decoded.pixels[idx + 0], 255);
	EXPECT_EQ(decoded.pixels[idx + 1], 0);
	EXPECT_EQ(decoded.pixels[idx + 3], 255);
}
