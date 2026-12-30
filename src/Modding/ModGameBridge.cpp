/*
 * PvZ-SMAPI (LawnLoader) — Live Game Bridge connecting Lua/Console/Registry to LawnApp/Board/Graphics
 * Compiled only in full game builds (not headless unit tests).
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_HEADLESS_TEST

#include "ModGameBridge.h"
#include "EventBus.h"
#include "LuaRuntime.h"
#include "ModAssetCache.h"
#include "ModConsole.h"
#include "ModEngine.h"
#include "ModLogger.h"
#include "ModRegistry.h"
#include "ModVfs.h"
#include "StatusEffectEngine.h"

#include "../LawnApp.h"
#include "../Resources.h"
#include "../Lawn/Board.h"
#include "../Lawn/Plant.h"
#include "../Lawn/Zombie.h"
#include "../Lawn/Projectile.h"
#include "../Lawn/Coin.h"
#include "../Lawn/System/Music.h"
#include "graphics/Graphics.h"
#include "graphics/GLInterface.h"
#include "graphics/Color.h"
#include "widget/WidgetManager.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <mutex>

namespace PvzMod
{

namespace
{
std::atomic<float> gGameSpeedMultiplier{1.0f};
std::atomic<int32_t> gViewportMode{0}; // 0=4:3 classic, 1=Full Stretch (20:9), 2=16:9 Fill
Sexy::Graphics* gCurrentDrawGraphics = nullptr;
std::mutex gPendingCmdMutex;
std::vector<std::string> gPendingConsoleCommands;

static Sexy::Color UnpackRgba(uint32_t rgba)
{
	int r = static_cast<int>((rgba >> 16) & 0xFF);
	int g = static_cast<int>((rgba >> 8) & 0xFF);
	int b = static_cast<int>(rgba & 0xFF);
	int a = static_cast<int>((rgba >> 24) & 0xFF);
	if (a == 0 && rgba != 0) a = 255;
	return Sexy::Color(r, g, b, a);
}

static std::string BackgroundToStageName(BackgroundType bg)
{
	switch (bg)
	{
	case BACKGROUND_1_DAY:  return "Day";
	case BACKGROUND_2_NIGHT: return "Night";
	case BACKGROUND_3_POOL: return "Pool";
	case BACKGROUND_4_FOG:  return "Fog";
	case BACKGROUND_5_ROOF: return "Roof";
	case BACKGROUND_6_BOSS: return "Boss";
	default: return "Special";
	}
}

class LiveLawnGameBridge final : public IModGameBridge
{
public:
	LiveBoardState GetBoardState() const override
	{
		LiveBoardState s{};
		s.speedMultiplier = gGameSpeedMultiplier.load();
		if (!gLawnApp || !gLawnApp->mBoard) return s;
		Board* b = gLawnApp->mBoard;
		s.active = true;
		s.level = b->mLevel;
		s.sun = b->mSunMoney;
		s.currentWave = b->mCurrentWave;
		s.totalWaves = b->mNumWaves;
		s.background = static_cast<int32_t>(b->mBackground);
		s.gameMode = static_cast<int32_t>(gLawnApp->mGameMode);
		s.paused = b->mPaused;
		s.stageName = BackgroundToStageName(b->mBackground);
		return s;
	}

	bool AddSun(int32_t delta) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		gLawnApp->mBoard->AddSunMoney(delta);
		return true;
	}

	bool SetSun(int32_t value) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		gLawnApp->mBoard->mSunMoney = std::clamp(value, 0, 99990);
		return true;
	}

	bool SetGameSpeed(float mult) override
	{
		float clamped = std::clamp(mult, 0.25f, 5.0f);
		gGameSpeedMultiplier.store(clamped);
		return true;
	}

	float GetGameSpeed() const override
	{
		return gGameSpeedMultiplier.load();
	}

	void SetViewportMode(int32_t mode) override
	{
		gViewportMode.store(std::clamp(mode, 0, 2));
		if (gLawnApp && gLawnApp->mGLInterface)
		{
			gLawnApp->mGLInterface->UpdateViewport();
			if (gLawnApp->mWidgetManager)
				gLawnApp->mWidgetManager->Resize(gLawnApp->mScreenBounds, gLawnApp->mGLInterface->mPresentationRect);
		}
	}

	void DisplayAdvice(std::string_view text) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return;
		gLawnApp->mBoard->DisplayAdvice(text, MessageStyle::MESSAGE_STYLE_HINT_FAST, AdviceType::ADVICE_NONE);
	}

	void ShakeBoard(int32_t x, int32_t y) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return;
		gLawnApp->mBoard->ShakeBoard(x, y);
	}

	std::vector<LivePlantView> GetPlants() const override
	{
		std::vector<LivePlantView> out;
		if (!gLawnApp || !gLawnApp->mBoard) return out;
		Board* b = gLawnApp->mBoard;
		for (Plant* p : b->mPlants)
		{
			if (!p || p->mDead) continue;
			LivePlantView v;
			v.id = static_cast<uint32_t>(b->mPlants.DataArrayGetID(p));
			v.seedType = static_cast<int32_t>(p->mSeedType);
			v.col = p->mPlantCol;
			v.row = p->mRow;
			v.x = p->mX;
			v.y = p->mY;
			v.health = p->mPlantHealth;
			v.maxHealth = p->mPlantMaxHealth;
			v.asleep = p->mIsAsleep;
			v.dead = p->mDead;
			out.push_back(v);
		}
		return out;
	}

	std::vector<LiveZombieView> GetZombies() const override
	{
		std::vector<LiveZombieView> out;
		if (!gLawnApp || !gLawnApp->mBoard) return out;
		Board* b = gLawnApp->mBoard;
		for (Zombie* z : b->mZombies)
		{
			if (!z || z->mDead) continue;
			LiveZombieView v;
			v.id = static_cast<uint32_t>(b->ZombieGetID(z));
			v.zombieType = static_cast<int32_t>(z->mZombieType);
			v.row = z->mRow;
			v.x = z->mPosX;
			v.y = z->mPosY;
			v.bodyHealth = z->mBodyHealth;
			v.bodyMaxHealth = z->mBodyMaxHealth;
			v.helmHealth = z->mHelmHealth;
			v.shieldHealth = z->mShieldHealth;
			v.chilled = z->mChilledCounter > 0;
			v.frozen = z->mIceTrapCounter > 0;
			v.buttered = z->mButteredCounter > 0;
			v.mindControlled = z->mMindControlled;
			v.dead = z->mDead;
			out.push_back(v);
		}
		return out;
	}

	std::vector<LiveZombieView> GetZombiesInRow(int32_t row) const override
	{
		auto all = GetZombies();
		std::erase_if(all, [row](const LiveZombieView& z) { return z.row != row; });
		return all;
	}

	uint32_t SpawnPlant(int32_t seedType, int32_t col, int32_t row) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return 0;
		if (col < 0 || col >= MAX_GRID_SIZE_X || row < 0 || row >= MAX_GRID_SIZE_Y) return 0;
		Plant* p = gLawnApp->mBoard->AddPlant(col, row, static_cast<SeedType>(seedType), SeedType::SEED_NONE);
		return p ? static_cast<uint32_t>(gLawnApp->mBoard->mPlants.DataArrayGetID(p)) : 0;
	}

	uint32_t SpawnZombie(int32_t zombieType, int32_t row) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return 0;
		Board* b = gLawnApp->mBoard;
		int targetRow = (row >= 0 && row < MAX_GRID_SIZE_Y) ? row : b->PickRowForNewZombie(static_cast<ZombieType>(zombieType));
		Zombie* z = b->AddZombieInRow(static_cast<ZombieType>(zombieType), targetRow, b->mCurrentWave);
		return z ? static_cast<uint32_t>(b->ZombieGetID(z)) : 0;
	}

	bool SpawnProjectile(int32_t projType, int32_t x, int32_t y, int32_t row) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		int order = Board::MakeRenderOrder(RenderLayer::RENDER_LAYER_PROJECTILE, row, 0);
		return gLawnApp->mBoard->AddProjectile(x, y, order, row, static_cast<ProjectileType>(projType)) != nullptr;
	}

	bool DamageZombie(uint32_t zombieId, int32_t damage, uint32_t damageFlags) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		Zombie* z = gLawnApp->mBoard->ZombieTryToGet(static_cast<ZombieID>(zombieId));
		if (!z || z->mDead) return false;
		z->TakeDamage(damage, damageFlags);
		return true;
	}

	bool HealPlant(uint32_t plantId, int32_t amount) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		Plant* p = gLawnApp->mBoard->mPlants.DataArrayTryToGet(plantId);
		if (!p || p->mDead) return false;
		p->mPlantHealth = std::min(p->mPlantMaxHealth, p->mPlantHealth + amount);
		return true;
	}

	bool KillPlant(uint32_t plantId) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		Plant* p = gLawnApp->mBoard->mPlants.DataArrayTryToGet(plantId);
		if (!p || p->mDead) return false;
		p->Die();
		return true;
	}

	int32_t CollectAllCoinsAndSun(int32_t minAgeTicks) override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return 0;
		int32_t count = 0;
		for (Coin* c : gLawnApp->mBoard->mCoins)
		{
			if (!c || c->mDead || c->mIsBeingCollected) continue;
			if (c->mCoinAge < minAgeTicks) continue;
			if (c->mType == CoinType::COIN_SUN || c->mType == CoinType::COIN_SMALLSUN ||
				c->mType == CoinType::COIN_LARGESUN || c->mType == CoinType::COIN_SILVER ||
				c->mType == CoinType::COIN_GOLD || c->mType == CoinType::COIN_DIAMOND)
			{
				c->Collect();
				count++;
			}
		}
		return count;
	}

	int32_t KillAllZombies() override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return 0;
		int32_t killed = 0;
		for (Zombie* z : gLawnApp->mBoard->mZombies)
		{
			if (!z || z->mDead || z->mMindControlled) continue;
			z->DieWithLoot();
			killed++;
		}
		return killed;
	}

	bool WinLevel() override
	{
		if (!gLawnApp || !gLawnApp->mBoard) return false;
		gLawnApp->mBoard->FadeOutLevel();
		return true;
	}

	bool PlaySound(std::string_view soundId) override
	{
		if (!gLawnApp) return false;
		if (ModAssetCache::Instance().PlaySound(soundId))
			return true;
		gLawnApp->PlayFoley(FoleyType::FOLEY_THROW);
		return true;
	}

	bool PlayCustomMusic(std::string_view) override
	{
		return false;
	}

	void SetGameString(std::string_view key, std::string_view value) override
	{
		if (gSexyAppBase)
			gSexyAppBase->SetString(std::string(key), std::string(value));
	}

	void DrawFillRect(int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) override
	{
		if (!gCurrentDrawGraphics) return;
		gCurrentDrawGraphics->SetColor(UnpackRgba(rgba));
		gCurrentDrawGraphics->FillRect(x, y, w, h);
	}

	void DrawRect(int32_t x, int32_t y, int32_t w, int32_t h, uint32_t rgba) override
	{
		if (!gCurrentDrawGraphics) return;
		gCurrentDrawGraphics->SetColor(UnpackRgba(rgba));
		gCurrentDrawGraphics->DrawRect(x, y, w, h);
	}

	void DrawLine(int32_t x1, int32_t y1, int32_t x2, int32_t y2, uint32_t rgba) override
	{
		if (!gCurrentDrawGraphics) return;
		gCurrentDrawGraphics->SetColor(UnpackRgba(rgba));
		gCurrentDrawGraphics->DrawLine(x1, y1, x2, y2);
	}

	void DrawText(std::string_view text, int32_t x, int32_t y, uint32_t rgba) override
	{
		if (!gCurrentDrawGraphics) return;
		if (Sexy::FONT_PICO129) gCurrentDrawGraphics->SetFont(Sexy::FONT_PICO129);
		gCurrentDrawGraphics->SetColor(UnpackRgba(rgba));
		gCurrentDrawGraphics->DrawString(text, x, y);
	}

	void DrawHealthBar(int32_t x, int32_t y, int32_t w, int32_t h, float ratio, uint32_t fgRgba, uint32_t bgRgba) override
	{
		if (!gCurrentDrawGraphics || w <= 0 || h <= 0) return;
		float clamped = std::clamp(ratio, 0.0f, 1.0f);
		gCurrentDrawGraphics->SetColor(UnpackRgba(bgRgba));
		gCurrentDrawGraphics->FillRect(x, y, w, h);
		int fillW = static_cast<int>(std::lround(w * clamped));
		if (fillW > 0)
		{
			gCurrentDrawGraphics->SetColor(UnpackRgba(fgRgba));
			gCurrentDrawGraphics->FillRect(x, y, fillW, h);
		}
		gCurrentDrawGraphics->SetColor(Sexy::Color(0, 0, 0, 180));
		gCurrentDrawGraphics->DrawRect(x, y, w, h);
	}

	void DrawVfsImage(std::string_view vfsPath, int32_t dstX, int32_t dstY, int32_t dstW, int32_t dstH, int32_t, int32_t) override
	{
		if (!gCurrentDrawGraphics) return;
		ModAssetCache::Instance().DrawVfsImage(gCurrentDrawGraphics, vfsPath, dstX, dstY, dstW, dstH);
	}
};

LiveLawnGameBridge gLiveBridge;
} // namespace

// Runtime helpers called from game loop / Android JNI
void InitializeLiveGameBridge()
{
	SetActiveGameBridge(&gLiveBridge);

	// Sync exact vanilla plant, zombie and projectile definitions into mutable ModRegistry
	auto& reg = ModRegistry::Instance();
	for (int i = 0; i < SeedType::NUM_SEED_TYPES; ++i)
	{
		const PlantDefinition& pd = gPlantDefs[i];
		PlantStatsRecord r;
		r.seedType = static_cast<int32_t>(pd.mSeedType);
		r.namespacedId = std::string("vanilla:") + (pd.mPlantName ? pd.mPlantName : ("seed_" + std::to_string(i)));
		r.displayName = pd.mPlantName ? pd.mPlantName : "";
		r.cost = pd.mSeedCost;
		r.refreshTime = pd.mRefreshTime;
		r.launchRate = pd.mLaunchRate;
		r.subClass = static_cast<int32_t>(pd.mSubClass);
		r.reanimationType = static_cast<int32_t>(pd.mReanimationType);
		r.packetIndex = pd.mPacketIndex;
		reg.SetVanillaPlant(r);
	}
	for (int i = 0; i < ZombieType::NUM_ZOMBIE_TYPES; ++i)
	{
		const ZombieDefinition& zd = gZombieDefs[i];
		ZombieStatsRecord r;
		r.zombieType = static_cast<int32_t>(zd.mZombieType);
		r.namespacedId = std::string("vanilla:") + (zd.mZombieName ? zd.mZombieName : ("zombie_" + std::to_string(i)));
		r.displayName = zd.mZombieName ? zd.mZombieName : "";
		r.reanimationType = static_cast<int32_t>(zd.mReanimationType);
		r.zombieValue = zd.mZombieValue;
		r.startingLevel = zd.mStartingLevel;
		r.firstAllowedWave = zd.mFirstAllowedWave;
		r.pickWeight = zd.mPickWeight;
		reg.SetVanillaZombie(r);
	}
	for (int i = 0; i < ProjectileType::NUM_PROJECTILES; ++i)
	{
		const ProjectileDefinition& pr = gProjectileDefinition[i];
		ProjectileStatsRecord r;
		r.projectileType = static_cast<int32_t>(pr.mProjectileType);
		r.namespacedId = "vanilla:proj_" + std::to_string(i);
		r.damage = pr.mDamage;
		reg.SetVanillaProjectile(r);
	}

	// Wire console builtin game commands
	ModConsole::Instance().SetBuiltinGameCallbacks(
		[](int val) -> std::string {
			return gLiveBridge.SetSun(val) ? ("Sun set to " + std::to_string(val)) : "No active board.";
		},
		[](const std::string& name, int row) -> std::string {
			int32_t id = ModRegistry::Instance().ResolveZombieId(name);
			if (id < 0) return "Unknown zombie: " + name;
			uint32_t zid = gLiveBridge.SpawnZombie(id, row);
			return zid ? ("Spawned " + name + " (id=" + std::to_string(zid) + ")") : "Failed to spawn zombie.";
		},
		[](const std::string& name, int col, int row) -> std::string {
			int32_t id = ModRegistry::Instance().ResolveSeedId(name);
			if (id < 0) return "Unknown seed: " + name;
			uint32_t pid = gLiveBridge.SpawnPlant(id, col, row);
			return pid ? ("Planted " + name + " at (" + std::to_string(col) + "," + std::to_string(row) + ")") : "Failed to plant.";
		},
		[](float mult) -> std::string {
			gLiveBridge.SetGameSpeed(mult);
			return "Game speed set to " + std::to_string(gLiveBridge.GetGameSpeed()) + "x";
		},
		[]() -> std::string {
			int n = gLiveBridge.KillAllZombies();
			return "Eliminated " + std::to_string(n) + " zombie(s).";
		},
		[]() -> std::string {
			return gLiveBridge.WinLevel() ? "Level completion triggered." : "No active board.";
		},
		[]() -> std::string {
			bool ok = LuaRuntime::Instance().ReloadAll(ModEngine::Instance().LastResolveReport().orderedLoaded, "tr");
			return ok ? "All Lua mods reloaded." : "Reload completed with errors (check log).";
		}
	);
}

void EnqueueConsoleCommandFromThread(const std::string& cmd)
{
	std::scoped_lock lk(gPendingCmdMutex);
	gPendingConsoleCommands.push_back(cmd);
}

void DrainPendingConsoleCommands()
{
	std::vector<std::string> batch;
	{
		std::scoped_lock lk(gPendingCmdMutex);
		if (gPendingConsoleCommands.empty()) return;
		batch.swap(gPendingConsoleCommands);
	}
	for (const auto& cmd : batch)
		ModConsole::Instance().Execute(cmd);
}

void SetCurrentDrawGraphics(Sexy::Graphics* g) noexcept
{
	gCurrentDrawGraphics = g;
}

float GetGameSpeedMultiplier() noexcept
{
	return gGameSpeedMultiplier.load();
}

int32_t GetViewportModeSetting() noexcept
{
	return gViewportMode.load();
}

void TickStatusEffectsLive()
{
	if (!gLawnApp || !gLawnApp->mBoard || gLawnApp->mBoard->mPaused) return;
	StatusEffectEngine::Instance().TickAll([](EntityKey key, int32_t dmg, const std::string&) {
		if (key.kind == EntityKind::Zombie)
		{
			gLiveBridge.DamageZombie(key.id, dmg, 0u);
		}
		else if (key.kind == EntityKind::Plant && gLawnApp && gLawnApp->mBoard)
		{
			if (Plant* p = gLawnApp->mBoard->mPlants.DataArrayTryToGet(key.id))
			{
				if (!p->mDead)
				{
					p->mPlantHealth -= dmg;
					if (p->mPlantHealth <= 0) p->Die();
				}
			}
		}
	});
}

} // namespace PvzMod

#endif // PVZP_MODDING_HEADLESS_TEST
