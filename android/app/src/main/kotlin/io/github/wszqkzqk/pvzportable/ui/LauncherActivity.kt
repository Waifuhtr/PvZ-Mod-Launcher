package io.github.wszqkzqk.pvzportable.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wszqkzqk.pvzportable.game.LauncherCrashHandler
import io.github.wszqkzqk.pvzportable.game.PvzAssetKey
import io.github.wszqkzqk.pvzportable.modcore.LogExportTools
import io.github.wszqkzqk.pvzportable.modcore.QuickModSpec
import io.github.wszqkzqk.pvzportable.modcore.UiAssetExportScope
import kotlinx.coroutines.launch

class LauncherActivity : ComponentActivity() {
    private lateinit var controller: LauncherController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LauncherCrashHandler.install(this)
        enableEdgeToEdge()
        controller = LauncherController(this).apply { initAndRefresh() }

        setContent {
            PvzLauncherTheme {
                LauncherRootScreen(
                    controller = controller,
                    onLaunchViaPreflight = { safeMode, vanillaMode ->
                        // Always open Landscape SMAPI Preflight & Loader screen first
                        val intent = Intent(this, PreflightActivity::class.java).apply {
                            putExtra(PreflightActivity.EXTRA_PROFILE_ID, controller.activeProfile.profileId)
                            putExtra(PreflightActivity.EXTRA_SAFE_MODE, safeMode)
                            putExtra(PreflightActivity.EXTRA_VANILLA_MODE, vanillaMode)
                            putExtra(PreflightActivity.EXTRA_SHOW_OVERLAY, controller.showInGameOverlay)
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

private data class StoneNavTab(
    val label: String,
    val assetKey: PvzAssetKey,
    val fallback: ImageVector
)

@Composable
private fun LauncherRootScreen(
    controller: LauncherController,
    onLaunchViaPreflight: (safeMode: Boolean, vanillaMode: Boolean) -> Unit
) {
    // Recompose when real main.pak icons finish loading
    val pakTick = controller.pakAssetsVersion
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

    val navTabs = remember(pakTick) {
        listOf(
            StoneNavTab("Bahçe", PvzAssetKey.SUNFLOWER_TROPHY, Icons.Default.Home),
            StoneNavTab("Modlar", PvzAssetKey.ALMANAC, Icons.Default.Extension),
            StoneNavTab("Profil", PvzAssetKey.SHOVEL, Icons.Default.Layers),
            StoneNavTab("Stüdyo", PvzAssetKey.STORE, Icons.Default.Build),
            StoneNavTab("Konsol", PvzAssetKey.ZOMBIENOTE_SMALL, Icons.Default.Description)
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Real illustrated Purple Twilight Backyard Backdrop
        PvzTwilightBackdrop()

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    if (controller.isBusy) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(PvzColors.StoneDark.copy(alpha = 0.94f))
                                .border(BorderStroke(2.dp, PvzColors.InkOutline), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            LinearProgressIndicator(
                                color = PvzColors.AcidLime,
                                trackColor = PvzColors.InkOutline,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                            )
                            if (controller.busyMessage.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = controller.busyMessage,
                                    color = PvzColors.StoneLightHighlight,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                // Carved Stone Bottom Dock with Real PvZ 1 Icons (Concept B)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(PvzColors.StoneMid, PvzColors.StoneDark, PvzColors.StoneDeep)
                            )
                        )
                        .border(BorderStroke(2.5.dp, PvzColors.InkOutline), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navTabs.forEachIndexed { idx, item ->
                            val selected = tab == idx
                            val slotShape = RoundedCornerShape(13.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .shadow(if (selected) 5.dp else 1.dp, slotShape)
                                    .clip(slotShape)
                                    .background(
                                        if (selected) {
                                            Brush.verticalGradient(
                                                listOf(PvzColors.AcidLime, PvzColors.AcidLimeDeep)
                                            )
                                        } else {
                                            Brush.verticalGradient(
                                                listOf(PvzColors.StoneLight.copy(alpha = 0.9f), PvzColors.StoneMid)
                                            )
                                        }
                                    )
                                    .border(
                                        BorderStroke(
                                            if (selected) 2.5.dp else 1.8.dp,
                                            if (selected) PvzColors.InkOutline else PvzColors.StoneDeep
                                        ),
                                        slotShape
                                    )
                                    .clickable {
                                        tab = idx
                                        if (idx == 4) controller.refreshAll()
                                    }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                PvzRealIcon(
                                    assetKey = item.assetKey,
                                    fallbackVector = item.fallback,
                                    fallbackTint = PvzColors.InkOutline,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = item.label,
                                    color = PvzColors.InkOutline,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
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
                        onLaunchGame = onLaunchViaPreflight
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
    }
}
