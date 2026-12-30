/*
 * PvZ-SMAPI (LawnLoader) — General Status Effect Engine & Entity Mod Data Side-Table
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_STATUSEFFECTENGINE_H
#define PVZP_MODDING_STATUSEFFECTENGINE_H

#include <cstdint>
#include <functional>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>
#include <nlohmann/json.hpp>

namespace PvzMod
{

enum class EntityKind : uint8_t
{
	Plant = 1,
	Zombie = 2,
	Projectile = 3,
	Board = 4
};

struct EntityKey
{
	EntityKind kind = EntityKind::Zombie;
	uint32_t id = 0;

	bool operator==(const EntityKey& o) const noexcept { return kind == o.kind && id == o.id; }
};

struct EntityKeyHash
{
	size_t operator()(const EntityKey& k) const noexcept
	{
		return (static_cast<size_t>(k.kind) << 32) ^ static_cast<size_t>(k.id);
	}
};

struct StatusEffectDef
{
	std::string id;               // e.g. "poison", "burn", "stun", "armor_break", "haste"
	int32_t maxStacks = 5;
	int32_t tickInterval = 50;    // ticks between periodic damage ticks (100 ticks = 1 sec)
	int32_t damagePerTick = 0;    // multiplied by stack count
	float speedMultiplier = 1.0f; // <1 slows, >1 hastes
	float damageTakenMultiplier = 1.0f;
	bool stunned = false;
	uint32_t tintRgba = 0xFFFFFFFFu;
};

struct ActiveStatusEffect
{
	std::string effectId;
	int32_t remainingTicks = 0;
	int32_t stacks = 1;
	int32_t tickAccumulator = 0;
	std::string sourceModId;
};

struct StatusModifiers
{
	float speedMultiplier = 1.0f;
	float damageTakenMultiplier = 1.0f;
	bool stunned = false;
	bool hasTint = false;
	uint32_t tintRgba = 0xFFFFFFFFu;
};

class StatusEffectEngine
{
public:
	using DamageCallback = std::function<void(EntityKey target, int32_t damage, const std::string& effectId)>;

	static StatusEffectEngine& Instance();

	void Reset();
	void RegisterBuiltins();
	void RegisterEffect(StatusEffectDef def);
	const StatusEffectDef* FindDef(std::string_view id) const;

	bool Apply(EntityKey target, std::string_view effectId, int32_t durationTicks, int32_t addStacks = 1, std::string_view sourceMod = "");
	void Remove(EntityKey target, std::string_view effectId);
	void ClearEntity(EntityKey target);
	void ClearAllActive();

	bool HasEffect(EntityKey target, std::string_view effectId) const;
	std::vector<ActiveStatusEffect> GetEffects(EntityKey target) const;
	StatusModifiers ComputeModifiers(EntityKey target) const;

	void TickAll(const DamageCallback& onPeriodicDamage);

	nlohmann::json SerializeAll() const;
	void DeserializeAll(const nlohmann::json& j);

private:
	StatusEffectEngine() = default;

	std::unordered_map<std::string, StatusEffectDef> mDefs;
	std::unordered_map<EntityKey, std::vector<ActiveStatusEffect>, EntityKeyHash> mActive;
};

class EntityModDataStore
{
public:
	static EntityModDataStore& Instance();

	void ClearAll();
	void ClearEntity(EntityKey key);
	void Set(EntityKey key, const std::string& field, nlohmann::json value);
	nlohmann::json Get(EntityKey key, const std::string& field) const;
	bool Has(EntityKey key, const std::string& field) const;
	void EraseField(EntityKey key, const std::string& field);

	nlohmann::json SerializeAll() const;
	void DeserializeAll(const nlohmann::json& j);

private:
	EntityModDataStore() = default;

	std::unordered_map<EntityKey, nlohmann::json, EntityKeyHash> mData;
};

} // namespace PvzMod

#endif // PVZP_MODDING_STATUSEFFECTENGINE_H
