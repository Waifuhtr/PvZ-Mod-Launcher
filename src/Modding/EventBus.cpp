/*
 * PvZ-SMAPI (LawnLoader) — Event Bus Implementation with Circuit Breaker
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "EventBus.h"
#include "ModEngine.h"
#include "ModLogger.h"

#include <algorithm>
#include <cctype>
#include <optional>

namespace PvzMod
{

static constexpr uint32_t kCircuitBreakerLimit = 10;

EventBus& EventBus::Instance()
{
	static EventBus sInstance;
	return sInstance;
}

uint64_t EventBus::Subscribe(const std::string& modId, EventType type, HandlerFn handler, EventPriority priority)
{
	size_t idx = static_cast<size_t>(type);
	if (idx >= mSlots.size()) return 0;

	uint64_t id = mNextSubId++;
	auto& vec = mSlots[idx];
	vec.push_back(Subscription{id, modId, priority, std::move(handler), false, 0});

	// Maintain descending priority order (Highest first, stable within equal priority)
	std::stable_sort(vec.begin(), vec.end(), [](const Subscription& a, const Subscription& b) {
		return static_cast<int>(a.priority) > static_cast<int>(b.priority);
	});

	mSubscribedMask |= (1ull << idx);
	return id;
}

void EventBus::Unsubscribe(uint64_t subscriptionId)
{
	for (auto& vec : mSlots)
		std::erase_if(vec, [subscriptionId](const Subscription& s) { return s.id == subscriptionId; });
	RebuildMask();
}

void EventBus::UnsubscribeMod(const std::string& modId)
{
	for (auto& vec : mSlots)
		std::erase_if(vec, [&](const Subscription& s) { return s.modId == modId; });
	RebuildMask();
}

void EventBus::Clear()
{
	for (auto& vec : mSlots) vec.clear();
	mSubscribedMask = 0;
}

void EventBus::RebuildMask()
{
	uint64_t mask = 0;
	for (size_t i = 0; i < mSlots.size(); ++i)
	{
		if (!mSlots[i].empty())
			mask |= (1ull << i);
	}
	mSubscribedMask = mask;
}

void EventBus::Dispatch(ModEventPayload& payload)
{
	size_t idx = static_cast<size_t>(payload.type);
	if (idx >= mSlots.size()) return;
	if ((mSubscribedMask & (1ull << idx)) == 0) return;

	auto& vec = mSlots[idx];
	for (size_t i = 0; i < vec.size(); ++i)
	{
		auto& sub = vec[i];
		if (sub.suspended || !sub.fn) continue;

		ModEngine::Instance().SetActiveExecutingMod(sub.modId);
		try
		{
			sub.fn(payload);
			sub.consecutiveErrors = 0;
		}
		catch (const std::exception& ex)
		{
			sub.consecutiveErrors++;
			ModLogger::Instance().Error(sub.modId,
				std::string("Exception in ") + EventName(payload.type) + ": " + ex.what());
			if (sub.consecutiveErrors >= kCircuitBreakerLimit)
			{
				sub.suspended = true;
				ModLogger::Instance().Alert("SMAPI",
					"Circuit breaker tripped for '" + sub.modId + "' on event " +
					EventName(payload.type) + " after 10 consecutive errors; listener suspended.");
			}
		}
		catch (...)
		{
			sub.consecutiveErrors++;
			ModLogger::Instance().Error(sub.modId,
				std::string("Unknown exception in ") + EventName(payload.type));
			if (sub.consecutiveErrors >= kCircuitBreakerLimit)
				sub.suspended = true;
		}
	}
	ModEngine::Instance().SetActiveExecutingMod("");
}

const char* EventBus::EventName(EventType type) noexcept
{
	switch (type)
	{
	case EventType::GameLaunched:      return "GameLaunched";
	case EventType::UpdateTicked:      return "UpdateTicked";
	case EventType::SecondTicked:      return "SecondTicked";
	case EventType::SceneChanged:      return "SceneChanged";
	case EventType::LevelInit:         return "LevelInit";
	case EventType::LevelStarted:      return "LevelStarted";
	case EventType::LevelEnded:        return "LevelEnded";
	case EventType::SunChanged:        return "SunChanged";
	case EventType::CoinCollected:     return "CoinCollected";
	case EventType::WaveSpawning:      return "WaveSpawning";
	case EventType::WaveSpawned:       return "WaveSpawned";
	case EventType::CanPlantAt:        return "CanPlantAt";
	case EventType::PlantPlanted:      return "PlantPlanted";
	case EventType::PlantUpdated:      return "PlantUpdated";
	case EventType::PlantFiring:       return "PlantFiring";
	case EventType::PlantDamaged:      return "PlantDamaged";
	case EventType::PlantDied:         return "PlantDied";
	case EventType::PlantShoveled:     return "PlantShoveled";
	case EventType::PlantClicked:      return "PlantClicked";
	case EventType::ZombieSpawning:    return "ZombieSpawning";
	case EventType::ZombieSpawned:     return "ZombieSpawned";
	case EventType::ZombieUpdated:     return "ZombieUpdated";
	case EventType::ZombieDamaged:     return "ZombieDamaged";
	case EventType::ZombieEating:      return "ZombieEating";
	case EventType::ZombieDied:        return "ZombieDied";
	case EventType::ZombiesWon:        return "ZombiesWon";
	case EventType::ProjectileSpawned: return "ProjectileSpawned";
	case EventType::ProjectileUpdated: return "ProjectileUpdated";
	case EventType::ProjectileHit:     return "ProjectileHit";
	case EventType::BoardPostDraw:     return "BoardPostDraw";
	case EventType::HudDraw:           return "HudDraw";
	case EventType::TouchDown:         return "TouchDown";
	case EventType::KeyDown:           return "KeyDown";
	case EventType::SaveLoaded:        return "SaveLoaded";
	case EventType::SaveWriting:       return "SaveWriting";
	case EventType::ConfigChanged:     return "ConfigChanged";
	case EventType::ModsReloaded:      return "ModsReloaded";
	default:                           return "Unknown";
	}
}

std::optional<EventType> EventBus::ParseEventName(std::string_view name)
{
	std::string lower;
	lower.reserve(name.size());
	for (char c : name)
		lower.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));

	for (uint8_t i = 0; i < static_cast<uint8_t>(EventType::Count); ++i)
	{
		EventType t = static_cast<EventType>(i);
		std::string cur;
		for (const char* p = EventName(t); *p; ++p)
			cur.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(*p))));
		if (cur == lower) return t;
	}
	return std::nullopt;
}

} // namespace PvzMod
