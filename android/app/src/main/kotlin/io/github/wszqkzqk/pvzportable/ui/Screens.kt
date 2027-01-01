package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wszqkzqk.pvzportable.game.DetectedAssetSource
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
private fun pvzChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = PvzColors.GrassAction,
    selectedLabelColor = Color.White,
    containerColor = PvzColors.StoneSurface,
    labelColor = PvzColors.ParchmentCream
)

@Composable
private fun pvzSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = PvzColors.SunGold,
    checkedTrackColor = PvzColors.GrassAction,
    uncheckedThumbColor = PvzColors.LeafMuted,
    uncheckedTrackColor = PvzColors.StoneSurface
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
    var showUiExportDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Illustrated PvZ Backyard Hero Header
        PvzHeroBannerCard(
            profileName = controller.activeProfile.displayName,
            loadedCount = controller.resolveReport.orderedLoaded.size,
            installedCount = controller.installedMods.size,
            hasBaseAssets = controller.hasBaseAssets
        )

        // Crash recovery banner if last :game session terminated abnormally
        controller.lastCrash?.let { crash ->
            PvzWoodCard(
                borderColor = PvzColors.DangerRed,
                innerColor = PvzColors.DangerBg
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = PvzColors.WarningAmber)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Önceki Oyun Oturumu Beklenmedik Şekilde Kapandı",
                        color = PvzColors.ParchmentCream,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Text(
                    "Aşama: ${crash.stage} • Etkin Mod: ${crash.activeMod.ifBlank { "Bilinmiyor" }}",
                    color = Color(0xFFFFD4D2),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (crash.activeMod.isNotBlank() && crash.activeMod != "SMAPI") {
                        Button(
                            onClick = { controller.disableCrashCulpritAndDismiss() },
                            colors = ButtonDefaults.buttonColors(containerColor = PvzColors.DangerRed)
                        ) {
                            Text("Modu Kapat")
                        }
                    }
                    OutlinedButton(onClick = { controller.dismissCrashBanner() }) {
                        Text("Yoksay")
                    }
                }
            }
        }

        // Launch Card (Wooden Framed)
        PvzWoodCard {
            PvzWoodPlankHeader(
                title = "Bahçeye Gir & Oyna",
                subtitle = "Başlatmadan önce tüm modlar SMAPI denetiminden geçer"
            )

            // Quick Profile switcher chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (p in controller.profiles) {
                    FilterChip(
                        selected = p.profileId == controller.activeProfile.profileId,
                        onClick = { controller.selectProfile(p.profileId) },
                        label = { Text(p.displayName) },
                        colors = pvzChipColors()
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Oyun İçi Kayan 'MOD' Konsolu & GMCM",
                        color = PvzColors.ParchmentCream,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                    Text(
                        "PvZ temalı konsol, canlı ayarlar ve mod durumu",
                        color = PvzColors.LeafMuted,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = controller.showInGameOverlay,
                    onCheckedChange = { controller.showInGameOverlay = it },
                    colors = pvzSwitchColors()
                )
            }

            Button(
                onClick = { onLaunchGame(false, controller.activeProfile.vanillaMode) },
                enabled = controller.hasBaseAssets && !controller.isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PvzColors.GrassAction,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (controller.activeProfile.vanillaMode) "Saf Vanilya Başlat"
                    else "Modlu Oyunu Başlat (SMAPI Denetimli)",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onLaunchGame(false, true) },
                    enabled = controller.hasBaseAssets && !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.WoodBorder),
                    modifier = Modifier.weight(1f)
                ) { Text("Vanilya", color = PvzColors.ParchmentCream) }
                OutlinedButton(
                    onClick = { onLaunchGame(true, false) },
                    enabled = controller.hasBaseAssets && !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.WoodBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp), tint = PvzColors.SunGold)
                    Spacer(Modifier.width(4.dp))
                    Text("Güvenli Mod", color = PvzColors.ParchmentCream)
                }
            }
        }

        // Base Game Assets Card
        PvzGardenCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (controller.hasBaseAssets) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (controller.hasBaseAssets) PvzColors.GrassBright else PvzColors.DangerRed
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (controller.hasBaseAssets) "Temel Oyun Dosyaları Hazır (main.pak + properties/)"
                    else "Oyun Dosyaları Eksik (main.pak + properties/ gerekli)",
                    color = PvzColors.ParchmentCream,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                "Yasal Plants vs. Zombies: GOTY Edition kopyandan main.pak ve properties/ klasörünü ZIP veya klasör olarak seç. Orijinal dosyalara asla dokunulmaz.",
                color = PvzColors.LeafMuted,
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onPickBaseZip,
                    enabled = !controller.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.WoodMid, contentColor = PvzColors.ParchmentCream),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("ZIP / APK")
                }
                OutlinedButton(
                    onClick = onPickBaseDir,
                    enabled = !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.WoodBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = PvzColors.SunGold)
                    Spacer(Modifier.width(4.dp))
                    Text("Klasör", color = PvzColors.ParchmentCream)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onAutoScanDevice,
                    enabled = !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.StoneBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = PvzColors.GrassBright)
                    Spacer(Modifier.width(4.dp))
                    Text("Cihazda Tara", color = PvzColors.ParchmentCream)
                }
                OutlinedButton(
                    onClick = onDeepScanFolder,
                    enabled = !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.StoneBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Klasörde Bul", color = PvzColors.ParchmentCream)
                }
            }
            if (controller.hasBaseAssets) {
                OutlinedButton(
                    onClick = { showUiExportDialog = true },
                    enabled = !controller.isBusy,
                    border = BorderStroke(1.dp, PvzColors.GrassBright.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = PvzColors.SunGold)
                    Spacer(Modifier.width(6.dp))
                    Text("Oyun Görselleri & Bitki Sprite'larını Dışa Aktar", color = PvzColors.ParchmentCream)
                }
                TextButton(onClick = onRunCompat, enabled = !controller.isBusy) {
                    Text("Steam / Çok-Dilli GOTY Uyumluluk Yamasını Kontrol Et", color = PvzColors.SunGold)
                }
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

        controller.lastScanResult?.let { scan ->
            AlertDialog(
                onDismissRequest = { controller.lastScanResult = null },
                containerColor = PvzColors.DeepMossSurface,
                title = { Text("Otomatik PvZ Veri Tarama Sonucu", color = PvzColors.SunGold, fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        scan.notes.forEach { note ->
                            Text(note, style = MaterialTheme.typography.bodySmall, color = PvzColors.ParchmentCream)
                        }
                        if (scan.candidates.isNotEmpty()) {
                            HorizontalDivider(color = PvzColors.StoneBorder)
                            scan.candidates.forEach { src ->
                                PvzGardenCard(containerColor = PvzColors.LawnCardAlt) {
                                    Text(src.label, fontWeight = FontWeight.Bold, color = PvzColors.ParchmentCream)
                                    Text(src.detail, style = MaterialTheme.typography.bodySmall, color = PvzColors.LeafMuted)
                                    Button(
                                        onClick = { onImportDetectedSource(src) },
                                        enabled = !controller.isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction)
                                    ) {
                                        Text("İçe Aktar")
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            controller.lastScanResult = null
                            onDeepScanFolder()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction)
                    ) { Text("Klasör Seç & Derin Tara") }
                },
                dismissButton = {
                    TextButton(onClick = { controller.lastScanResult = null }) { Text("Kapat") }
                }
            )
        }

        // Quick Diagnostics Card
        if (controller.resolveReport.errors.isNotEmpty() || controller.conflicts.isNotEmpty()) {
            PvzGardenCard(
                containerColor = PvzColors.WarningBg,
                borderColor = PvzColors.WarningAmber.copy(alpha = 0.7f)
            ) {
                Text("Mod Uyarıları & Örtüşmeler", fontWeight = FontWeight.Bold, color = PvzColors.SunGold)
                controller.resolveReport.errors.take(5).forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF9E99))
                }
                controller.conflicts.take(5).forEach {
                    Text(
                        "• Örtüşme: ${it.virtualPath} (kazanan: ${it.winnerModId})",
                        style = MaterialTheme.typography.bodySmall,
                        color = PvzColors.ParchmentCream
                    )
                }
            }
        }
    }
}

