/*
 * PvZ-SMAPI (LawnLoader) — Modding Engine Hook Macros
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODHOOKS_H
#define PVZP_MODDING_MODHOOKS_H

#ifdef PVZP_MODDING
#define PVZP_MOD_DO(stmt) do { stmt; } while (0)
#else
#define PVZP_MOD_DO(stmt) do { } while (0)
#endif

namespace PvzMod
{
	inline constexpr const char* kModApiVersion = "1.0.0";
	bool IsModdingEnabled() noexcept;
}

#endif // PVZP_MODDING_MODHOOKS_H
