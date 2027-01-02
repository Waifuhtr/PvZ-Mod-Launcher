package io.github.wszqkzqk.pvzportable

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.RelativeLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.wszqkzqk.pvzportable.game.InGameModOverlay
import io.github.wszqkzqk.pvzportable.game.LauncherCrashHandler
import io.github.wszqkzqk.pvzportable.modcore.BaseAssetTools
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import io.github.wszqkzqk.pvzportable.ui.LauncherActivity
import org.libsdl.app.SDLActivity
import java.io.File

/**
 * Isolated :game process hosting SDL3 + OpenGL ES 2.0 + PvZ-SMAPI C++ engine.
 * Receives profile/mod arguments from LauncherActivity and attaches the floating MOD Console overlay.
 */
class PvZPortableActivity : SDLActivity() {
    companion object {
        private const val TAG = "PvZPortableGame"
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_SAFE_MODE = "safe_mode"
        const val EXTRA_VANILLA_MODE = "vanilla_mode"
        const val EXTRA_SHOW_OVERLAY = "show_overlay"
        const val EXTRA_EXCLUDED_MODS = "excluded_mods"
    }

    private var backCallback: OnBackInvokedCallback? = null
    private var modOverlay: InGameModOverlay? = null
    private var launchArgs: Array<String> = emptyArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        LauncherCrashHandler.install(this)
        val extDir = getExternalFilesDir(null)
        val storage = extDir?.let { ModStorageManager(it).apply { ensureLayout() } }
        val baseDir = storage?.baseDir

        if (baseDir == null || !BaseAssetTools.hasValidBaseAssets(baseDir)) {
            super.onCreate(savedInstanceState)
            startActivity(Intent(this, LauncherActivity::class.java))
            finish()
            return
        }

        val profileId = intent?.getStringExtra(EXTRA_PROFILE_ID) ?: "default"
        val safeMode = intent?.getBooleanExtra(EXTRA_SAFE_MODE, false) ?: false
        val vanillaMode = intent?.getBooleanExtra(EXTRA_VANILLA_MODE, false) ?: false
        val showOverlay = intent?.getBooleanExtra(EXTRA_SHOW_OVERLAY, true) ?: true
        val excludedMods = intent?.getStringArrayListExtra(EXTRA_EXCLUDED_MODS)
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val profileDir = storage.profileDir(profileId).apply { mkdirs() }
        val argsList = mutableListOf(
            "-resdir=${baseDir.absolutePath}",
            "-savedir=${profileDir.absolutePath}",
            "-modsdir=${storage.modsDir.absolutePath}",
            "-modprofile=$profileId",
            "-profiledir=${profileDir.absolutePath}",
            "-modlogsdir=${storage.logsDir.absolutePath}"
        )
        if (excludedMods.isNotEmpty()) {
            argsList += "-excludemods=${excludedMods.joinToString(",")}"
        }
        if (safeMode) argsList += "-safemode"
        if (vanillaMode) argsList += "-vanilla"
        if (showOverlay) argsList += "-modconsole"
        launchArgs = argsList.toTypedArray()

        Log.i(TAG, "Launching PvZ-SMAPI: profile=$profileId safe=$safeMode vanilla=$vanillaMode excluded=${excludedMods.size}")

        super.onCreate(savedInstanceState)
        hideSystemUI()
        setupImeLayoutAdjustment()

        if (showOverlay && !vanillaMode && mLayout != null) {
            runCatching {
                val overlay = InGameModOverlay(this, storage, profileId)
                mLayout.addView(
                    overlay,
                    RelativeLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                overlay.startPolling()
                modOverlay = overlay
            }.onFailure { err ->
                Log.e(TAG, "Failed to attach InGameModOverlay", err)
                LauncherCrashHandler.recordNonFatal(this, "InGameModOverlay", err)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback { dispatchBackToSdl() }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb
            )
        }
    }

    override fun getArguments(): Array<String> = launchArgs

    override fun getLibraries(): Array<String> = arrayOf("main")

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUI()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        dispatchBackToSdl()
    }

    override fun onDestroy() {
        modOverlay?.stopPolling()
        modOverlay = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
        super.onDestroy()
    }

    private fun dispatchBackToSdl() {
        SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_BACK)
        SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_BACK)
    }

    private fun hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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

    private fun setupImeLayoutAdjustment() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            val content = findViewById<View>(android.R.id.content)
            content.setOnApplyWindowInsetsListener { v, insets ->
                var shift = 0
                if (insets.isVisible(WindowInsets.Type.ime()) && mTextEdit != null) {
                    val imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                    val lp = mTextEdit.layoutParams
                    if (lp is RelativeLayout.LayoutParams) {
                        shift = maxOf(0, lp.topMargin + lp.height - (v.height - imeBottom))
                    }
                }
                mLayout?.translationY = -shift.toFloat()
                v.onApplyWindowInsets(insets)
            }
        } else {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }
    }

    override fun setRequestedOrientation(requestedOrientation: Int) {
        val adjusted = if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        } else requestedOrientation
        super.setRequestedOrientation(adjusted)
    }
}
