package io.github.wszqkzqk.pvzportable.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.wszqkzqk.pvzportable.PvZPortableActivity
import io.github.wszqkzqk.pvzportable.R
import io.github.wszqkzqk.pvzportable.game.LauncherCrashHandler
import io.github.wszqkzqk.pvzportable.game.PvzAssetKey
import io.github.wszqkzqk.pvzportable.game.PvzPakAssetCache
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.LogExportTools
import io.github.wszqkzqk.pvzportable.modcore.LogShareMetadata
import io.github.wszqkzqk.pvzportable.modcore.ModPreflightValidator
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import io.github.wszqkzqk.pvzportable.modcore.PreflightProgress
import io.github.wszqkzqk.pvzportable.modcore.PreflightReport
import io.github.wszqkzqk.pvzportable.modcore.PreflightSeverity
import io.github.wszqkzqk.pvzportable.modcore.normalizeModId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Full-screen Landscape (16:9) SMAPI Pre-Launch Mod Verification & Loading Activity.
 * Mirrors the approved PvZ reference:
 *  - Full real PvZ TitleScreen backyard backdrop
 *  - Left: slightly tilted WoodSign ("PvZ-SMAPI YÜKLENİYOR") + Sun counter + quarantine card if errors found
 *  - Right: tilted real ZombieNote parchment with live colorized SMAPI checks
 *  - Bottom: real LoadBar_dirt + clipped unrolling LoadBar_grass + rotating SodRollCap + percentage
 * Seamlessly hands off to landscape PvZPortableActivity (:game) without orientation bounce!
 */
class PreflightActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_SAFE_MODE = "safe_mode"
        const val EXTRA_VANILLA_MODE = "vanilla_mode"
        const val EXTRA_SHOW_OVERLAY = "show_overlay"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LauncherCrashHandler.install(this)
        runCatching { enableEdgeToEdge() }

        val rootDir = getExternalFilesDir(null) ?: filesDir
        val storage = ModStorageManager(rootDir).apply { ensureLayout() }
        val profileId = intent?.getStringExtra(EXTRA_PROFILE_ID) ?: "default"
        val safeMode = intent?.getBooleanExtra(EXTRA_SAFE_MODE, false) ?: false
        val vanillaMode = intent?.getBooleanExtra(EXTRA_VANILLA_MODE, false) ?: false
        val showOverlay = intent?.getBooleanExtra(EXTRA_SHOW_OVERLAY, true) ?: true

        setContent {
            PvzLauncherTheme {
                LandscapeSmapiPreflightScreen(
                    storage = storage,
                    profileId = profileId,
                    safeMode = safeMode,
                    vanillaMode = vanillaMode,
                    onLaunchGame = { excludedModIds, persistDisable ->
                        if (persistDisable && excludedModIds.isNotEmpty()) {
                            runCatching {
                                val prof = storage.loadProfile(profileId)
                                val installed = storage.scanInstalledMods()
                                val drop = excludedModIds.map { normalizeModId(it) }.toSet()
                                val curEnabled = if (prof.enabledMods.isEmpty()) {
                                    installed.map { it.manifest.uniqueId }.toMutableList()
                                } else {
                                    prof.enabledMods.toMutableList()
                                }
                                curEnabled.removeAll { normalizeModId(it) in drop }
                                storage.saveProfile(prof.copy(enabledMods = curEnabled))
                            }
                        }

                        val gameIntent = Intent(this, PvZPortableActivity::class.java).apply {
                            putExtra(PvZPortableActivity.EXTRA_PROFILE_ID, profileId)
                            putExtra(PvZPortableActivity.EXTRA_SAFE_MODE, safeMode)
                            putExtra(PvZPortableActivity.EXTRA_VANILLA_MODE, vanillaMode)
                            putExtra(PvZPortableActivity.EXTRA_SHOW_OVERLAY, showOverlay)
                            if (excludedModIds.isNotEmpty()) {
                                putStringArrayListExtra(
                                    PvZPortableActivity.EXTRA_EXCLUDED_MODS,
                                    ArrayList(excludedModIds)
                                )
                            }
                        }
                        startActivity(gameIntent)
                        finish()
                    },
                    onShareLogsZip = {
                        runCatching {
                            val shareDir = File(cacheDir, "shared_logs").apply { mkdirs() }
                            val outFile = File(shareDir, "pvz-smapi-logs-${LogExportTools.timestampSlug()}.zip")
                            val appVer = runCatching {
                                packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
                            }.getOrDefault("1.0.0")
                            val meta = LogShareMetadata(
                                appVersion = appVer,
                                deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL}",
                                androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
                            )
                            FileOutputStream(outFile).use { fos ->
                                LogExportTools.writeDiagnosticsZip(storage, storage.loadProfile(profileId), fos, meta)
                            }
                            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", outFile)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, outFile.name)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(shareIntent, "PvZ-SMAPI Log Paketi (ZIP)"))
                        }
                    },
                    onCancel = { finish() }
                )
            }
        }
        // Defer immersive hiding until AFTER DecorView is installed by setContent (Android 15 safe!)
        window.decorView.post { runCatching { hideSystemUI() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) runCatching { hideSystemUI() }
    }

    private fun hideSystemUI() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
            }
        }
    }
}

