package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Crash recovery banner if last :game session terminated abnormally
        controller.lastCrash?.let { crash ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Önceki Oyun Oturumu Beklenmedik Şekilde Kapandı", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "Aşama: ${crash.stage} • Etkin Mod: ${crash.activeMod.ifBlank { "Bilinmiyor" }}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (crash.activeMod.isNotBlank() && crash.activeMod != "SMAPI") {
                            Button(onClick = { controller.disableCrashCulpritAndDismiss() }) {
                                Text("Modu Kapat")
                            }
                        }
                        OutlinedButton(onClick = { controller.dismissCrashBanner() }) {
                            Text("Yoksay")
                        }
                    }
                }
            }
        }

        // Launch Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("PvZ-SMAPI Başlatıcı", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Aktif Profil: ${controller.activeProfile.displayName} • " +
                        "${controller.resolveReport.orderedLoaded.size} aktif / ${controller.installedMods.size} kurulu mod",
                    style = MaterialTheme.typography.bodyMedium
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
                            label = { Text(p.displayName) }
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Oyun İçi Kayan 'MOD' Konsolu", modifier = Modifier.weight(1f))
                    Switch(
                        checked = controller.showInGameOverlay,
                        onCheckedChange = { controller.showInGameOverlay = it }
                    )
                }

                Button(
                    onClick = { onLaunchGame(false, controller.activeProfile.vanillaMode) },
                    enabled = controller.hasBaseAssets && !controller.isBusy,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (controller.activeProfile.vanillaMode) "Saf Vanilya Başlat" else "Modlu Oyunu Başlat",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onLaunchGame(false, true) },
                        enabled = controller.hasBaseAssets && !controller.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Vanilya") }
                    OutlinedButton(
                        onClick = { onLaunchGame(true, false) },
                        enabled = controller.hasBaseAssets && !controller.isBusy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Güvenli Mod") }
                }
            }
        }

        // Base Game Assets Card
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (controller.hasBaseAssets) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (controller.hasBaseAssets) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (controller.hasBaseAssets) "Temel Oyun Dosyaları Hazır (main.pak + properties/)"
                        else "Oyun Dosyaları Eksik (main.pak + properties/ gerekli)",
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    "Yasal Plants vs. Zombies: GOTY Edition kopyandan main.pak ve properties/ klasörünü ZIP veya klasör olarak seç. Orijinal dosyalara asla dokunulmaz.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = onPickBaseZip, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                        Text("ZIP / APK")
                    }
                    OutlinedButton(onClick = onPickBaseDir, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Klasör")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onAutoScanDevice, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Cihazda Tara")
                    }
                    OutlinedButton(onClick = onDeepScanFolder, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                        Text("Klasörde Bul")
                    }
                }
                if (controller.hasBaseAssets) {
                    OutlinedButton(
                        onClick = { showUiExportDialog = true },
                        enabled = !controller.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Oyun Görselleri & Bitki Sprite'larını Dışa Aktar")
                    }
                    TextButton(onClick = onRunCompat, enabled = !controller.isBusy) {
                        Text("Steam / Çok-Dilli GOTY Uyumluluk Yamasını Kontrol Et")
                    }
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
                title = { Text("Otomatik PvZ Veri Tarama Sonucu") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        scan.notes.forEach { note ->
                            Text(note, style = MaterialTheme.typography.bodySmall)
                        }
                        if (scan.candidates.isNotEmpty()) {
                            HorizontalDivider()
                            scan.candidates.forEach { src ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(src.label, fontWeight = FontWeight.Bold)
                                        Text(src.detail, style = MaterialTheme.typography.bodySmall)
                                        Button(
                                            onClick = { onImportDetectedSource(src) },
                                            enabled = !controller.isBusy
                                        ) {
                                            Text("İçe Aktar")
                                        }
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
                        }
                    ) { Text("Klasör Seç & Derin Tara") }
                },
                dismissButton = {
                    TextButton(onClick = { controller.lastScanResult = null }) { Text("Kapat") }
                }
            )
        }

        // Quick Diagnostics Card
        if (controller.resolveReport.errors.isNotEmpty() || controller.conflicts.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Mod Uyarıları", fontWeight = FontWeight.Bold)
                    controller.resolveReport.errors.take(5).forEach {
                        Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    controller.conflicts.take(5).forEach {
                        Text("• Çakışma: ${it.virtualPath} (kazanan: ${it.winnerModId})", style = MaterialTheme.typography.bodySmall)
                    }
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

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onPickModZip, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(".pvzmod / .zip")
            }
            Button(onClick = { showUrlDialog = true }, enabled = !controller.isBusy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.CloudDownload, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("URL / GitHub")
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Mod ara...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { controller.restoreBuiltinMods() }, enabled = !controller.isBusy) {
                Text("Yerleşikler")
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(orderedMods, key = { it.manifest.uniqueId }) { mod ->
                val normId = normalizeModId(mod.manifest.uniqueId)
                val (status, reason) = statusById[normId] ?: (ResolveStatus.DISABLED to "")
                val enabled = status != ResolveStatus.DISABLED

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(mod.manifest.displayName(), fontWeight = FontWeight.Bold)
                                Text(
                                    "${mod.manifest.uniqueId} • v${mod.manifest.version} • ${mod.manifest.author}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { controller.toggleModEnabled(mod.manifest.uniqueId, it) }
                            )
                        }
                        if (mod.manifest.description.isNotBlank()) {
                            Text(mod.manifest.description, style = MaterialTheme.typography.bodySmall)
                        }
                        if (reason.isNotBlank() && status != ResolveStatus.LOADED && status != ResolveStatus.DISABLED) {
                            Text(reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { controller.moveModOrder(mod.manifest.uniqueId, -1) }) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Yukarı")
                            }
                            IconButton(onClick = { controller.moveModOrder(mod.manifest.uniqueId, +1) }) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Aşağı")
                            }
                            if (mod.hasConfigSchema) {
                                OutlinedButton(onClick = { editingConfigMod = mod }) {
                                    Icon(Icons.Default.Settings, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ayarlar")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { controller.deleteMod(mod.manifest.uniqueId) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Sil", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("URL veya GitHub'dan Mod İndir") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Doğrudan .pvzmod / .zip bağlantısı veya bir GitHub repo linki (ör. https://github.com/kullanici/mod-repo) yapıştır. GitHub'daki son sürüm (.pvzmod/.zip) otomatik bulunup kurulur.",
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
                                Icon(Icons.Default.ContentPaste, contentDescription = "Yapıştır")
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
                    enabled = urlInput.isNotBlank() && !controller.isBusy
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
        title = { Text(schema.title.ifBlank { "${mod.manifest.displayName()} Ayarları" }) },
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
                                    Text(label, fontWeight = FontWeight.Medium)
                                    if (field.description.isNotBlank())
                                        Text(field.description, style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(
                                    checked = checked,
                                    onCheckedChange = { values[field.key] = JsonPrimitive(it) }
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
                                Text("$label: $displayVal", fontWeight = FontWeight.Medium)
                                if (field.description.isNotBlank())
                                    Text(field.description, style = MaterialTheme.typography.bodySmall)
                                Slider(
                                    value = cur,
                                    valueRange = min..max,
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
                                Text(label, fontWeight = FontWeight.Medium)
                                if (field.description.isNotBlank())
                                    Text(field.description, style = MaterialTheme.typography.bodySmall)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    for (opt in field.options) {
                                        FilterChip(
                                            selected = opt == cur,
                                            onClick = { values[field.key] = JsonPrimitive(opt) },
                                            label = { Text(opt) }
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
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(JsonObject(values.toMap())) }) { Text("Kaydet") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    for (f in schema.fields) f.default?.let { values[f.key] = it }
                }) { Text("Sıfırla") }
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Profiller ve İzole Kayıtlar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "Her profilin kendi aktif mod listesi, mod ayarları ve ayrı PvZ kayıt (userdata/) klasörü vardır.",
            style = MaterialTheme.typography.bodySmall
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
                enabled = newName.isNotBlank()
            ) { Text("Oluştur") }
        }

        for (p in controller.profiles) {
            val isActive = p.profileId == controller.activeProfile.profileId
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.displayName, fontWeight = FontWeight.Bold)
                        Text(
                            if (p.vanillaMode) "Saf Vanilya (Modsuz)"
                            else "ID: ${p.profileId}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!isActive) {
                        Button(onClick = { controller.selectProfile(p.profileId) }) { Text("Seç") }
                    } else {
                        Text("Aktif", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    if (p.profileId != "default" && p.profileId != "vanilla") {
                        IconButton(onClick = { controller.deleteProfile(p.profileId) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Sil")
                        }
                    }
                }
            }
        }

        Card {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aktif Profil Kayıtları (${controller.activeProfile.displayName})", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onExportSaves, modifier = Modifier.weight(1f)) { Text("Kayıt Yedekle (ZIP)") }
                    OutlinedButton(onClick = onImportSaves, modifier = Modifier.weight(1f)) { Text("Kayıt Yükle (ZIP)") }
                }
                if (controller.saveSummaries.isEmpty()) {
                    Text("Henüz .v4 bölüm kaydı bulunamadı.", style = MaterialTheme.typography.bodySmall)
                } else {
                    for (s in controller.saveSummaries) {
                        Text(
                            "• ${s.fileName} (${s.sizeBytes / 1024} KB) • CRC: ${if (s.crcValid) "OK" else "BOZUK"} • Modlar: ${
                                if (s.modIds.isEmpty()) "Vanilya" else s.modIds.joinToString()
                            }",
                            style = MaterialTheme.typography.bodySmall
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Build, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Mod Stüdyosu (Telefonda Mod Yap)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        if (controller.hasBaseAssets) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Görsel / Bitki Sprite & AI Şablonu Dışa Aktar", fontWeight = FontWeight.Bold)
                    Text(
                        "Kendi main.pak dosyandan ana menü butonlarını veya 49+ bitkinin tüm şeffaf parçalarını + piksel ölçü haritasını + örnek AI SpriteSheet şablonlarını .pvzmod.zip olarak çıkar.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = { showUiExportDialog = true },
                        enabled = !controller.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Görsel & Bitki Sprite Paketi Dışa Aktar")
                    }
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

        // Plant Stat Tweaker
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Bitki İstatistik Değişikliği (JSON)", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = plantKey, onValueChange = { plantKey = it }, label = { Text("Bitki") }, singleLine = true, modifier = Modifier.weight(1.4f))
                    OutlinedTextField(value = plantCost, onValueChange = { plantCost = it }, label = { Text("Güneş") }, singleLine = true, modifier = Modifier.weight(0.8f))
                    OutlinedTextField(value = plantHealth, onValueChange = { plantHealth = it }, label = { Text("Can") }, singleLine = true, modifier = Modifier.weight(0.8f))
                }
                OutlinedButton(onClick = {
                    tweaks += QuickPlantTweak(plantKey.trim(), plantCost.toIntOrNull(), null, plantHealth.toIntOrNull())
                }) { Text("+ İstatistik Değişikliği Ekle") }
                tweaks.forEach { t ->
                    Text("• ${t.plantKey}: Maliyet=${t.cost ?: "-"}, Can=${t.health ?: "-"}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Fusion Recipe Builder
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. PvZ Füzyon / Hibrit Tarifi Ekle", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = fusionBase, onValueChange = { fusionBase = it }, label = { Text("Taban") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = fusionCatalyst, onValueChange = { fusionCatalyst = it }, label = { Text("+ Üstüne") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = fusionResult, onValueChange = { fusionResult = it }, label = { Text("= Sonuç") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedButton(onClick = {
                    fusions += QuickFusionSpec("fusion_${fusions.size + 1}", fusionBase.trim(), fusionCatalyst.trim(), fusionResult.trim())
                }) { Text("+ Füzyon Tarifi Ekle") }
                fusions.forEach { f ->
                    Text("• ${f.basePlant} + ${f.catalystPlant} → ${f.resultPlant}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Embedded Lua Editor
        Card {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("3. Lua Script (Tam Programlanabilir)", fontWeight = FontWeight.Bold)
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
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { controller.installStudioMod(buildSpec()) },
                modifier = Modifier.weight(1f)
            ) { Text("Kur & Aktif Et") }
            OutlinedButton(
                onClick = { onExportStudioZip(buildSpec()) },
                modifier = Modifier.weight(1f)
            ) { Text(".pvzmod Dışa Aktar") }
        }
    }
}

@Composable
fun ConsoleTab(controller: LauncherController) {
    val clipboard = LocalClipboardManager.current
    var filterMode by remember { mutableStateOf(0) } // 0=All, 1=Warn+, 2=Error

    val filtered = remember(controller.logLines, filterMode) {
        when (filterMode) {
            1 -> controller.logLines.filter { it.contains("WARN") || it.contains("ERROR") || it.contains("ALERT") }
            2 -> controller.logLines.filter { it.contains("ERROR") || it.contains("ALERT") }
            else -> controller.logLines
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filterMode == 0, onClick = { filterMode = 0 }, label = { Text("Tümü") })
            FilterChip(selected = filterMode == 1, onClick = { filterMode = 1 }, label = { Text("Uyarı+") })
            FilterChip(selected = filterMode == 2, onClick = { filterMode = 2 }, label = { Text("Hata") })
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { controller.refreshAll() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Yenile")
            }
            IconButton(onClick = {
                clipboard.setText(AnnotatedString(filtered.joinToString("\n")))
                controller.snackbarMessage = "Loglar panoya kopyalandı."
            }) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala")
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF0E1216))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    Text(
                        "Henüz SMAPI log kaydı yok. Oyunu başlattığında renkli mod logları burada görünecek.",
                        color = Color(0xFF8FA3B0),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            } else {
                items(filtered) { line ->
                    val color = when {
                        line.contains("ERROR") || line.contains("ALERT") -> Color(0xFFFF6E6E)
                        line.contains("WARN") -> Color(0xFFFFD460)
                        line.contains("DEBUG") || line.contains("TRACE") -> Color(0xFF90CAF9)
                        else -> Color(0xFFD8F0DF)
                    }
                    Text(line, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun UiAssetsExportDialog(
    onDismiss: () -> Unit,
    onSelectScope: (UiAssetExportScope) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Görsel & Sprite Şablonu Dışa Aktar") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Kendi main.pak dosyandan seçtiğin kategorideki tüm görseller ayrı alpha maskeleriyle birleştirilerek hazır şeffaf 32-bit PNG + rehber ile .pvzmod.zip şablonu olarak kaydedilir.",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider()
                Text("Bitki & Karakter Sprite Paketleri (AI Çalışmaları İçin)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Button(
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_ONLY) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm Bitkiler + Mermiler & AI Sprite Rehberi")
                }
                Text(
                    "49+ bitkinin tüm şeffaf reanim parçaları, tam piksel ölçü haritası, mermiler, tohum kartları + çalışan örnek AI SpriteSheet'ler ve hazır promptlar.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.PLANTS_AND_ZOMBIES) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm Bitkiler + Zombiler (Tam Karakter Paketi)")
                }
                HorizontalDivider()
                Text("Menü & Arayüz Çeviri Paketleri", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.MAIN_MENU_AND_BANNERS) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ana Menü & Banner'lar (Hızlı)")
                }
                OutlinedButton(
                    onClick = { onSelectScope(UiAssetExportScope.ALL_UI_AND_NOTES) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tüm UI, Dükkan, Almanak & Zombi Mektupları")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}
