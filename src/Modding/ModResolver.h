/*
 * PvZ-SMAPI (LawnLoader) — Dependency, SemVer & Load-Order Resolver
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_MODRESOLVER_H
#define PVZP_MODDING_MODRESOLVER_H

#include "ModTypes.h"
#include <vector>

namespace PvzMod
{

class ModResolver
{
public:
	static ResolveReport Resolve(
		std::vector<ModEntry> discovered,
		const SemVer& currentApiVersion,
		const std::vector<std::string>& userLoadOrder = {});
};

} // namespace PvzMod

#endif // PVZP_MODDING_MODRESOLVER_H
