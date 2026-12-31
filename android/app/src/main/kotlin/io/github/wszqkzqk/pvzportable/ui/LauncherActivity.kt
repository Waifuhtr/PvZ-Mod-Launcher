package io.github.wszqkzqk.pvzportable.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.wszqkzqk.pvzportable.PvZPortableActivity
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
                    onLaunchGame = { safeMode, vanillaMode ->
                        val intent = Intent(this, PvZPortableActivity::class.java).apply {
                            putExtra(PvZPortableActivity.EXTRA_PROFILE_ID, controller.activeProfile.profileId)
                            putExtra(PvZPortableActivity.EXTRA_SAFE_MODE, safeMode)
                            putExtra(PvZPortableActivity.EXTRA_VANILLA_MODE, vanillaMode)
                            putExtra(PvZPortableActivity.EXTRA_SHOW_OVERLAY, controller.showInGameOverlay)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LauncherRootScreen(
    controller: LauncherController,
    onLaunchGame: (safeMode: Boolean, vanillaMode: Boolean) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var pendingStudioExport by remember { mutableStateOf<QuickModSpec?>(null) }
    var pendingUiExportScope by remember { mutableStateOf<UiAssetExportScope?>(null) }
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

    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("PvZ Mod Launcher (SMAPI)") })
                if (controller.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    if (controller.busyMessage.isNotBlank()) {
                        Text(
                            text = controller.busyMessage,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("Ana Sayfa") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Extension, contentDescription = null) },
                    label = { Text("Modlar") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Layers, contentDescription = null) },
                    label = { Text("Profiller") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text("Stüdyo") }
                )
                NavigationBarItem(
                    selected = tab == 4,
                    onClick = { tab = 4; controller.refreshAll() },
                    icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                    label = { Text("Konsol") }
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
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
                    onLaunchGame = onLaunchGame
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
                4 -> ConsoleTab(controller = controller)
            }
        }
    }
}