@Composable
private fun LandscapeSmapiPreflightScreen(
    storage: ModStorageManager,
    profileId: String,
    safeMode: Boolean,
    vanillaMode: Boolean,
    onLaunchGame: (excludedModIds: List<String>, persistDisable: Boolean) -> Unit,
    onShareLogsZip: () -> Unit,
    onCancel: () -> Unit
) {
    var pakReady by remember { mutableStateOf(PvzPakAssetCache.isLoaded()) }
    var running by remember { mutableStateOf(true) }
    var percent by remember { mutableIntStateOf(4) }
    var statusText by remember { mutableStateOf("Modlar denetleniyor...") }
    var readyCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<PreflightReport?>(null) }
    var persistDisable by remember { mutableStateOf(true) }
    val logs = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.animateScrollToItem(logs.lastIndex)
    }

    LaunchedEffect(Unit) {
        try {
            withContext(Dispatchers.IO) {
                PvzPakAssetCache.ensureLoaded(storage.baseDir)
            }
            pakReady = PvzPakAssetCache.isLoaded()

            val profile = withContext(Dispatchers.IO) { storage.loadProfile(profileId) }
            val installed = withContext(Dispatchers.IO) { storage.scanInstalledMods() }
            totalCount = installed.size

            if (vanillaMode || safeMode || profile.vanillaMode || profile.safeMode) {
                statusText = if (vanillaMode || profile.vanillaMode) "Saf Vanilya hazırlanıyor..." else "Güvenli Mod hazırlanıyor..."
                logs += "[SMAPI] Temel oyun dosyaları doğrulanıyor..."
                percent = 45
                val ok = withContext(Dispatchers.IO) { BaseAssetTools.hasValidBaseAssets(storage.baseDir) }
                delay(220)
                if (!ok) {
                    logs += "[ERROR] main.pak veya properties/ eksik!"
                    percent = 100
                    statusText = "Temel oyun dosyaları eksik!"
                    running = false
                    report = PreflightReport(false, emptyList(), emptyList(), emptyList(), emptyList(), logs.toList(), 0)
                    return@LaunchedEffect
                }
                logs += "[OK] Doğrulama tamamlandı."
                percent = 100
                statusText = "Bahçe hazır! Oyun açılıyor..."
                delay(320)
                onLaunchGame(emptyList(), false)
                return@LaunchedEffect
            }

            val steps = mutableListOf<PreflightProgress>()
            val result = withContext(Dispatchers.IO) {
                val r = ModPreflightValidator.runPreflight(storage, profile) { step ->
                    steps += step
                }
                runCatching {
                    storage.logsDir.mkdirs()
                    File(storage.logsDir, "smapi-preflight.log").writeText(r.logLines.joinToString("\n") + "\n")
                }
                r
            }

            totalCount = result.totalCheckedCount.coerceAtLeast(result.passedMods.size + result.failedMods.size)
            val stepDelay = if (steps.size > 18) 45L else 70L
            var passedSoFar = 0
            for (s in steps) {
                percent = s.percent
                statusText = s.currentModName?.let { "$it kontrol ediliyor..." } ?: s.stageTitle
                logs += s.logLine
                if (s.logLine.startsWith("[OK]")) {
                    passedSoFar++
                    readyCount = passedSoFar
                }
                delay(stepDelay)
            }

            readyCount = result.passedMods.size
            report = result
            running = false
            percent = 100
            statusText = if (result.hasErrors) {
                "Bazı modlarda hatalar ile karşılaşıldı (${result.failedMods.size} hatalı)"
            } else {
                "Tüm modlar hazır (${result.passedMods.size} mod)! Oyun açılıyor..."
            }

            if (!result.hasErrors) {
                delay(460)
                onLaunchGame(emptyList(), false)
            }
        } catch (t: Throwable) {
            logs += "[ERROR] Başlatma denetimi beklenmedik hata: ${t.javaClass.simpleName}: ${t.message}"
            percent = 100
            running = false
            statusText = "Denetim hatası — yine de başlatılabilir"
            report = PreflightReport(
                baseAssetsOk = true,
                passedMods = emptyList(),
                failedMods = emptyList(),
                warningMods = emptyList(),
                conflicts = emptyList(),
                logLines = logs.toList(),
                totalCheckedCount = totalCount
            )
            // Fallback: let user continue into game cleanly
            delay(650)
            onLaunchGame(emptyList(), false)
        }
    }

    val titleBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.TITLESCREEN) }
    val dirtBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.LOADBAR_DIRT) }
    val grassBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.LOADBAR_GRASS) }
    val sodCapBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.SODROLLCAP) }
    val noteBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.ZOMBIENOTE) }
    val sunBmp = remember(pakReady) { PvzPakAssetCache.get(PvzAssetKey.SUN_ICON) }
    val hasErrors = report?.hasErrors == true

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Full-bleed Real PvZ TitleScreen Backyard (fallback: sunny banner)
        if (titleBmp != null) {
            Image(
                bitmap = remember(titleBmp) { titleBmp.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.pvz_launcher_banner),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.24f))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP AREA (76%): Left 54% WoodSign + SunBank + Quarantine | Right 42% Tilted Zombie Note
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // LEFT COLUMN (54%)
                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start
                ) {
                    // Tilted Wooden Sign Plank ("PvZ-SMAPI YÜKLENİYOR")
                    Box(
                        modifier = Modifier
                            .rotate(-2.2f)
                            .shadow(8.dp, RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(PvzColors.WoodLight, PvzColors.WoodMid, PvzColors.WoodDark)
                                )
                            )
                            .border(BorderStroke(3.dp, PvzColors.WoodBorder), RoundedCornerShape(14.dp))
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PvzCarvedText(
                                text = if (hasErrors) "MOD HATASI TESPİT EDİLDİ" else "PvZ-SMAPI YÜKLENİYOR",
                                color = if (hasErrors) PvzColors.SunGold else PvzColors.Parchment,
                                outlineColor = PvzColors.WoodBorder,
                                fontSize = if (hasErrors) 18.sp else 22.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // SunBank Mod Counter Plank
                    Row(
                        modifier = Modifier
                            .rotate(-1.2f)
                            .shadow(6.dp, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.verticalGradient(listOf(PvzColors.WoodMid, PvzColors.WoodDark))
                            )
                            .border(BorderStroke(2.5.dp, PvzColors.WoodBorder), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (sunBmp != null) {
                            Image(
                                bitmap = remember(sunBmp) { sunBmp.asImageBitmap() },
                                contentDescription = null,
                                modifier = Modifier.size(28.dp)
                            )
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null, tint = PvzColors.SunGold)
                        }
                        Text(
                            text = "$readyCount / ${totalCount.coerceAtLeast(readyCount)} MOD HAZIR",
                            color = PvzColors.Parchment,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    // Quarantine Action Card when broken mods exist
                    val r = report
                    if (!running && r != null && r.hasErrors) {
                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(8.dp, RoundedCornerShape(12.dp))
                                .clip(RoundedCornerShape(12.dp))
                                .background(PvzColors.Parchment)
                                .border(BorderStroke(2.5.dp, PvzColors.DangerRed), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = PvzColors.DangerRed, modifier = Modifier.size(20.dp))
                                Text(
                                    text = if (!r.baseAssetsOk) "Temel oyun dosyaları eksik!"
                                    else "${r.failedMods.size} mod karantinada",
                                    color = PvzColors.InkOutline,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(PvzColors.DangerRed)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("DEVRE DIŞI", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                }
                            }

                            if (r.baseAssetsOk) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = persistDisable,
                                        onCheckedChange = { persistDisable = it },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = PvzColors.AcidLimeDeep,
                                            checkmarkColor = Color.White
                                        ),
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "Profilde de kalıcı olarak kapat",
                                        color = PvzColors.InkOutline,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                if (r.baseAssetsOk) {
                                    PvzStoneButton(
                                        text = "Devre Dışı Bırak & Başlat (${r.passedMods.size})",
                                        onClick = { onLaunchGame(r.failedModIds, persistDisable) },
                                        accentLime = true,
                                        leadingVector = Icons.Default.PlayArrow,
                                        modifier = Modifier.weight(1.45f).height(38.dp)
                                    )
                                }
                                PvzStoneButton(
                                    text = "ZIP",
                                    onClick = onShareLogsZip,
                                    leadingVector = Icons.Default.Share,
                                    modifier = Modifier.weight(0.55f).height(38.dp)
                                )
                                PvzStoneButton(
                                    text = "İptal",
                                    onClick = onCancel,
                                    accentDanger = true,
                                    leadingVector = Icons.Default.Close,
                                    modifier = Modifier.weight(0.55f).height(38.dp)
                                )
                            }
                        }
                    }
                }

                // RIGHT COLUMN (44%): Real Tilted ZombieNote Parchment SMAPI Log Sheet
                Box(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(0.94f)
                        .rotate(-1.8f)
                        .shadow(10.dp, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .background(PvzColors.Parchment)
                        .border(BorderStroke(2.5.dp, PvzColors.WoodMid), RoundedCornerShape(10.dp))
                ) {
                    if (noteBmp != null) {
                        Image(
                            bitmap = remember(noteBmp) { noteBmp.asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.24f,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "SMAPI BAŞLATMA GÜNLÜĞÜ",
                            color = PvzColors.WoodDark,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.5.sp
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(PvzColors.WoodMid.copy(alpha = 0.45f))
                        )
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(logs) { raw ->
                                val (prefix, text, col) = formatZombieNoteLog(raw)
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(
                                        text = prefix,
                                        color = col,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.sp,
                                        modifier = Modifier.width(18.dp)
                                    )
                                    Text(
                                        text = text,
                                        color = col,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (raw.contains("[ERROR]")) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                            if (!running && report?.failedMods?.isNotEmpty() == true) {
                                item {
                                    Spacer(Modifier.height(4.dp))
                                    report!!.failedMods.forEach { fm ->
                                        fm.issues.filter { it.severity == PreflightSeverity.ERROR }.take(2).forEach { iss ->
                                            Text(
                                                text = "✕ ${fm.modName} [${iss.file}]: ${iss.message}",
                                                color = Color(0xFFB52C27),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                lineHeight = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // BOTTOM AREA (22%): Authentic PvZ LoadBar_dirt + Unrolling Clipped LoadBar_grass + SodRollCap
            PvzSodRollProgressBar(
                percent = percent,
                statusText = statusText,
                dirtBmp = dirtBmp,
                grassBmp = grassBmp,
                sodCapBmp = sodCapBmp,
                hasError = hasErrors
            )
        }
    }
}

private fun formatZombieNoteLog(raw: String): Triple<String, String, Color> = when {
    raw.startsWith("[OK]") -> Triple("✓", raw.removePrefix("[OK]").trim(), Color(0xFF2B6F1E))
    raw.startsWith("[ERROR]") -> Triple("✕", raw.removePrefix("[ERROR]").trim(), Color(0xFFB52C27))
    raw.startsWith("[WARN]") -> Triple("!", raw.removePrefix("[WARN]").trim(), Color(0xFF9E5A00))
    raw.startsWith("[SMAPI]") -> Triple("★", raw.removePrefix("[SMAPI]").trim(), Color(0xFF352440))
    else -> Triple("›", raw.removePrefix("[INFO]").trim(), Color(0xFF352440))
}

/**
 * Classic PvZ rolling-sod loading bar:
 * Uses real `LoadBar_dirt`, left-to-right clipped (never horizontally stretched!) `LoadBar_grass`,
 * and rotating `SodRollCap` at the leading edge.
 */
@Composable
private fun PvzSodRollProgressBar(
    percent: Int,
    statusText: String,
    dirtBmp: android.graphics.Bitmap?,
    grassBmp: android.graphics.Bitmap?,
    sodCapBmp: android.graphics.Bitmap?,
    hasError: Boolean
) {
    val fraction by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100)) / 100f,
        animationSpec = tween(durationMillis = 220),
        label = "sodProgress"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(44.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val totalW = maxWidth
            val barH = 30.dp

            // Dirt base bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barH)
                    .align(Alignment.BottomCenter)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0xFF5D3418))
                    .border(BorderStroke(2.5.dp, PvzColors.WoodBorder), RoundedCornerShape(15.dp))
            ) {
                if (dirtBmp != null) {
                    Image(
                        bitmap = remember(dirtBmp) { dirtBmp.asImageBitmap() },
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Clipped unrolling grass bar (clips cleanly without distorting grass blades)
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtLeast(0.03f))
                    .height(barH)
                    .align(Alignment.BottomStart)
                    .clip(RoundedCornerShape(15.dp))
                    .clipToBounds()
            ) {
                if (grassBmp != null && !hasError) {
                    Image(
                        bitmap = remember(grassBmp) { grassBmp.asImageBitmap() },
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .width(totalW)
                            .height(barH)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    if (hasError) listOf(PvzColors.DangerRed, PvzColors.WarningAmber)
                                    else listOf(Color(0xFF4CA822), Color(0xFF8BE032), PvzColors.AcidLime)
                                )
                            )
                            .border(BorderStroke(2.dp, Color(0xFF285C10)), RoundedCornerShape(15.dp))
                    )
                }
            }

            // Rolling SodRollCap at the grass leading edge
            if (sodCapBmp != null && fraction > 0.04f && fraction < 0.99f && !hasError) {
                val capSize = 38.dp
                val maxX = (totalW - capSize).coerceAtLeast(0.dp)
                val xOffset = (totalW * fraction - capSize / 2).coerceIn(0.dp, maxX)
                Image(
                    bitmap = remember(sodCapBmp) { sodCapBmp.asImageBitmap() },
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = xOffset, y = (-2).dp)
                        .size(capSize)
                        .rotate(fraction * 720f)
                )
            }
        }

        PvzCarvedText(
            text = "%${percent.coerceIn(0, 100)} — $statusText",
            color = if (hasError) PvzColors.SunGold else Color.White,
            outlineColor = PvzColors.InkOutline,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}
