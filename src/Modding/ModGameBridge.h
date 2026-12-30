/*
 * PvZ-SMAPI (LawnLoader) — Game-Side Runtime Bridge Interface
 * Decouples headless C++ unit tests from SDL3/Board while giving full live control in game builds.
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODGAMEBRIDGE_H
#define PVZP_MODDING_MODGAMEBRIDGE_H

#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace PvzMod
{

struct LivePlantView
{
	uint32_t id = 0;
	int32_t seedType = -1;
	int32_t col = 0;
	int32_t row = 0;
	int32_t x = 0;
	int32_t y = 0;
	int32_t health = 0;
	int32_t maxHealth = 0;
	bool asleep = false;
	bool dead = false;
};

struct LiveZombieView
{
	uint32_t id = 0;
	int32_t zombieType = -1;
	int32_t row = 0;
	float x = 0.0f;
	float y = 0.0f;
	int32_t bodyHealth = 0;
	int32_t bodyMaxHealth = 0;
	int32_t helmHealth = 0;
	int32_t shieldHealth = 0;
	bool chilled = false;
	bool frozen = false;
	bool buttered = false;
	bool mindControlled = false;
	bool dead = false;
};

struct LiveBoardState
{
	bool active = false;
	int32_t level = 1;
	int32_t sun = 0;
	int32_t currentWave = 0;
	int32_t totalWaves = 0;
	int32_t background = 0;
	int32_t gameMode = 0;
	bool paused = false;
	float speedMultiplier = 1.0f;
	std::string stageName = "Day";
};

class IModGameBridge
{
public:
	virtual ~IModGameBridge() = default;

	virtual LiveBoardState GetBoardState() const = 0;
	virtual bool AddSun(int32_t delta) = 0;
	virtual bool SetSun(int32_t value) = 0;
	virtual bool SetGameSpeed(float mult) = 0;
	virtual float GetGameSpeed() const = 0;
	virtual void SetViewportMode(int32_t mode) = 0; // 0=4:3, 1=Stretch/Fill, 2=Widescreen
	virtual void DisplayAdvice(std::string_view text) = 0;
	virtual void ShakeBoard(int32_t x, int32_t y) = 0;

	virtual std::vector<LivePlantView> GetPlants() const = 0;
	virtual std::vector<LiveZombieView> GetZombies() const = 0;
	virtual std::vector<LiveZombieView> GetZombiesInRow(int32_t row) const = 0;

	virtual uint32_t SpawnPlant(int32_t seedType, int32_t col, int32_t row) = 0;
	virtual uint32_t SpawnZombie(int32_t zombieType, int32_t row) = 0;
	virtual bool SpawnProjectile(int32_t projType, int32_t x, int32_t y, int32_t row) = 0;
	virtual bool DamageZombie(uint32_t zombieId, int32_t damage, uint32_t damageFlags) = 0;
	virtual bool HealPlant(uint32_t plantId, int32_t amount) = 0;
	virtual bool KillPlant(uint32_t plantId) = 0;
	virtual int32_t CollectAllCoinsAndSun(int32_t minAgeTicks) = 0;
	virtual int32_t KillAllZombies() = 0;
	virtual bool WinLevel() = 0;

	virtual bool PlaySound(std::string_view soundId) = 0;
	virtual bool PlayCustomMusic(std::string_view musicId) = 0;
	virtual void SetGameString(std::string_view key, std::string_view value) = 0;

	// Immediate-mode 2D draw helpers (valid during BoardPostDraw / HudDraw)
	virtual void DrawFillRect(int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) = 0;
	virtual void DrawRect(int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) = 0;
	virtual void DrawLine(int32_t x1, int32_t y1, int32_t x2, int32_t y2, uint32_t rgba) = 0;
	virtual void DrawText(std::string_view text, int32_t x, int32_t y, uint32_t rgba) = 0;
	virtual void DrawHealthBar(int32_t x, int32_t y, int32_t w, int32_t h, float ratio, uint32_t fgRgba, uint32_t bgRgba) = 0;
	virtual void DrawVfsImage(std::string_view vfsPath, int32_t x, int32_t y, int32_t srcX, int32_t srcY, int32_t srcW, int32_t srcH) = 0;
};

// Global bridge accessor (nullptr in headless tests)
void SetActiveGameBridge(IModGameBridge* bridge);
IModGameBridge* GetActiveGameBridge();

} // namespace PvzMod

#endif // PVZP_MODDING_MODGAMEBRIDGE_H
