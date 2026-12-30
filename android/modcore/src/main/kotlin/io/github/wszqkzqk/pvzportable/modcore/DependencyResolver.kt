package io.github.wszqkzqk.pvzportable.modcore

import java.util.PriorityQueue

object DependencyResolver {
    val CURRENT_API_VERSION = SemVer(1, 0, 0)

    fun resolve(
        installed: List<InstalledMod>,
        profile: ModProfile,
        apiVersion: SemVer = CURRENT_API_VERSION
    ): ResolveReport {
        val enabledSet = profile.enabledMods.map { normalizeModId(it) }.toSet()
        val useExplicitList = profile.enabledMods.isNotEmpty()
        val userOrderRank = profile.loadOrder.mapIndexed { idx, id -> normalizeModId(id) to idx }.toMap()

        val skipped = mutableListOf<ResolvedModEntry>()
        val errors = mutableListOf<String>()
        val candidates = linkedMapOf<String, Pair<InstalledMod, Int>>()

        installed.forEachIndexed { idx, mod ->
            val key = normalizeModId(mod.manifest.uniqueId)
            val rank = userOrderRank[key] ?: (100_000 + idx)

            val isEnabled = if (profile.vanillaMode || profile.safeMode) {
                false
            } else {
                !useExplicitList || enabledSet.contains(key)
            }

            if (!isEnabled) {
                skipped += ResolvedModEntry(mod, ResolveStatus.DISABLED, "Profilde devre dışı")
                return@forEachIndexed
            }

            val minApiStr = mod.manifest.minimumApiVersion
            if (!minApiStr.isNullOrBlank()) {
                val minApi = SemVer.parse(minApiStr)
                if (minApi != null && apiVersion < minApi) {
                    val msg = "API >= $minApi gerekli (mevcut: $apiVersion)"
                    errors += "${mod.manifest.uniqueId}: $msg"
                    skipped += ResolvedModEntry(mod, ResolveStatus.FAILED_API_VERSION, msg)
                    return@forEachIndexed
                }
            }

            val prev = candidates[key]
            if (prev == null || mod.manifest.parsedVersion() > prev.first.manifest.parsedVersion()) {
                candidates[key] = mod to rank
            }
        }

        // Conflict resolution: lower rank (higher priority) wins
        val sortedByRank = candidates.entries.sortedWith(compareBy({ it.value.second }, { it.key }))
        val removed = mutableSetOf<String>()
        for ((key, pair) in sortedByRank) {
            if (key in removed) continue
            val mod = pair.first
            for (conflict in mod.manifest.conflicts) {
                val cKey = normalizeModId(conflict.uniqueId)
                if (cKey == key || cKey in removed) continue
                val victim = candidates[cKey]?.first ?: continue
                val msg = "${mod.manifest.uniqueId} ile çakışıyor: ${conflict.reason}"
                errors += "${victim.manifest.uniqueId}: $msg"
                skipped += ResolvedModEntry(victim, ResolveStatus.FAILED_CONFLICT, msg)
                removed += cKey
            }
        }
        removed.forEach { candidates.remove(it) }

        // Cascade prune missing or outdated required dependencies
        var pruned = true
        while (pruned) {
            pruned = false
            val toDrop = mutableListOf<String>()
            for ((key, pair) in candidates) {
                val mod = pair.first
                for (dep in mod.manifest.dependencies) {
                    if (!dep.isRequired) continue
                    val dKey = normalizeModId(dep.uniqueId)
                    val found = candidates[dKey]?.first
                    if (found == null) {
                        val msg = "Eksik zorunlu bağımlılık: ${dep.uniqueId}"
                        errors += "${mod.manifest.uniqueId}: $msg"
                        skipped += ResolvedModEntry(mod, ResolveStatus.FAILED_DEPENDENCY, msg)
                        toDrop += key
                        break
                    }
                    val reqVer = dep.minimumVersion?.let { SemVer.parse(it) }
                    if (reqVer != null && found.manifest.parsedVersion() < reqVer) {
                        val msg = "${dep.uniqueId} >= $reqVer gerekli (kurulu: ${found.manifest.parsedVersion()})"
                        errors += "${mod.manifest.uniqueId}: $msg"
                        skipped += ResolvedModEntry(mod, ResolveStatus.FAILED_DEPENDENCY, msg)
                        toDrop += key
                        break
                    }
                }
            }
            for (k in toDrop) {
                candidates.remove(k)
                pruned = true
            }
        }

        // Kahn's topological sort preserving user load order
        val adj = mutableMapOf<String, MutableList<String>>()
        val inDegree = mutableMapOf<String, Int>()
        candidates.keys.forEach { inDegree[it] = 0 }

        for ((key, pair) in candidates) {
            val mod = pair.first
            val seen = mutableSetOf<String>()
            for (dep in mod.manifest.dependencies) {
                val dKey = normalizeModId(dep.uniqueId)
                if (dKey != key && candidates.containsKey(dKey) && seen.add(dKey)) {
                    adj.getOrPut(dKey) { mutableListOf() }.add(key)
                    inDegree[key] = (inDegree[key] ?: 0) + 1
                }
            }
            if (mod.manifest.contentPackFor.isNotBlank()) {
                val hostKey = normalizeModId(mod.manifest.contentPackFor)
                if (hostKey != key && candidates.containsKey(hostKey) && seen.add(hostKey)) {
                    adj.getOrPut(hostKey) { mutableListOf() }.add(key)
                    inDegree[key] = (inDegree[key] ?: 0) + 1
                }
            }
        }

        val ready = PriorityQueue<String>(compareBy({ candidates[it]!!.second }, { it }))
        inDegree.filterValues { it == 0 }.keys.forEach { ready.add(it) }

        val loaded = mutableListOf<ResolvedModEntry>()
        while (ready.isNotEmpty()) {
            val cur = ready.poll()
            val mod = candidates[cur]!!.first
            loaded += ResolvedModEntry(mod, ResolveStatus.LOADED)
            for (nxt in adj[cur].orEmpty()) {
                val nextDeg = (inDegree[nxt] ?: 1) - 1
                inDegree[nxt] = nextDeg
                if (nextDeg == 0) ready.add(nxt)
            }
        }

        if (loaded.size < candidates.size) {
            val loadedIds = loaded.map { normalizeModId(it.mod.manifest.uniqueId) }.toSet()
            for ((k, pair) in candidates) {
                if (k !in loadedIds) {
                    val msg = "Döngüsel bağımlılık tespit edildi"
                    errors += "${pair.first.manifest.uniqueId}: $msg"
                    skipped += ResolvedModEntry(pair.first, ResolveStatus.FAILED_CYCLIC, msg)
                }
            }
        }

        return ResolveReport(loaded, skipped, errors)
    }

    fun detectAssetConflicts(orderedLoaded: List<ResolvedModEntry>): List<AssetConflict> {
        val owners = linkedMapOf<String, MutableList<String>>()
        for (entry in orderedLoaded) {
            for (asset in entry.mod.assetPaths) {
                owners.getOrPut(asset) { mutableListOf() }.add(entry.mod.manifest.uniqueId)
            }
        }
        return owners
            .filterValues { it.size > 1 }
            .map { (path, mods) -> AssetConflict(path, mods.last(), mods) }
            .sortedBy { it.virtualPath }
    }
}
