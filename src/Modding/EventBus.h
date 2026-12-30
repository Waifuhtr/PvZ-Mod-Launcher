/*
 * PvZ-SMAPI (LawnLoader) — Prioritized, Cancellable, Zero-Overhead Event Bus
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_EVENTBUS_H
#define PVZP_MODDING_EVENTBUS_H

#include <array>
#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

class Board;
class Plant;
class Zombie;
class Projectile;
class Coin;
namespace Sexy { class Graphics; }

namespace PvzMod
{

enum class EventType : uint8_t
{
	GameLaunched = 0,
	UpdateTicked = 1,
	SecondTicked = 2,
	SceneChanged = 3,
	LevelInit = 4,
	LevelStarted = 5,
	LevelEnded = 6,
	SunChanged = 7,
	CoinCollected = 8,
	WaveSpawning = 9,
	WaveSpawned = 10,
	CanPlantAt = 11,
	PlantPlanted = 12,
	PlantUpdated = 13,
	PlantFiring = 14,
	PlantDamaged = 15,
	PlantDied = 16,
	PlantShoveled = 17,
	PlantClicked = 18,
	ZombieSpawning = 19,
	ZombieSpawned = 20,
	ZombieUpdated = 21,
	ZombieDamaged = 22,
	ZombieEating = 23,
	ZombieDied = 24,
	ZombiesWon = 25,
	ProjectileSpawned = 26,
	ProjectileUpdated = 27,
	ProjectileHit = 28,
	BoardPostDraw = 29,
	HudDraw = 30,
	TouchDown = 31,
	KeyDown = 32,
	SaveLoaded = 33,
	SaveWriting = 34,
	ConfigChanged = 35,
	ModsReloaded = 36,
	Count
};

static_assert(static_cast<uint8_t>(EventType::Count) <= 64, "EventType must fit in 64-bit fast mask");

enum class EventPriority : int8_t
{
	Highest = 2,
	High    = 1,
	Normal  = 0,
	Low     = -1,
	Lowest  = -2
};

struct ModEventPayload
{
	EventType type = EventType::UpdateTicked;
	bool cancelled = false;
	bool overrideResult = false;
	int32_t intResult = 0;

	// Typed pointers (nullable depending on event)
	Board* board = nullptr;
	Plant* plant = nullptr;
	Zombie* zombie = nullptr;
	Projectile* projectile = nullptr;
	Coin* coin = nullptr;
	Sexy::Graphics* graphics = nullptr;

	// Generic mutable parameters
	int32_t intA = 0;      // col / row / damage / amount / key / x / wave / scene
	int32_t intB = 0;      // row / flags / y / seedType / zombieType
	int32_t intC = 0;      // seedType / weapon / clickCount / extra
	uint32_t flags = 0;
	float floatA = 0.0f;
	float floatB = 0.0f;
	std::string text;
};

class EventBus
{
public:
	using HandlerFn = std::function<void(ModEventPayload&)>;

	static EventBus& Instance();

	uint64_t Subscribe(const std::string& modId, EventType type, HandlerFn handler, EventPriority priority = EventPriority::Normal);
	void Unsubscribe(uint64_t subscriptionId);
	void UnsubscribeMod(const std::string& modId);
	void Clear();

	// Ultra-fast O(1) check before constructing payload
	inline bool HasListeners(EventType type) const noexcept
	{
		return (mSubscribedMask & (1ull << static_cast<uint8_t>(type))) != 0;
	}

	void Dispatch(ModEventPayload& payload);

	static std::optional<EventType> ParseEventName(std::string_view name);
	static const char* EventName(EventType type) noexcept;

private:
	struct Subscription
	{
		uint64_t id = 0;
		std::string modId;
		EventPriority priority = EventPriority::Normal;
		HandlerFn fn;
		bool suspended = false;
		uint32_t consecutiveErrors = 0;
	};

	EventBus() = default;
	void RebuildMask();

	uint64_t mSubscribedMask = 0;
	uint64_t mNextSubId = 1;
	std::array<std::vector<Subscription>, static_cast<size_t>(EventType::Count)> mSlots;
};

} // namespace PvzMod

#endif // PVZP_MODDING_EVENTBUS_H
