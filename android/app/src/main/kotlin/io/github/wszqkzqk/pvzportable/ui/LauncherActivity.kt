package io.github.wszqkzqk.pvzportable.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wszqkzqk.pvzportable.PvZPortableActivity
import io.github.wszqkzqk.pvzportable.R
import io.github.wszqkzqk.pvzportable.modcore.LogExportTools
import io.github.wszqkzqk.pvzportable.modcore.QuickModSpec
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import kotlinx.coroutines.launch

class LauncherActivity : ComponentActivity() {
    private lateinit var controller: LauncherController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = LauncherController(this).apply { initAndRefresh() }

        setContent {
            PvzLauncherTheme {
                LauncherRootScreen(
                    controller = controller,
                    onStartGameActivity = { safeMode, vanillaMode, excludedMods ->
                        val intent = Intent(this, PvZPortableActivity::class.java).apply {
                            putExtra(PvZPortableActivity.EXTRA_PROFILE_ID, controller.activeProfile.profileId)
                            putExtra(PvZPortableActivity.EXTRA_SAFE_MODE, safeMode)
                            putExtra(PvZPortableActivity.EXTRA_VANILLA_MODE, vanillaMode)
                            putExtra(PvZPortableActivity.EXTRA_SHOW_OVERLAY, controller.showInGameOverlay)
                            if (excludedMods.isNotEmpty()) {
                                putStringArrayListExtra(
                                    PvZPortableActivity.EXTRA_EXCLUDED_MODS,
                                    ArrayList(excludedMods)
                                )
                            }
                        }
                        startActivity(intent)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::controller.isInitialized) controller.refreshAll()
    }
}

@Composable
private fun LauncherRootScreen(
    controller: LauncherController,
    onStartGameActivity: (safeMode: Boolean, vanillaMode: Boolean, excludedMods: List<String>) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var pendingStudioExport by remember { mutableStateOf<QuickModSpec?>(null) }
    var pendingUiExportScope by remember { mutableStateOf<UiAssetExportScope?>(null) }
    var pendingFilteredLogs by remember { mutableStateOf<List<String>?>(null) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(controller.snackbarMessage) {
        val msg = controller.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        controller.snackbarMessage = null
    }

    val baseZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { controller.importBaseAssetsFromZip(uri) }
    }
    val baseDirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch { controller.importBaseAssetsFromDir(uri) }
    }
    val baseScanDirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch { controller.scanFolderForBaseAssets(uri) }
    }
    val modZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { controller.installModFromZipUri(uri) }
    }
    val saveExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { controller.exportProfileSavesZip(uri) }
    }
    val saveImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { controller.importProfileSavesZip(uri) }
    }
    val studioExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val spec = pendingStudioExport
        pendingStudioExport = null
        if (uri != null && spec != null) scope.launch { controller.exportStudioModZip(spec, uri) }
    }
    val uiAssetsExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val exportScope = pendingUiExportScope
        pendingUiExportScope = null
        if (uri != null && exportScope != null) {
            scope.launch { controller.exportEditableUiAssetsTemplate(uri, exportScope) }
        }
    }
    val singleLogSavePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val lines = pendingFilteredLogs
        pendingFilteredLogs = null
        if (uri != null) scope.launch { controller.exportSingleLogUri(uri, lines) }
    }
    val zipLogSavePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch { controller.exportLogsZipUri(uri) }
    }

    val triggerUiAssetsExport: (UiAssetExportScope) -> Unit = { exportScope ->
        pendingUiExportScope = exportScope
        val suggestedName = when (exportScope) {
            UiAssetExportScope.MAIN_MENU_AND_BANNERS -> "pvz-turkce-menu-gorselleri.pvzmod.zip"
            UiAssetExportScope.ALL_UI_AND_NOTES -> "pvz-tum-ui-gorselleri.pvzmod.zip"
            UiAssetExportScope.PLANTS_ONLY -> "pvz-bitkiler-ve-ai-sprite-paketi.pvzmod.zip"
            UiAssetExportScope.PLANTS_AND_ZOMBIES -> "pvz-bitkiler-ve-zombiler-sprite-paketi.pvzmod.zip"
        }
        uiAssetsExportPicker.launch(suggestedName)
    }

    val triggerLaunchWithPreflight: (Boolean, Boolean) -> Unit = { safeMode, vanillaMode ->
        scope.launch {
            controller.startPreflightAndLaunch(safeMode, vanillaMode) { s, v, excluded ->
                onStartGameActivity(s, v, excluded)
            }
        }
    }

    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = PvzColors.SunGold,
        selectedTextColor = PvzColors.SunGold,
        indicatorColor = PvzColors.GrassDeep,
        unselectedIconColor = PvzColors.LeafMuted,
        unselectedTextColor = PvzColors.LeafMuted
    )

    Scaffold(
        containerColor = PvzColors.NightLawnBg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(PvzColors.WoodMid, PvzColors.WoodDark)
                        )
                    )
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.pvz_mod_badge),
                        contentDescription = null,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "PvZ Mod Launcher",
                            color = PvzColors.ParchmentCream,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "LawnLoader SMAPI • ${controller.activeProfile.displayName}",
                            color = PvzColors.SunGold.copy(alpha = 0.9f),
                            fontSize = 11.5.sp
                        )
                    }
                    PvzStatusPill(
                        text = "${controller.resolveReport.orderedLoaded.size} Mod",
                        bgColor = PvzColors.GrassDeep,
                        textColor = PvzColors.GrassBright,
                        borderColor = PvzColors.GrassBright.copy(alpha = 0.6f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(PvzColors.WoodBorder)
                )
                if (controller.isBusy) {
                    LinearProgressIndicator(
                        color = PvzColors.SunGold,
                        trackColor = PvzColors.WoodDark,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (controller.busyMessage.isNotBlank()) {
                        Text(
                            text = controller.busyMessage,
                            color = PvzColors.ParchmentCream,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(PvzColors.WoodBorder.copy(alpha = 0.85f))
                )
                NavigationBar(
                    containerColor = PvzColors.WoodDark,
                    contentColor = PvzColors.ParchmentCream
                ) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text("Bahçe", fontSize = 11.sp) },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Default.Extension, contentDescription = null) },
                        label = { Text("Modlar", fontSize = 11.sp) },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Default.Layers, contentDescription = null) },
                        label = { Text("Profiller", fontSize = 11.sp) },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3 },
                        icon = { Icon(Icons.Default.Build, contentDescription = null) },
                        label = { Text("Stüdyo", fontSize = 11.sp) },
                        colors = navColors
                    )
                    NavigationBarItem(
                        selected = tab == 4,
                        onClick = { tab = 4; controller.refreshAll() },
                        icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                        label = { Text("Konsol", fontSize = 11.sp) },
                        colors = navColors
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(PvzColors.NightLawnBg, Color(0xFF0A130C))
                    )
                )
                .padding(padding)
        ) {
            when (tab) {
                0 -> DashboardTab(
                    controller = controller,
                    onPickBaseZip = { baseZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/vnd.android.package-archive", "*/*")) },
                    onPickBaseDir = { baseDirPicker.launch(null) },
                    onAutoScanDevice = { scope.launch { controller.scanDeviceForBaseAssets() } },
                    onDeepScanFolder = { baseScanDirPicker.launch(null) },
                    onImportDetectedSource = { src -> scope.launch { controller.importDetectedAssetSource(src) } },
                    onRunCompat = { scope.launch { controller.runCompatGenerator() } },
                    onExportUiAssets = triggerUiAssetsExport,
                    onLaunchGame = triggerLaunchWithPreflight
                )
                1 -> ModsTab(
                    controller = controller,
                    onPickModZip = { modZipPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    onInstallModUrl = { url -> scope.launch { controller.installModFromUrl(url) } }
                )
                2 -> ProfilesTab(
                    controller = controller,
                    onExportSaves = { saveExportPicker.launch("pvz-${controller.activeProfile.profileId}-saves.zip") },
                    onImportSaves = { saveImportPicker.launch(arrayOf("application/zip", "*/*")) }
                )
                3 -> StudioTab(
                    controller = controller,
                    onExportStudioZip = { spec ->
                        pendingStudioExport = spec
                        studioExportPicker.launch("${spec.uniqueId}.pvzmod")
                    },
                    onExportUiAssets = triggerUiAssetsExport
                )
                4 -> ConsoleTab(
                    controller = controller,
                    onShareSingleLog = { lines -> controller.shareSingleLog(lines) },
                    onShareLogsZip = { controller.shareLogsZip() },
                    onSaveSingleLog = { lines ->
                        pendingFilteredLogs = lines
                        singleLogSavePicker.launch("pvz-smapi-${LogExportTools.timestampSlug()}.log")
                    },
                    onSaveLogsZip = {
                        zipLogSavePicker.launch("pvz-smapi-logs-${LogExportTools.timestampSlug()}.zip")
                    }
                )
            }
        }
    }

    // SMAPI Pre-Launch Validation & Quarantine Full-Screen Overlay
    PvzPreflightOverlayDialog(
        state = controller.preflightState,
        onContinueWithoutBrokenMods = { persistDisable ->
            controller.continueLaunchWithoutBrokenMods(persistDisable) { s, v, excluded ->
                onStartGameActivity(s, v, excluded)
            }
        },
        onShareLogsZip = { controller.shareLogsZip() },
        onCancel = { controller.dismissPreflight() }
    )
}
