/*
 * PvZ-SMAPI (LawnLoader) — Stable C ABI v1 Header (Phase 2 WAMR .wasm & Desktop Native Plugins)
 * SPDX-License-Identifier: LGPL-3.0-or-later
 */

#ifndef PVZP_MODDING_HOSTABIV1_H
#define PVZP_MODDING_HOSTABIV1_H

#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#define PVZP_HOST_ABI_VERSION 1u

typedef struct PvzHostApiV1
{
	uint32_t abiVersion;
	uint32_t structSize;

	void (*log)(int32_t level, const char* source, const char* message);
	int32_t (*getSun)(void);
	int32_t (*addSun)(int32_t delta);
	int32_t (*setGameSpeed)(float multiplier);
	int32_t (*resolveSeedId)(const char* namespacedId);
	int32_t (*resolveZombieId)(const char* namespacedId);
	uint32_t (*spawnPlant)(int32_t seedType, int32_t col, int32_t row);
	uint32_t (*spawnZombie)(int32_t zombieType, int32_t row);
	int32_t (*damageZombie)(uint32_t zombieId, int32_t damage, uint32_t flags);
	int32_t (*applyStatus)(int32_t entityKind, uint32_t entityId, const char* effectId, int32_t durationTicks, int32_t stacks);
	int32_t (*execConsoleCommand)(const char* commandLine, char* outBuf, size_t outBufSize);
} PvzHostApiV1;

// Native desktop plugin or WAMR guest module entrypoint symbol
typedef int32_t (*PvzModInitFn)(const PvzHostApiV1* hostApi);
typedef void (*PvzModShutdownFn)(void);

#ifdef __cplusplus
}
#endif

#endif // PVZP_MODDING_HOSTABIV1_H
