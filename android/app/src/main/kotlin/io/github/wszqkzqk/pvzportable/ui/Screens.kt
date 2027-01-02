package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wszqkzqk.pvzportable.game.DetectedAssetSource
import io.github.wszqkzqk.pvzportable.game.PvzAssetKey
import io.github.wszqkzqk.pvzportable.game.PvzPakAssetCache
import io.github.wszqkzqk.pvzportable.modcore.ConfigSchema
import io.github.wszqkzqk.pvzportable.modcore.InstalledMod
import io.github.wszqkzqk.pvzportable.modcore.QuickFusionSpec
import io.github.wszqkzqk.pvzportable.modcore.QuickModSpec
import io.github.wszqkzqk.pvzportable.modcore.QuickPlantTweak
import io.github.wszqkzqk.pvzportable.modcore.ResolveStatus
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import io.github.wszqkzqk.pvzportable.modcore.normalizeModId
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

@Composable
private fun stoneFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = PvzColors.MoonTurquoise,
    selectedLabelColor = PvzColors.InkOutline,
    containerColor = PvzColors.StoneDark,
    labelColor = PvzColors.StoneLightHighlight
)

@Composable
fun DashboardTab(
    controller: LauncherController,
    onPickBaseZip: () -> Unit,
    onPickBaseDir: () -> Unit,
    onAutoScanDevice: () -> Unit,
    onDeepScanFolder: () -> Unit,
    onImportDetectedSource: (DetectedAssetSource) -> Unit,
    onRunCompat: () -> Unit,
    onExportUiAssets: (UiAssetExportScope) -> Unit,
    onLaunchGame: (safeMode: Boolean, vanillaMode: Boolean) -> Unit
) {
    val pakTick = controller.pakAssetsVersion
    var showUiExportDialog by remember { mutableStateOf(false) }

    val enabledSet = remember(controller.resolveReport) {
        controller.resolveReport.orderedLoaded.map { normalizeModId(it.mod.manifest.uniqueId) }.toSet()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Concept B: Carved Cracked Gravestone Arch Header + Real PvZ FlagMeter
        PvzGravestoneArchHeader(
            profileName = controller.activeProfile.displayName,
            activeMods = controller.resolveReport.orderedLoaded.size,
            totalMods = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        // Crash Recovery Stone Plaque (if previous :game session crashed)
        controller.lastCrash?.let { crash ->
            PvzStonePlaque(danger = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = PvzColors.DangerRed)
                    Text(
                        "Önceki Oturum Beklenmedik Şekilde Kapandı",
                        color = PvzColors.InkOutline,
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp
                    )
                }
                Text(
                    "Aşama: ${crash.stage} • Etkin Mod: ${crash.activeMod.ifBlank { "Bilinmiyor" }}",
                    color = Color(0xFF6B1712),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (crash.activeMod.isNotBlank() && crash.activeMod != "SMAPI") {
                        PvzStoneButton(
                            text = "Sorunlu Modu Kapat",
                            onClick = { controller.disableCrashCulpritAndDismiss() },
                            accentDanger = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    PvzStoneButton(
                        text = "Yoksay",
                        onClick = { controller.dismissCrashBanner() },
                        modifier = Modifier.weight(0.6f)
                    )
                }
            }
        }

        // Captured Launcher / Preflight Kotlin crash trace (if any occurred)
        controller.lastLauncherCrash?.let { trace ->
            PvzStonePlaque(danger = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = PvzColors.DangerRed)
                    Text(
                        "Son Launcher Çökme Raporu Yakalandı",
                        color = PvzColors.InkOutline,
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp
                    )
                }
                Text(
                    text = trace.lineSequence().take(8).joinToString("\n"),
                    color = Color(0xFF5D110D),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    lineHeight = 13.5.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PvzStoneButton(
                        text = "Log ZIP Paylaş",
                        onClick = { controller.shareLogsZip() },
                        accentTurquoise = true,
                        leadingVector = Icons.Default.Share,
                        modifier = Modifier.weight(1f)
                    )
                    PvzStoneButton(
                        text = "Temizle",
                        onClick = { controller.dismissCrashBanner() },
                        modifier = Modifier.weight(0.7f)
                    )
                }
            }
        }

        // Main Gravestone Body (Concept B: carved stone plaques + real PvZ icons + turquoise checkboxes)
        PvzGravestoneBody {
            // Quick profile switcher chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (p in controller.profiles) {
                    FilterChip(
                        selected = p.profileId == controller.activeProfile.profileId,
                        onClick = { controller.selectProfile(p.profileId) },
                        label = { Text(p.displayName, fontWeight = FontWeight.Bold) },
                        colors = stoneFilterChipColors()
                    )
                }
            }

            // Quick Toggle Preview of Top Installed Mods directly on the Gravestone (matches Concept B!)
            if (controller.installedMods.isNotEmpty()) {
                controller.installedMods.take(5).forEach { mod ->
                    val isOn = normalizeModId(mod.manifest.uniqueId) in enabledSet
                    val iconBmp = remember(mod.rootPath, pakTick) {
                        PvzPakAssetCache.getModIcon(mod.rootPath)
                            ?: PvzPakAssetCache.pickFallbackIconForMod(mod.manifest.uniqueId, mod.manifest.tags)
                    }
                    PvzStonePlaque(highlighted = isOn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PvzRealIcon(
                                assetKey = PvzAssetKey.PEASHOOTER_ICON,
                                customBitmap = iconBmp,
                                fallbackVector = Icons.Default.Extension,
                                fallbackTint = PvzColors.InkOutline,
                                modifier = Modifier.size(34.dp)
                            )
                            Box(
                                Modifier
                                    .width(1.5.dp)
                                    .height(28.dp)
                                    .background(PvzColors.StoneDark.copy(alpha = 0.45f))
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = mod.manifest.displayName(),
                                    color = PvzColors.InkOutline,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "v${mod.manifest.version} • ${mod.manifest.author}",
                                    color = PvzColors.InkMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            PvzStoneCheckbox(
                                checked = isOn,
                                onCheckedChange = { controller.toggleModEnabled(mod.manifest.uniqueId, it) }
                            )
                        }
                    }
                }
            }

            // In-Game Mezar Taşı Overlay Toggle Plaque
            PvzStonePlaque(highlighted = controller.showInGameOverlay) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PvzRealIcon(
                        assetKey = PvzAssetKey.SHOVEL,
                        fallbackVector = Icons.Default.Settings,
                        modifier = Modifier.size(30.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Oyun İçi Mezar Taşı MOD Menüsü",
                            color = PvzColors.InkOutline,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp
                        )
                        Text(
                            "Konsol, canlı GMCM ayarları ve aktif mod durumu",
                            color = PvzColors.InkMuted,
                            fontSize = 11.sp
                        )
                    }
                    PvzStoneCheckbox(
                        checked = controller.showInGameOverlay,
                        onCheckedChange = { controller.showInGameOverlay = it },
                        size = 34.dp
                    )
                }
            }

            // Primary Carved Gravestone Play Slab ("MODLU OYNA")
            PvzGravestonePlayButton(
                text = if (controller.activeProfile.vanillaMode) "VANİLYA OYNA" else "MODLU OYNA",
                enabled = controller.hasBaseAssets && !controller.isBusy,
                onClick = { onLaunchGame(false, controller.activeProfile.vanillaMode) }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PvzStoneButton(
                    text = "Saf Vanilya",
                    onClick = { onLaunchGame(false, true) },
                    enabled = controller.hasBaseAssets && !controller.isBusy,
                    leadingAsset = PvzAssetKey.SUN_ICON,
                    leadingVector = Icons.Default.Extension,
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "Güvenli Mod",
                    onClick = { onLaunchGame(true, false) },
                    enabled = controller.hasBaseAssets && !controller.isBusy,
                    leadingVector = Icons.Default.Shield,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Base GOTY Assets & Sprite Exporter Gravestone Section
        PvzGravestoneBody {
            PvzStonePlaque(highlighted = controller.hasBaseAssets, danger = !controller.hasBaseAssets) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PvzRealIcon(
                        assetKey = if (controller.hasBaseAssets) PvzAssetKey.TROPHY else PvzAssetKey.BRAIN,
                        fallbackVector = Icons.Default.FolderOpen,
                        modifier = Modifier.size(30.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (controller.hasBaseAssets) "GOTY Oyun Dosyaları Hazır"
                            else "Oyun Dosyaları Eksik (main.pak)",
                            color = PvzColors.InkOutline,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                        Text(
                            "main.pak & properties/ buradan okunur; orijinal dosyalara dokunulmaz.",
                            color = PvzColors.InkMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PvzStoneButton(
                        text = "ZIP / APK",
                        onClick = onPickBaseZip,
                        enabled = !controller.isBusy,
                        accentTurquoise = !controller.hasBaseAssets,
                        modifier = Modifier.weight(1f)
                    )
                    PvzStoneButton(
                        text = "Klasör",
                        onClick = onPickBaseDir,
                        enabled = !controller.isBusy,
                        leadingVector = Icons.Default.FolderOpen,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PvzStoneButton(
                        text = "Cihazda Tara",
                        onClick = onAutoScanDevice,
                        enabled = !controller.isBusy,
                        leadingVector = Icons.Default.Search,
                        modifier = Modifier.weight(1f)
                    )
                    PvzStoneButton(
                        text = "Klasörde Bul",
                        onClick = onDeepScanFolder,
                        enabled = !controller.isBusy,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (controller.hasBaseAssets) {
                    PvzStoneButton(
                        text = "Görsel & Bitki Sprite Paketi Dışa Aktar",
                        onClick = { showUiExportDialog = true },
                        enabled = !controller.isBusy,
                        accentLime = true,
                        leadingAsset = PvzAssetKey.ALMANAC,
                        leadingVector = Icons.Default.Image,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = onRunCompat, enabled = !controller.isBusy) {
                        Text(
                            "Steam / Çok-Dilli GOTY Uyumluluk Yamasını Kontrol Et",
                            color = PvzColors.TwilightPurple,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (controller.resolveReport.errors.isNotEmpty() || controller.conflicts.isNotEmpty()) {
                PvzStonePlaque(warning = true) {
                    Text("Mod Uyarıları & Örtüşmeler", fontWeight = FontWeight.Black, color = PvzColors.InkOutline)
                    controller.resolveReport.errors.take(5).forEach {
                        Text("• $it", fontSize = 12.sp, color = PvzColors.DangerRed, fontWeight = FontWeight.SemiBold)
                    }
                    controller.conflicts.take(5).forEach {
                        Text(
                            "• Örtüşme: ${it.virtualPath} (kazanan: ${it.winnerModId})",
                            fontSize = 12.sp,
                            color = PvzColors.InkOutline
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    if (showUiExportDialog) {
        UiAssetsExportDialog(
            onDismiss = { showUiExportDialog = false },
            onSelectScope = { scope ->
                showUiExportDialog = false
                onExportUiAssets(scope)
            }
        )
    }

    controller.lastScanResult?.let { scan ->
        AlertDialog(
            onDismissRequest = { controller.lastScanResult = null },
            containerColor = PvzColors.StoneLight,
            title = { Text("PvZ Veri Tarama Sonucu", color = PvzColors.InkOutline, fontWeight = FontWeight.Black) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    scan.notes.forEach { note ->
                        Text(note, fontSize = 12.5.sp, color = PvzColors.InkOutline)
                    }
                    if (scan.candidates.isNotEmpty()) {
                        HorizontalDivider(color = PvzColors.StoneDark)
                        scan.candidates.forEach { src ->
                            PvzStonePlaque(highlighted = true) {
                                Text(src.label, fontWeight = FontWeight.Bold, color = PvzColors.InkOutline)
                                Text(src.detail, fontSize = 11.5.sp, color = PvzColors.InkMuted)
                                PvzStoneButton(
                                    text = "İçe Aktar",
                                    onClick = { onImportDetectedSource(src) },
                                    enabled = !controller.isBusy,
                                    accentLime = true
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                PvzStoneButton(
                    text = "Klasör Seç & Tara",
                    onClick = {
                        controller.lastScanResult = null
                        onDeepScanFolder()
                    },
                    accentLime = true
                )
            },
            dismissButton = {
                TextButton(onClick = { controller.lastScanResult = null }) {
                    Text("Kapat", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
fun ModsTab(
    controller: LauncherController,
    onPickModZip: () -> Unit,
    onInstallModUrl: (String) -> Unit
) {
    val pakTick = controller.pakAssetsVersion
    var query by remember { mutableStateOf("") }
    var editingConfigMod by remember { mutableStateOf<InstalledMod?>(null) }
    var deletingMod by remember { mutableStateOf<InstalledMod?>(null) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    val statusById = remember(controller.resolveReport) {
        val map = mutableMapOf<String, Pair<ResolveStatus, String>>()
        controller.resolveReport.orderedLoaded.forEach {
            map[normalizeModId(it.mod.manifest.uniqueId)] = it.status to it.reason
        }
        controller.resolveReport.skipped.forEach {
            map[normalizeModId(it.mod.manifest.uniqueId)] = it.status to it.reason
        }
        map
    }

    val orderedMods = remember(controller.installedMods, controller.activeProfile.loadOrder, query) {
        val orderRank = controller.activeProfile.loadOrder.mapIndexed { i, id -> normalizeModId(id) to i }.toMap()
        controller.installedMods
            .filter {
                query.isBlank() ||
                    it.manifest.displayName().contains(query, ignoreCase = true) ||
                    it.manifest.uniqueId.contains(query, ignoreCase = true)
            }
            .sortedWith(compareBy({ orderRank[normalizeModId(it.manifest.uniqueId)] ?: 99999 }, { it.manifest.displayName().lowercase() }))
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PvzGravestoneArchHeader(
            profileName = "Mod Almanağı",
            activeMods = controller.resolveReport.orderedLoaded.size,
            totalMods = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        PvzGravestoneBody(modifier = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PvzStoneButton(
                    text = ".pvzmod / .zip",
                    onClick = onPickModZip,
                    enabled = !controller.isBusy,
                    accentLime = true,
                    leadingVector = Icons.Default.Add,
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "URL / GitHub",
                    onClick = { showUrlDialog = true },
                    enabled = !controller.isBusy,
                    accentTurquoise = true,
                    leadingVector = Icons.Default.CloudDownload,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Mod ara...") },
                    singleLine = true,
                    colors = pvzStoneTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "Yerleşikler",
                    onClick = { controller.restoreBuiltinMods() },
                    enabled = !controller.isBusy
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(orderedMods, key = { it.manifest.uniqueId }) { mod ->
                    val normId = normalizeModId(mod.manifest.uniqueId)
                    val (status, reason) = statusById[normId] ?: (ResolveStatus.DISABLED to "")
                    val enabled = status != ResolveStatus.DISABLED
                    val hasResolveErr = status != ResolveStatus.LOADED && status != ResolveStatus.DISABLED
                    val iconBmp = remember(mod.rootPath, pakTick) {
                        PvzPakAssetCache.getModIcon(mod.rootPath)
                            ?: PvzPakAssetCache.pickFallbackIconForMod(mod.manifest.uniqueId, mod.manifest.tags)
                    }

                    PvzStonePlaque(highlighted = enabled && !hasResolveErr, danger = hasResolveErr) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PvzRealIcon(
                                assetKey = PvzAssetKey.PEASHOOTER_ICON,
                                customBitmap = iconBmp,
                                fallbackVector = Icons.Default.Extension,
                                modifier = Modifier.size(38.dp)
                            )
                            Box(
                                Modifier
                                    .width(1.5.dp)
                                    .height(34.dp)
                                    .background(PvzColors.StoneDark.copy(alpha = 0.45f))
                            )
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        mod.manifest.displayName(),
                                        color = PvzColors.InkOutline,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (hasResolveErr) {
                                        PvzStatusPill("Sorunlu", PvzColors.DangerRed)
                                    }
                                }
                                Text(
                                    "${mod.manifest.uniqueId} • v${mod.manifest.version} • ${mod.manifest.author}",
                                    color = PvzColors.InkMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            PvzStoneCheckbox(
                                checked = enabled,
                                onCheckedChange = { controller.toggleModEnabled(mod.manifest.uniqueId, it) }
                            )
                        }

                        if (mod.manifest.description.isNotBlank()) {
                            Text(
                                mod.manifest.description,
                                color = PvzColors.InkOutline.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                        if (reason.isNotBlank() && hasResolveErr) {
                            Text(reason, color = PvzColors.DangerRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { controller.moveModOrder(mod.manifest.uniqueId, -1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Yukarı", tint = PvzColors.InkOutline)
                            }
                            IconButton(
                                onClick = { controller.moveModOrder(mod.manifest.uniqueId, +1) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Aşağı", tint = PvzColors.InkOutline)
                            }
                            if (mod.hasConfigSchema) {
                                PvzStoneButton(
                                    text = "Ayarlar",
                                    onClick = { editingConfigMod = mod },
                                    accentTurquoise = true,
                                    leadingVector = Icons.Default.Settings,
                                    modifier = Modifier.height(34.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { deletingMod = mod },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Sil", tint = PvzColors.DangerRed)
                            }
                        }
                    }
                }
            }
        }
    }

    deletingMod?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingMod = null },
            containerColor = PvzColors.StoneLight,
            title = { Text("Modu Sil?", color = PvzColors.InkOutline, fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "'${target.manifest.displayName()}' (${target.manifest.uniqueId}) cihazdan kalıcı olarak silinecek.",
                    color = PvzColors.InkOutline
                )
            },
            confirmButton = {
                PvzStoneButton(
                    text = "Sil",
                    onClick = {
                        controller.deleteMod(target.manifest.uniqueId)
                        deletingMod = null
                    },
                    accentDanger = true
                )
            },
            dismissButton = {
                TextButton(onClick = { deletingMod = null }) {
                    Text("İptal", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            containerColor = PvzColors.StoneLight,
            title = { Text("URL veya GitHub'dan Mod İndir", color = PvzColors.InkOutline, fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Doğrudan .pvzmod / .zip linki veya GitHub repo bağlantısı yapıştır.",
                        color = PvzColors.InkMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("https://...") },
                        singleLine = true,
                        colors = pvzStoneTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            IconButton(onClick = {
                                clipboard.getText()?.text?.trim()?.let { urlInput = it }
                            }) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "Yapıştır", tint = PvzColors.TwilightPurple)
                            }
                        }
                    )
                }
            },
            confirmButton = {
                PvzStoneButton(
                    text = "İndir & Kur",
                    onClick = {
                        val target = urlInput.trim()
                        showUrlDialog = false
                        if (target.isNotEmpty()) {
                            onInstallModUrl(target)
                            urlInput = ""
                        }
                    },
                    enabled = urlInput.isNotBlank() && !controller.isBusy,
                    accentLime = true
                )
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) {
                    Text("İptal", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    editingConfigMod?.let { mod ->
        val schema = remember(mod) { controller.loadConfigSchema(mod) }
        if (schema != null) {
            GmcmConfigDialog(
                mod = mod,
                schema = schema,
                initialValues = controller.loadModConfig(mod.manifest.uniqueId),
                onDismiss = { editingConfigMod = null },
                onSave = { newCfg ->
                    controller.saveModConfig(mod.manifest.uniqueId, newCfg)
                    editingConfigMod = null
                }
            )
        }
    }
}

@Composable
private fun GmcmConfigDialog(
    mod: InstalledMod,
    schema: ConfigSchema,
    initialValues: JsonObject,
    onDismiss: () -> Unit,
    onSave: (JsonObject) -> Unit
) {
    val values = remember(mod.manifest.uniqueId) {
        mutableStateMapOf<String, JsonElement>().apply {
            for (f in schema.fields) {
                val existing = initialValues[f.key] ?: f.default
                if (existing != null) put(f.key, existing)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PvzColors.StoneLight,
        title = {
            Text(
                schema.title.ifBlank { "${mod.manifest.displayName()} Ayarları" },
                color = PvzColors.InkOutline,
                fontWeight = FontWeight.Black
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (field in schema.fields) {
                    val label = field.label.ifBlank { field.key }
                    when (field.type.lowercase()) {
                        "bool" -> {
                            val checked = values[field.key]?.jsonPrimitive?.booleanOrNull ?: false
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, fontWeight = FontWeight.Bold, color = PvzColors.InkOutline)
                                    if (field.description.isNotBlank())
                                        Text(field.description, fontSize = 11.5.sp, color = PvzColors.InkMuted)
                                }
                                PvzStoneCheckbox(
                                    checked = checked,
                                    onCheckedChange = { values[field.key] = JsonPrimitive(it) },
                                    size = 32.dp
                                )
                            }
                        }
                        "int", "float" -> {
                            val min = (field.min ?: 0.0).toFloat()
                            val max = (field.max ?: 100.0).toFloat()
                            val cur = (values[field.key]?.jsonPrimitive?.doubleOrNull ?: min.toDouble()).toFloat()
                                .coerceIn(min, max)
                            Column {
                                val displayVal = if (field.type.lowercase() == "int") cur.roundToInt().toString()
                                else String.format("%.2f", cur)
                                Text("$label: $displayVal", fontWeight = FontWeight.Bold, color = PvzColors.InkOutline)
                                if (field.description.isNotBlank())
                                    Text(field.description, fontSize = 11.5.sp, color = PvzColors.InkMuted)
                                Slider(
                                    value = cur,
                                    valueRange = min..max,
                                    colors = SliderDefaults.colors(
                                        thumbColor = PvzColors.WoodMid,
                                        activeTrackColor = PvzColors.AcidLimeDeep,
                                        inactiveTrackColor = PvzColors.StoneDark
                                    ),
                                    onValueChange = { v ->
                                        values[field.key] = if (field.type.lowercase() == "int")
                                            JsonPrimitive(v.roundToInt()) else JsonPrimitive(v.toDouble())
                                    }
                                )
                            }
                        }
                        "enum" -> {
                            val cur = values[field.key]?.jsonPrimitive?.content ?: field.options.firstOrNull().orEmpty()
                            Column {
                                Text(label, fontWeight = FontWeight.Bold, color = PvzColors.InkOutline)
                                if (field.description.isNotBlank())
                                    Text(field.description, fontSize = 11.5.sp, color = PvzColors.InkMuted)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    for (opt in field.options) {
                                        FilterChip(
                                            selected = opt == cur,
                                            onClick = { values[field.key] = JsonPrimitive(opt) },
                                            label = { Text(opt, fontWeight = FontWeight.Bold) },
                                            colors = stoneFilterChipColors()
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            val cur = values[field.key]?.jsonPrimitive?.content ?: ""
                            OutlinedTextField(
                                value = cur,
                                onValueChange = { values[field.key] = JsonPrimitive(it) },
                                label = { Text(label) },
                                singleLine = true,
                                colors = pvzStoneTextFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    HorizontalDivider(color = PvzColors.StoneDark.copy(alpha = 0.4f))
                }
            }
        },
        confirmButton = {
            PvzStoneButton(
                text = "Kaydet",
                onClick = { onSave(JsonObject(values.toMap())) },
                accentLime = true
            )
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    for (f in schema.fields) f.default?.let { values[f.key] = it }
                }) { Text("Sıfırla", color = PvzColors.TwilightPurple, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onDismiss) { Text("İptal", color = PvzColors.InkOutline) }
            }
        }
    )
}

@Composable
fun ProfilesTab(
    controller: LauncherController,
    onExportSaves: () -> Unit,
    onImportSaves: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PvzGravestoneArchHeader(
            profileName = "Profiller & Kayıtlar",
            activeMods = controller.resolveReport.orderedLoaded.size,
            totalMods = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        PvzGravestoneBody {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Yeni profil adı (ör: Kaos)") },
                    singleLine = true,
                    colors = pvzStoneTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "Oluştur",
                    onClick = {
                        controller.createProfile(newName, cloneFromCurrent = true)
                        newName = ""
                    },
                    enabled = newName.isNotBlank(),
                    accentLime = true
                )
            }

            for (p in controller.profiles) {
                val isActive = p.profileId == controller.activeProfile.profileId
                PvzStonePlaque(highlighted = isActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PvzRealIcon(
                            assetKey = if (p.vanillaMode) PvzAssetKey.SUN_ICON else PvzAssetKey.SHOVEL,
                            fallbackVector = Icons.Default.Extension,
                            modifier = Modifier.size(32.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(p.displayName, fontWeight = FontWeight.Black, color = PvzColors.InkOutline, fontSize = 14.5.sp)
                            Text(
                                if (p.vanillaMode) "Saf Vanilya (Modsuz)" else "ID: ${p.profileId}",
                                fontSize = 11.5.sp,
                                color = PvzColors.InkMuted
                            )
                        }
                        if (!isActive) {
                            PvzStoneButton(
                                text = "Seç",
                                onClick = { controller.selectProfile(p.profileId) },
                                accentTurquoise = true,
                                modifier = Modifier.height(34.dp)
                            )
                        } else {
                            PvzStatusPill("✓ AKTİF", PvzColors.AcidLime, PvzColors.InkOutline)
                        }
                        if (p.profileId != "default" && p.profileId != "vanilla") {
                            IconButton(onClick = { controller.deleteProfile(p.profileId) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Sil", tint = PvzColors.DangerRed)
                            }
                        }
                    }
                }
            }

            PvzStonePlaque {
                Text(
                    "Aktif Profil Kayıtları (${controller.activeProfile.displayName})",
                    fontWeight = FontWeight.Black,
                    color = PvzColors.InkOutline,
                    fontSize = 14.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PvzStoneButton(
                        text = "Yedekle (ZIP)",
                        onClick = onExportSaves,
                        accentLime = true,
                        modifier = Modifier.weight(1f)
                    )
                    PvzStoneButton(
                        text = "Yükle (ZIP)",
                        onClick = onImportSaves,
                        accentTurquoise = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (controller.saveSummaries.isEmpty()) {
                    Text("Henüz .v4 bölüm kaydı bulunamadı.", fontSize = 12.sp, color = PvzColors.InkMuted)
                } else {
                    for (s in controller.saveSummaries) {
                        Text(
                            "• ${s.fileName} (${s.sizeBytes / 1024} KB) • CRC: ${if (s.crcValid) "OK" else "BOZUK"} • Modlar: ${
                                if (s.modIds.isEmpty()) "Vanilya" else s.modIds.joinToString()
                            }",
                            fontSize = 11.5.sp,
                            color = PvzColors.InkOutline
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StudioTab(
    controller: LauncherController,
    onExportStudioZip: (QuickModSpec) -> Unit,
    onExportUiAssets: (UiAssetExportScope) -> Unit
) {
    var showUiExportDialog by remember { mutableStateOf(false) }
    var modId by remember { mutableStateOf("oyuncu.benimmodum") }
    var modName by remember { mutableStateOf("Benim Süper Modum") }
    var plantKey by remember { mutableStateOf("peashooter") }
    var plantCost by remember { mutableStateOf("50") }
    var plantHealth by remember { mutableStateOf("600") }
    var fusionBase by remember { mutableStateOf("peashooter") }
    var fusionCatalyst by remember { mutableStateOf("torchwood") }
    var fusionResult by remember { mutableStateOf("gatling_pea") }
    val tweaks = remember { mutableStateListOf<QuickPlantTweak>() }
    val fusions = remember { mutableStateListOf<QuickFusionSpec>() }
    var luaCode by remember {
        mutableStateOf(
            """local mod = ...
mod.events.on("LevelStarted", function(e)
    mod.board.addSun(250)
    mod.board.displayAdvice("Özel modun aktif! +250 Güneş!")
end)
"""
        )
    }

    fun buildSpec(): QuickModSpec = QuickModSpec(
        uniqueId = modId,
        name = modName,
        author = "Oyuncu",
        description = "PvZ Studio Lite ile telefonda oluşturuldu",
        plantTweaks = tweaks.toList(),
        fusions = fusions.toList(),
        luaScript = luaCode
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PvzGravestoneArchHeader(
            profileName = "Mod Stüdyosu",
            activeMods = controller.resolveReport.orderedLoaded.size,
            totalMods = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        PvzGravestoneBody {
            if (controller.hasBaseAssets) {
                PvzStonePlaque(highlighted = true) {
                    Text("Görsel / Bitki Sprite & AI Şablonu Dışa Aktar", fontWeight = FontWeight.Black, color = PvzColors.InkOutline)
                    Text(
                        "main.pak'tan ana menü butonlarını veya 49+ bitkinin şeffaf parçalarını + piksel haritasını .pvzmod.zip olarak çıkar.",
                        fontSize = 11.5.sp,
                        color = PvzColors.InkMuted
                    )
                    PvzStoneButton(
                        text = "Görsel & Bitki Sprite Paketi Dışa Aktar",
                        onClick = { showUiExportDialog = true },
                        enabled = !controller.isBusy,
                        accentLime = true,
                        leadingAsset = PvzAssetKey.ALMANAC,
                        leadingVector = Icons.Default.Image,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (showUiExportDialog) {
                UiAssetsExportDialog(
                    onDismiss = { showUiExportDialog = false },
                    onSelectScope = { scope ->
                        showUiExportDialog = false
                        onExportUiAssets(scope)
                    }
                )
            }

            PvzStonePlaque {
                OutlinedTextField(value = modName, onValueChange = { modName = it }, label = { Text("Mod Adı") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = modId, onValueChange = { modId = it }, label = { Text("Benzersiz ID (ör: oyuncu.supermod)") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.fillMaxWidth())
            }

            PvzStonePlaque {
                Text("1. Bitki İstatistik Değişikliği (JSON)", fontWeight = FontWeight.Black, color = PvzColors.InkOutline)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = plantKey, onValueChange = { plantKey = it }, label = { Text("Bitki") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(1.4f))
                    OutlinedTextField(value = plantCost, onValueChange = { plantCost = it }, label = { Text("Güneş") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(0.8f))
                    OutlinedTextField(value = plantHealth, onValueChange = { plantHealth = it }, label = { Text("Can") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(0.8f))
                }
                PvzStoneButton(
                    text = "+ İstatistik Değişikliği Ekle",
                    onClick = { tweaks += QuickPlantTweak(plantKey.trim(), plantCost.toIntOrNull(), null, plantHealth.toIntOrNull()) },
                    accentTurquoise = true
                )
                tweaks.forEach { t ->
                    Text("• ${t.plantKey}: Maliyet=${t.cost ?: "-"}, Can=${t.health ?: "-"}", fontSize = 12.sp, color = PvzColors.InkOutline)
                }
            }

            PvzStonePlaque {
                Text("2. PvZ Füzyon / Hibrit Tarifi", fontWeight = FontWeight.Black, color = PvzColors.InkOutline)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = fusionBase, onValueChange = { fusionBase = it }, label = { Text("Taban") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = fusionCatalyst, onValueChange = { fusionCatalyst = it }, label = { Text("+ Üstüne") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = fusionResult, onValueChange = { fusionResult = it }, label = { Text("= Sonuç") }, singleLine = true, colors = pvzStoneTextFieldColors(), modifier = Modifier.weight(1f))
                }
                PvzStoneButton(
                    text = "+ Füzyon Tarifi Ekle",
                    onClick = { fusions += QuickFusionSpec("fusion_${fusions.size + 1}", fusionBase.trim(), fusionCatalyst.trim(), fusionResult.trim()) },
                    accentTurquoise = true
                )
                fusions.forEach { f ->
                    Text("• ${f.basePlant} + ${f.catalystPlant} → ${f.resultPlant}", fontSize = 12.sp, color = PvzColors.InkOutline)
                }
            }

            PvzStonePlaque {
                Text("3. Lua Script (Tam Programlanabilir)", fontWeight = FontWeight.Black, color = PvzColors.InkOutline)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = {
                            luaCode = """local mod = ...
mod.events.on("ZombieDamaged", function(e)
    e.damage = e.damage * 2
end)
"""
                        },
                        label = { Text("2x Hasar", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = PvzColors.StoneLightHighlight)
                    )
                    AssistChip(
                        onClick = {
                            luaCode = """local mod = ...
mod.events.on("SecondTicked", function()
    local st = mod.board.getState()
    if st.active and not st.paused then
        mod.board.addSun(25)
    end
end)
"""
                        },
                        label = { Text("Saniyede +25 Güneş", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = PvzColors.StoneLightHighlight)
                    )
                }
                OutlinedTextField(
                    value = luaCode,
                    onValueChange = { luaCode = it },
                    textStyle = PvzInkTextStyle.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 6,
                    maxLines = 12,
                    colors = pvzStoneTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                PvzStoneButton(
                    text = "Kur & Aktif Et",
                    onClick = { controller.installStudioMod(buildSpec()) },
                    accentLime = true,
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = ".pvzmod Dışa Aktar",
                    onClick = { onExportStudioZip(buildSpec()) },
                    accentTurquoise = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun ConsoleTab(
    controller: LauncherController,
    onShareSingleLog: (List<String>) -> Unit,
    onShareLogsZip: () -> Unit,
    onSaveSingleLog: (List<String>) -> Unit,
    onSaveLogsZip: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var filterMode by remember { mutableStateOf(0) } // 0=All, 1=Warn+, 2=Error
    var searchQuery by remember { mutableStateOf("") }
    var showSaveMenu by remember { mutableStateOf(false) }

    val filtered = remember(controller.logLines, filterMode, searchQuery) {
        controller.logLines.filter { line ->
            val levelPass = when (filterMode) {
                1 -> line.contains("WARN") || line.contains("ERROR") || line.contains("ALERT")
                2 -> line.contains("ERROR") || line.contains("ALERT")
                else -> true
            }
            val queryPass = searchQuery.isBlank() || line.contains(searchQuery, ignoreCase = true)
            levelPass && queryPass
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PvzGravestoneArchHeader(
            profileName = "SMAPI Günlüğü",
            activeMods = controller.resolveReport.orderedLoaded.size,
            totalMods = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        PvzGravestoneBody(modifier = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                PvzStoneButton(
                    text = "Tekli Paylaş",
                    onClick = { onShareSingleLog(filtered) },
                    accentLime = true,
                    leadingVector = Icons.Default.Share,
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "ZIP Paylaş",
                    onClick = onShareLogsZip,
                    accentTurquoise = true,
                    leadingVector = Icons.Default.Archive,
                    modifier = Modifier.weight(1f)
                )
                PvzStoneButton(
                    text = "Kaydet",
                    onClick = { showSaveMenu = true },
                    leadingVector = Icons.Default.SaveAlt
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filterMode == 0, onClick = { filterMode = 0 }, label = { Text("Tümü", fontWeight = FontWeight.Bold) }, colors = stoneFilterChipColors())
                FilterChip(selected = filterMode == 1, onClick = { filterMode = 1 }, label = { Text("Uyarı+", fontWeight = FontWeight.Bold) }, colors = stoneFilterChipColors())
                FilterChip(selected = filterMode == 2, onClick = { filterMode = 2 }, label = { Text("Hata", fontWeight = FontWeight.Bold) }, colors = stoneFilterChipColors())
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { controller.refreshAll() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = PvzColors.AcidLime)
                }
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(filtered.joinToString("\n")))
                    controller.snackbarMessage = "Loglar panoya kopyalandı."
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala", tint = PvzColors.MoonTurquoise)
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Mod veya metin ara (ör: LuaVM, custom.acid)") },
                singleLine = true,
                colors = pvzStoneTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            // Zombie Note Parchment Log Sheet
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PvzColors.Parchment)
                    .border(BorderStroke(2.2.dp, PvzColors.InkOutline), RoundedCornerShape(12.dp))
            ) {
                val noteBg = PvzPakAssetCache.get(PvzAssetKey.ZOMBIENOTE)
                if (noteBg != null) {
                    Image(
                        bitmap = remember(noteBg) { noteBg.asImageBitmap() },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.16f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                "Eşleşen SMAPI log kaydı yok. Oyunu başlattığında renkli mod günlüğü burada görünecek.",
                                color = PvzColors.InkMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        items(filtered) { line ->
                            val color = when {
                                line.contains("ERROR") || line.contains("ALERT") -> Color(0xFFB52C27)
                                line.contains("WARN") -> Color(0xFF9A5B00)
                                line.contains("DEBUG") || line.contains("TRACE") -> Color(0xFF28538A)
                                else -> PvzColors.InkOutline
                            }
                            Text(
                                line,
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (line.contains("ERROR")) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp,
                                lineHeight = 14.5.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveMenu) {
        AlertDialog(
            onDismissRequest = { showSaveMenu = false },
            containerColor = PvzColors.StoneLight,
            title = { Text("Logları Cihaza Kaydet", color = PvzColors.InkOutline, fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Tekli .log dosyası veya tüm loglar + profil + mod listesini içeren .zip tanı paketi olarak kaydedebilirsin.",
                        color = PvzColors.InkMuted,
                        fontSize = 12.sp
                    )
                    PvzStoneButton(
                        text = "Tekli Log Kaydet (.log)",
                        onClick = {
                            showSaveMenu = false
                            onSaveSingleLog(filtered)
                        },
                        accentLime = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PvzStoneButton(
                        text = "Tam Tanı Paketi Kaydet (.zip)",
                        onClick = {
                            showSaveMenu = false
                            onSaveLogsZip()
                        },
                        accentTurquoise = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSaveMenu = false }) {
                    Text("Kapat", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun UiAssetsExportDialog(
    onDismiss: () -> Unit,
    onSelectScope: (UiAssetExportScope) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PvzColors.StoneLight,
        title = { Text("Görsel & Sprite Şablonu Dışa Aktar", color = PvzColors.InkOutline, fontWeight = FontWeight.Black) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "main.pak dosyandan seçtiğin kategorideki görseller şeffaf 32-bit PNG + rehber ile .pvzmod.zip şablonu olarak kaydedilir.",
                    color = PvzColors.InkMuted,
                    fontSize = 12.sp
                )
                HorizontalDivider(color = PvzColors.StoneDark)
                Text("Bitki & Karakter Sprite Paketleri", fontWeight = FontWeight.Black, color = PvzColors.InkOutline, fontSize = 13.sp)
                PvzStoneButton(
                    text = "Tüm Bitkiler + Mermiler & AI Rehberi",
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_ONLY) },
                    accentLime = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PvzStoneButton(
                    text = "Tüm Bitkiler + Zombiler (Tam Paket)",
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_AND_ZOMBIES) },
                    accentTurquoise = true,
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = PvzColors.StoneDark)
                Text("Menü & Arayüz Çeviri Paketleri", fontWeight = FontWeight.Black, color = PvzColors.InkOutline, fontSize = 13.sp)
                PvzStoneButton(
                    text = "Ana Menü & Banner'lar (Hızlı)",
                    onClick = { onSelectScope(UiAssetExportScope.MAIN_MENU_AND_BANNERS) },
                    modifier = Modifier.fillMaxWidth()
                )
                PvzStoneButton(
                    text = "Tüm UI, Dükkan, Almanak & Mektuplar",
                    onClick = { onSelectScope(UiAssetExportScope.ALL_UI_AND_NOTES) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("İptal", color = PvzColors.InkOutline, fontWeight = FontWeight.Bold)
            }
        }
    )
}