@Composable
fun ModsTab(
    controller: LauncherController,
    onPickModZip: () -> Unit,
    onInstallModUrl: (String) -> Unit
) {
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

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PvzWoodPlankHeader(
            title = "Mod Bahçesi",
            subtitle = "${controller.resolveReport.orderedLoaded.size} aktif • ${controller.installedMods.size} kurulu mod"
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onPickModZip,
                enabled = !controller.isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction, contentColor = Color.White),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(".pvzmod / .zip")
            }
            Button(
                onClick = { showUrlDialog = true },
                enabled = !controller.isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.WoodMid, contentColor = PvzColors.ParchmentCream),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, tint = PvzColors.SunGold)
                Spacer(Modifier.width(4.dp))
                Text("URL / GitHub")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Mod ara...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { controller.restoreBuiltinMods() },
                enabled = !controller.isBusy,
                border = BorderStroke(1.dp, PvzColors.WoodBorder)
            ) {
                Text("Yerleşikler", color = PvzColors.SunGold)
            }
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

                PvzGardenCard(
                    containerColor = if (hasResolveErr) PvzColors.DangerBg else if (enabled) PvzColors.LawnCardBg else PvzColors.StoneSurface.copy(alpha = 0.72f),
                    borderColor = when {
                        hasResolveErr -> PvzColors.DangerRed
                        enabled -> PvzColors.GrassBright.copy(alpha = 0.55f)
                        else -> PvzColors.StoneBorder.copy(alpha = 0.5f)
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    mod.manifest.displayName(),
                                    color = PvzColors.ParchmentCream,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp
                                )
                                PvzStatusPill(
                                    text = when {
                                        hasResolveErr -> "Sorunlu"
                                        enabled -> "Aktif"
                                        else -> "Kapalı"
                                    },
                                    bgColor = when {
                                        hasResolveErr -> PvzColors.DangerRed
                                        enabled -> PvzColors.GrassDeep
                                        else -> PvzColors.StoneSurface
                                    },
                                    textColor = if (enabled) PvzColors.GrassBright else PvzColors.ParchmentCream
                                )
                            }
                            Text(
                                "${mod.manifest.uniqueId} • v${mod.manifest.version} • ${mod.manifest.author}",
                                color = PvzColors.LeafMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { controller.toggleModEnabled(mod.manifest.uniqueId, it) },
                            colors = pvzSwitchColors()
                        )
                    }
                    if (mod.manifest.description.isNotBlank()) {
                        Text(
                            mod.manifest.description,
                            color = PvzColors.ParchmentCream.copy(alpha = 0.88f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (reason.isNotBlank() && hasResolveErr) {
                        Text(reason, color = Color(0xFFFF9E99), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { controller.moveModOrder(mod.manifest.uniqueId, -1) }) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Yukarı", tint = PvzColors.ParchmentCream)
                        }
                        IconButton(onClick = { controller.moveModOrder(mod.manifest.uniqueId, +1) }) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Aşağı", tint = PvzColors.ParchmentCream)
                        }
                        if (mod.hasConfigSchema) {
                            OutlinedButton(
                                onClick = { editingConfigMod = mod },
                                border = BorderStroke(1.dp, PvzColors.WoodBorder)
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, tint = PvzColors.SunGold, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Ayarlar", color = PvzColors.ParchmentCream)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { deletingMod = mod }) {
                            Icon(Icons.Default.Delete, contentDescription = "Sil", tint = PvzColors.DangerRed)
                        }
                    }
                }
            }
        }
    }

    deletingMod?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingMod = null },
            containerColor = PvzColors.DeepMossSurface,
            title = { Text("Modu Sil?", color = PvzColors.SunGold, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "'${target.manifest.displayName()}' (${target.manifest.uniqueId}) cihazdan kalıcı olarak silinecek. Devam edilsin mi?",
                    color = PvzColors.ParchmentCream
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.deleteMod(target.manifest.uniqueId)
                        deletingMod = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.DangerRed)
                ) { Text("Sil") }
            },
            dismissButton = {
                TextButton(onClick = { deletingMod = null }) { Text("İptal") }
            }
        )
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            containerColor = PvzColors.DeepMossSurface,
            title = { Text("URL veya GitHub'dan Mod İndir", color = PvzColors.SunGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Doğrudan .pvzmod / .zip bağlantısı veya bir GitHub repo linki yapıştır. GitHub'daki son sürüm otomatik bulunup kurulur.",
                        color = PvzColors.LeafMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            IconButton(onClick = {
                                clipboard.getText()?.text?.trim()?.let { urlInput = it }
                            }) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "Yapıştır", tint = PvzColors.SunGold)
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = urlInput.trim()
                        showUrlDialog = false
                        if (target.isNotEmpty()) {
                            onInstallModUrl(target)
                            urlInput = ""
                        }
                    },
                    enabled = urlInput.isNotBlank() && !controller.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction)
                ) { Text("İndir ve Kur") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("İptal") }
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
        containerColor = PvzColors.DeepMossSurface,
        title = {
            Text(
                schema.title.ifBlank { "${mod.manifest.displayName()} Ayarları" },
                color = PvzColors.SunGold,
                fontWeight = FontWeight.ExtraBold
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
                                    Text(label, fontWeight = FontWeight.Medium, color = PvzColors.ParchmentCream)
                                    if (field.description.isNotBlank())
                                        Text(field.description, style = MaterialTheme.typography.bodySmall, color = PvzColors.LeafMuted)
                                }
                                Switch(
                                    checked = checked,
                                    onCheckedChange = { values[field.key] = JsonPrimitive(it) },
                                    colors = pvzSwitchColors()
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
                                Text("$label: $displayVal", fontWeight = FontWeight.Medium, color = PvzColors.ParchmentCream)
                                if (field.description.isNotBlank())
                                    Text(field.description, style = MaterialTheme.typography.bodySmall, color = PvzColors.LeafMuted)
                                Slider(
                                    value = cur,
                                    valueRange = min..max,
                                    colors = SliderDefaults.colors(
                                        thumbColor = PvzColors.SunGold,
                                        activeTrackColor = PvzColors.GrassBright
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
                                Text(label, fontWeight = FontWeight.Medium, color = PvzColors.ParchmentCream)
                                if (field.description.isNotBlank())
                                    Text(field.description, style = MaterialTheme.typography.bodySmall, color = PvzColors.LeafMuted)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    for (opt in field.options) {
                                        FilterChip(
                                            selected = opt == cur,
                                            onClick = { values[field.key] = JsonPrimitive(opt) },
                                            label = { Text(opt) },
                                            colors = pvzChipColors()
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    HorizontalDivider(color = PvzColors.StoneBorder.copy(alpha = 0.5f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(JsonObject(values.toMap())) },
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction)
            ) { Text("Kaydet") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    for (f in schema.fields) f.default?.let { values[f.key] = it }
                }) { Text("Sıfırla", color = PvzColors.SunGold) }
                TextButton(onClick = onDismiss) { Text("İptal") }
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
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PvzWoodPlankHeader(
            title = "Profiller ve İzole Kayıtlar",
            subtitle = "Her profilin kendi mod listesi, ayarları ve ayrı userdata/ klasörü vardır"
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Yeni profil adı (ör: Kaos Paketi)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    controller.createProfile(newName, cloneFromCurrent = true)
                    newName = ""
                },
                enabled = newName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction)
            ) { Text("Oluştur") }
        }

        for (p in controller.profiles) {
            val isActive = p.profileId == controller.activeProfile.profileId
            PvzGardenCard(
                containerColor = if (isActive) PvzColors.GrassDeep.copy(alpha = 0.72f) else PvzColors.LawnCardBg,
                borderColor = if (isActive) PvzColors.GrassBright else PvzColors.StoneBorder
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.displayName, fontWeight = FontWeight.ExtraBold, color = PvzColors.ParchmentCream)
                        Text(
                            if (p.vanillaMode) "Saf Vanilya (Modsuz)"
                            else "ID: ${p.profileId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PvzColors.LeafMuted
                        )
                    }
                    if (!isActive) {
                        Button(
                            onClick = { controller.selectProfile(p.profileId) },
                            colors = ButtonDefaults.buttonColors(containerColor = PvzColors.WoodMid, contentColor = PvzColors.ParchmentCream)
                        ) { Text("Seç") }
                    } else {
                        PvzStatusPill(text = "✓ Aktif", bgColor = PvzColors.GrassAction)
                    }
                    if (p.profileId != "default" && p.profileId != "vanilla") {
                        IconButton(onClick = { controller.deleteProfile(p.profileId) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Sil", tint = PvzColors.DangerRed)
                        }
                    }
                }
            }
        }

        PvzWoodCard {
            Text(
                "Aktif Profil Kayıtları (${controller.activeProfile.displayName})",
                fontWeight = FontWeight.ExtraBold,
                color = PvzColors.SunGold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExportSaves,
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction),
                    modifier = Modifier.weight(1f)
                ) { Text("Kayıt Yedekle (ZIP)") }
                OutlinedButton(
                    onClick = onImportSaves,
                    border = BorderStroke(1.dp, PvzColors.WoodBorder),
                    modifier = Modifier.weight(1f)
                ) { Text("Kayıt Yükle (ZIP)", color = PvzColors.ParchmentCream) }
            }
            if (controller.saveSummaries.isEmpty()) {
                Text("Henüz .v4 bölüm kaydı bulunamadı.", style = MaterialTheme.typography.bodySmall, color = PvzColors.LeafMuted)
            } else {
                for (s in controller.saveSummaries) {
                    Text(
                        "• ${s.fileName} (${s.sizeBytes / 1024} KB) • CRC: ${if (s.crcValid) "OK" else "BOZUK"} • Modlar: ${
                            if (s.modIds.isEmpty()) "Vanilya" else s.modIds.joinToString()
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = PvzColors.ParchmentCream
                    )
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
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PvzWoodPlankHeader(
            title = "Mod Stüdyosu (Telefonda Mod Yap)",
            subtitle = "Görsel şablon çıkar, istatistik/füzyon ve Lua modu oluştur"
        )

        if (controller.hasBaseAssets) {
            PvzWoodCard {
                Text("Görsel / Bitki Sprite & AI Şablonu Dışa Aktar", fontWeight = FontWeight.ExtraBold, color = PvzColors.SunGold)
                Text(
                    "Kendi main.pak dosyandan ana menü butonlarını veya 49+ bitkinin tüm şeffaf parçalarını + piksel ölçü haritasını + örnek AI SpriteSheet şablonlarını .pvzmod.zip olarak çıkar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PvzColors.LeafMuted
                )
                Button(
                    onClick = { showUiExportDialog = true },
                    enabled = !controller.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Image, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Görsel & Bitki Sprite Paketi Dışa Aktar")
                }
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

        OutlinedTextField(value = modName, onValueChange = { modName = it }, label = { Text("Mod Adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = modId, onValueChange = { modId = it }, label = { Text("Benzersiz ID (ör: oyuncu.supermod)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        PvzGardenCard {
            Text("1. Bitki İstatistik Değişikliği (JSON)", fontWeight = FontWeight.Bold, color = PvzColors.SunGold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = plantKey, onValueChange = { plantKey = it }, label = { Text("Bitki") }, singleLine = true, modifier = Modifier.weight(1.4f))
                OutlinedTextField(value = plantCost, onValueChange = { plantCost = it }, label = { Text("Güneş") }, singleLine = true, modifier = Modifier.weight(0.8f))
                OutlinedTextField(value = plantHealth, onValueChange = { plantHealth = it }, label = { Text("Can") }, singleLine = true, modifier = Modifier.weight(0.8f))
            }
            OutlinedButton(
                onClick = {
                    tweaks += QuickPlantTweak(plantKey.trim(), plantCost.toIntOrNull(), null, plantHealth.toIntOrNull())
                },
                border = BorderStroke(1.dp, PvzColors.WoodBorder)
            ) { Text("+ İstatistik Değişikliği Ekle", color = PvzColors.ParchmentCream) }
            tweaks.forEach { t ->
                Text("• ${t.plantKey}: Maliyet=${t.cost ?: "-"}, Can=${t.health ?: "-"}", style = MaterialTheme.typography.bodySmall, color = PvzColors.ParchmentCream)
            }
        }

        PvzGardenCard {
            Text("2. PvZ Füzyon / Hibrit Tarifi Ekle", fontWeight = FontWeight.Bold, color = PvzColors.SunGold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = fusionBase, onValueChange = { fusionBase = it }, label = { Text("Taban") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = fusionCatalyst, onValueChange = { fusionCatalyst = it }, label = { Text("+ Üstüne") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = fusionResult, onValueChange = { fusionResult = it }, label = { Text("= Sonuç") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedButton(
                onClick = {
                    fusions += QuickFusionSpec("fusion_${fusions.size + 1}", fusionBase.trim(), fusionCatalyst.trim(), fusionResult.trim())
                },
                border = BorderStroke(1.dp, PvzColors.WoodBorder)
            ) { Text("+ Füzyon Tarifi Ekle", color = PvzColors.ParchmentCream) }
            fusions.forEach { f ->
                Text("• ${f.basePlant} + ${f.catalystPlant} → ${f.resultPlant}", style = MaterialTheme.typography.bodySmall, color = PvzColors.ParchmentCream)
            }
        }

        PvzGardenCard {
            Text("3. Lua Script (Tam Programlanabilir)", fontWeight = FontWeight.Bold, color = PvzColors.SunGold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(onClick = {
                    luaCode = """local mod = ...
mod.events.on("ZombieDamaged", function(e)
    e.damage = e.damage * 2
end)
"""
                }, label = { Text("Şablon: 2x Hasar") })
                AssistChip(onClick = {
                    luaCode = """local mod = ...
mod.events.on("SecondTicked", function()
    local st = mod.board.getState()
    if st.active and not st.paused then
        mod.board.addSun(25)
    end
end)
"""
                }, label = { Text("Şablon: Saniyede +25 Güneş") })
            }
            OutlinedTextField(
                value = luaCode,
                onValueChange = { luaCode = it },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                minLines = 6,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { controller.installStudioMod(buildSpec()) },
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction),
                modifier = Modifier.weight(1f)
            ) { Text("Kur & Aktif Et") }
            OutlinedButton(
                onClick = { onExportStudioZip(buildSpec()) },
                border = BorderStroke(1.dp, PvzColors.WoodBorder),
                modifier = Modifier.weight(1f)
            ) { Text(".pvzmod Dışa Aktar", color = PvzColors.ParchmentCream) }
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

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PvzWoodPlankHeader(
            title = "SMAPI Konsol & Loglar",
            subtitle = "${filtered.size} / ${controller.logLines.size} satır görüntüleniyor"
        )

        // Share & Export Action Bar (Single .log + Diagnostic .zip + Save + Copy)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = { onShareSingleLog(filtered) },
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction, contentColor = Color.White),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Tekli Paylaş", fontSize = 12.sp)
            }
            Button(
                onClick = onShareLogsZip,
                colors = ButtonDefaults.buttonColors(containerColor = PvzColors.WoodMid, contentColor = PvzColors.ParchmentCream),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Archive, contentDescription = null, tint = PvzColors.SunGold, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("ZIP Paylaş", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = { showSaveMenu = true },
                border = BorderStroke(1.dp, PvzColors.WoodBorder)
            ) {
                Icon(Icons.Default.SaveAlt, contentDescription = "Kaydet", tint = PvzColors.SunGold, modifier = Modifier.size(17.dp))
            }
        }

        // Level filter + quick tools
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filterMode == 0, onClick = { filterMode = 0 }, label = { Text("Tümü") }, colors = pvzChipColors())
            FilterChip(selected = filterMode == 1, onClick = { filterMode = 1 }, label = { Text("Uyarı+") }, colors = pvzChipColors())
            FilterChip(selected = filterMode == 2, onClick = { filterMode = 2 }, label = { Text("Hata") }, colors = pvzChipColors())
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { controller.refreshAll() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Yenile", tint = PvzColors.GrassBright)
            }
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(filtered.joinToString("\n")))
                controller.snackbarMessage = "Loglar panoya kopyalandı."
            }) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala", tint = PvzColors.SunGold)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Mod veya metin filtrele (ör: LuaVM, custom.acid)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0A120C))
                .border(BorderStroke(1.5.dp, PvzColors.StoneBorder), RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    Text(
                        "Eşleşen SMAPI log kaydı yok. Oyunu başlattığında renkli mod logları burada görünecek.",
                        color = PvzColors.LeafMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            } else {
                items(filtered) { line ->
                    val color = when {
                        line.contains("ERROR") || line.contains("ALERT") -> Color(0xFFFF7570)
                        line.contains("WARN") -> PvzColors.SunGold
                        line.contains("DEBUG") || line.contains("TRACE") -> Color(0xFF90CAF9)
                        else -> Color(0xFFD8F0DF)
                    }
                    Text(line, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                }
            }
        }
    }

    if (showSaveMenu) {
        AlertDialog(
            onDismissRequest = { showSaveMenu = false },
            containerColor = PvzColors.DeepMossSurface,
            title = { Text("Logları Cihaza Kaydet", color = PvzColors.SunGold, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Logları tek bir .log metin dosyası ya da tüm mod listesi, profil ve çökme kayıtlarını içeren .zip tanı paketi olarak kaydedebilirsin.",
                        color = PvzColors.LeafMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            showSaveMenu = false
                            onSaveSingleLog(filtered)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Tekli Log Dosyası Kaydet (.log)") }
                    Button(
                        onClick = {
                            showSaveMenu = false
                            onSaveLogsZip()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PvzColors.WoodMid, contentColor = PvzColors.ParchmentCream),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Tam Tanı Paketi Kaydet (.zip)") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSaveMenu = false }) { Text("Kapat") }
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
        containerColor = PvzColors.DeepMossSurface,
        title = { Text("Görsel & Sprite Şablonu Dışa Aktar", color = PvzColors.SunGold, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Kendi main.pak dosyandan seçtiğin kategorideki tüm görseller ayrı alpha maskeleriyle birleştirilerek hazır şeffaf 32-bit PNG + rehber ile .pvzmod.zip şablonu olarak kaydedilir.",
                    color = PvzColors.LeafMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider(color = PvzColors.StoneBorder)
                Text("Bitki & Karakter Sprite Paketleri (AI Çalışmaları İçin)", fontWeight = FontWeight.Bold, color = PvzColors.ParchmentCream, style = MaterialTheme.typography.labelLarge)
                Button(
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_ONLY) },
                    colors = ButtonDefaults.buttonColors(containerColor = PvzColors.GrassAction),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm Bitkiler + Mermiler & AI Sprite Rehberi")
                }
                Text(
                    "49+ bitkinin tüm şeffaf reanim parçaları, tam piksel ölçü haritası, mermiler, tohum kartları + çalışan örnek AI SpriteSheet'ler ve hazır promptlar.",
                    color = PvzColors.LeafMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_AND_ZOMBIES) },
                    border = BorderStroke(1.dp, PvzColors.WoodBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm Bitkiler + Zombiler (Tam Karakter Paketi)", color = PvzColors.ParchmentCream)
                }
                HorizontalDivider(color = PvzColors.StoneBorder)
                Text("Menü & Arayüz Çeviri Paketleri", fontWeight = FontWeight.Bold, color = PvzColors.ParchmentCream, style = MaterialTheme.typography.labelLarge)
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.MAIN_MENU_AND_BANNERS) },
                    border = BorderStroke(1.dp, PvzColors.StoneBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ana Menü & Banner'lar (Hızlı)", color = PvzColors.ParchmentCream)
                }
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.ALL_UI_AND_NOTES) },
                    border = BorderStroke(1.dp, PvzColors.StoneBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm UI, Dükkan, Almanak & Zombi Mektupları", color = PvzColors.ParchmentCream)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}
