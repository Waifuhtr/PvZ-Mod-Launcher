/*
 * PvZ-SMAPI (LawnLoader) — Modding Engine Base Entry (Task 1)
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#include "ModHooks.h"

namespace PvzMod
{
	bool IsModdingEnabled() noexcept
	{
#ifdef PVZP_MODDING
		return true;
#else
		return false;
#endif
	}
}
