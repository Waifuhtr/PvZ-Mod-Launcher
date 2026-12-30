/*
 * PvZ-SMAPI (LawnLoader) — General Status Effect Engine & Entity Mod Data Implementation
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "StatusEffectEngine.h"

#include <algorithm>
#include <cctype>

namespace PvzMod
{

static std::string LowerId(std::string_view s)
{
	std::string out;
	out.reserve(s.size());
	for (char c : s)
		out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
	return out;
}

StatusEffectEngine& StatusEffectEngine::Instance()
{
	static StatusEffectEngine sInstance;
	return sInstance;
}

void StatusEffectEngine::Reset()
{
	mDefs.clear();
	mActive.clear();
	RegisterBuiltins();
}

void StatusEffectEngine::RegisterBuiltins()
{
	RegisterEffect({"poison", 5, 50, 8, 0.9f, 1.0f, false, 0xFF66EE66u});
	RegisterEffect({"burn", 3, 25, 12, 1.0f, 1.15f, false, 0xFFFF7733u});
	RegisterEffect({"stun", 1, 100, 0, 0.0f, 1.0f, true, 0xFFFFFF66u});
	RegisterEffect({"bleed", 5, 40, 10, 1.0f, 1.0f, false, 0xFFDD3344u});
	RegisterEffect({"armor_break", 3, 100, 0, 1.0f, 1.35f, false, 0xFFCC88FFu});
	RegisterEffect({"haste", 2, 100, 0, 1.4f, 1.0f, false, 0xFF55DDFFu});
	RegisterEffect({"frostbite", 3, 50, 5, 0.55f, 1.1f, false, 0xFF88CCFFu});
}

void StatusEffectEngine::RegisterEffect(StatusEffectDef def)
{
	def.id = LowerId(def.id);
	if (def.id.empty()) return;
	if (def.tickInterval <= 0) def.tickInterval = 50;
	if (def.maxStacks <= 0) def.maxStacks = 1;
	mDefs[def.id] = std::move(def);
}

const StatusEffectDef* StatusEffectEngine::FindDef(std::string_view id) const
{
	auto it = mDefs.find(LowerId(id));
	return it != mDefs.end() ? &it->second : nullptr;
}

bool StatusEffectEngine::Apply(EntityKey target, std::string_view effectId, int32_t durationTicks, int32_t addStacks, std::string_view sourceMod)
{
	if (durationTicks <= 0 || addStacks <= 0) return false;
	const auto* def = FindDef(effectId);
	if (!def) return false;

	auto& list = mActive[target];
	for (auto& act : list)
	{
		if (act.effectId == def->id)
		{
			act.stacks = std::min(def->maxStacks, act.stacks + addStacks);
			act.remainingTicks = std::max(act.remainingTicks, durationTicks);
			if (!sourceMod.empty()) act.sourceModId = std::string(sourceMod);
			return true;
		}
	}

	ActiveStatusEffect a;
	a.effectId = def->id;
	a.remainingTicks = durationTicks;
	a.stacks = std::min(def->maxStacks, addStacks);
	a.tickAccumulator = 0;
	a.sourceModId = std::string(sourceMod);
	list.push_back(std::move(a));
	return true;
}

void StatusEffectEngine::Remove(EntityKey target, std::string_view effectId)
{
	auto it = mActive.find(target);
	if (it == mActive.end()) return;
	std::string key = LowerId(effectId);
	std::erase_if(it->second, [&](const ActiveStatusEffect& a) { return a.effectId == key; });
	if (it->second.empty()) mActive.erase(it);
}

void StatusEffectEngine::ClearEntity(EntityKey target)
{
	mActive.erase(target);
}

void StatusEffectEngine::ClearAllActive()
{
	mActive.clear();
}

bool StatusEffectEngine::HasEffect(EntityKey target, std::string_view effectId) const
{
	auto it = mActive.find(target);
	if (it == mActive.end()) return false;
	std::string key = LowerId(effectId);
	for (const auto& a : it->second)
	{
		if (a.effectId == key && a.remainingTicks > 0) return true;
	}
	return false;
}

std::vector<ActiveStatusEffect> StatusEffectEngine::GetEffects(EntityKey target) const
{
	auto it = mActive.find(target);
	return it != mActive.end() ? it->second : std::vector<ActiveStatusEffect>{};
}

StatusModifiers StatusEffectEngine::ComputeModifiers(EntityKey target) const
{
	StatusModifiers mods{};
	auto it = mActive.find(target);
	if (it == mActive.end()) return mods;

	for (const auto& act : it->second)
	{
		if (act.remainingTicks <= 0) continue;
		const auto* def = FindDef(act.effectId);
		if (!def) continue;
		mods.speedMultiplier *= def->speedMultiplier;
		mods.damageTakenMultiplier *= def->damageTakenMultiplier;
		if (def->stunned) mods.stunned = true;
		if (def->tintRgba != 0xFFFFFFFFu)
		{
			mods.hasTint = true;
			mods.tintRgba = def->tintRgba;
		}
	}
	return mods;
}

void StatusEffectEngine::TickAll(const DamageCallback& onPeriodicDamage)
{
	struct PendingDmg { EntityKey key; int32_t dmg; std::string id; };
	std::vector<PendingDmg> pending;
	std::vector<EntityKey> emptyEntities;

	for (auto& [key, list] : mActive)
	{
		for (auto& act : list)
		{
			const auto* def = FindDef(act.effectId);
			act.remainingTicks--;
			if (def && def->damagePerTick > 0)
			{
				act.tickAccumulator++;
				if (act.tickAccumulator >= def->tickInterval)
				{
					act.tickAccumulator = 0;
					pending.push_back({key, def->damagePerTick * act.stacks, act.effectId});
				}
			}
		}
		std::erase_if(list, [](const ActiveStatusEffect& a) { return a.remainingTicks <= 0; });
		if (list.empty()) emptyEntities.push_back(key);
	}

	for (const auto& k : emptyEntities)
		mActive.erase(k);

	if (onPeriodicDamage)
	{
		for (const auto& d : pending)
			onPeriodicDamage(d.key, d.dmg, d.id);
	}
}

nlohmann::json StatusEffectEngine::SerializeAll() const
{
	nlohmann::json arr = nlohmann::json::array();
	for (const auto& [key, list] : mActive)
	{
		for (const auto& a : list)
		{
			arr.push_back({
				{"k", static_cast<int>(key.kind)},
				{"id", key.id},
				{"e", a.effectId},
				{"r", a.remainingTicks},
				{"s", a.stacks},
				{"t", a.tickAccumulator},
				{"m", a.sourceModId}
			});
		}
	}
	return arr;
}

void StatusEffectEngine::DeserializeAll(const nlohmann::json& j)
{
	mActive.clear();
	if (!j.is_array()) return;
	for (const auto& item : j)
	{
		if (!item.is_object()) continue;
		EntityKey key{
			static_cast<EntityKind>(item.value("k", 2)),
			item.value("id", 0u)
		};
		ActiveStatusEffect a;
		a.effectId = item.value("e", "");
		a.remainingTicks = item.value("r", 0);
		a.stacks = item.value("s", 1);
		a.tickAccumulator = item.value("t", 0);
		a.sourceModId = item.value("m", "");
		if (!a.effectId.empty() && a.remainingTicks > 0)
			mActive[key].push_back(std::move(a));
	}
}

// ---------- EntityModDataStore ----------

EntityModDataStore& EntityModDataStore::Instance()
{
	static EntityModDataStore sInstance;
	return sInstance;
}

void EntityModDataStore::ClearAll()
{
	mData.clear();
}

void EntityModDataStore::ClearEntity(EntityKey key)
{
	mData.erase(key);
}

void EntityModDataStore::Set(EntityKey key, const std::string& field, nlohmann::json value)
{
	auto& obj = mData[key];
	if (!obj.is_object()) obj = nlohmann::json::object();
	obj[field] = std::move(value);
}

nlohmann::json EntityModDataStore::Get(EntityKey key, const std::string& field) const
{
	auto it = mData.find(key);
	if (it == mData.end() || !it->second.is_object()) return nullptr;
	auto f = it->second.find(field);
	return f != it->second.end() ? *f : nlohmann::json(nullptr);
}

bool EntityModDataStore::Has(EntityKey key, const std::string& field) const
{
	auto it = mData.find(key);
	return it != mData.end() && it->second.is_object() && it->second.contains(field);
}

void EntityModDataStore::EraseField(EntityKey key, const std::string& field)
{
	auto it = mData.find(key);
	if (it != mData.end() && it->second.is_object())
	{
		it->second.erase(field);
		if (it->second.empty()) mData.erase(it);
	}
}

nlohmann::json EntityModDataStore::SerializeAll() const
{
	nlohmann::json arr = nlohmann::json::array();
	for (const auto& [key, obj] : mData)
	{
		arr.push_back({
			{"k", static_cast<int>(key.kind)},
			{"id", key.id},
			{"d", obj}
		});
	}
	return arr;
}

void EntityModDataStore::DeserializeAll(const nlohmann::json& j)
{
	mData.clear();
	if (!j.is_array()) return;
	for (const auto& item : j)
	{
		if (!item.is_object() || !item.contains("d")) continue;
		EntityKey key{
			static_cast<EntityKind>(item.value("k", 1)),
			item.value("id", 0u)
		};
		mData[key] = item["d"];
	}
}

} // namespace PvzMod
