package io.github.wszqkzqk.pvzportable.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import io.github.wszqkzqk.pvzportable.R
import io.github.wszqkzqk.pvzportable.modcore.ConfigSchema
import io.github.wszqkzqk.pvzportable.modcore.DependencyResolver
import io.github.wszqkzqk.pvzportable.modcore.InstalledMod
import io.github.wszqkzqk.pvzportable.modcore.ModStorageManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Authentic PvZ 1 Gravestone & Wooden SeedBank In-Game Mod Overlay 2.0
 * Mirrors the approved `ref-overlay-pvz-mezartasi-2-0.png` layout:
 *  - Minimized trigger: draggable wooden SunBank/ShovelBank mini tray with real main.pak icons
 *  - Open modal (84% x 88% over 55% deep-indigo dim):
 *      - Carved cracked grey-purple Gravestone frame + Acid-Lime "MOD MENÜSÜ" arch title + stone 'X'
 *      - Left (26%): Wooden SeedBank vertical tab tray (Konsol / Ayarlar (GMCM) / Modlar) with real PvZ icons
 *      - Right (74%): Carved light-stone panel (#D6D7E5) with dark ink text, stone quick-action buttons,
 *        real PvZ Options_Checkbox0/1 bitmaps, green/wood slider, stone "Varsayılan" & Acid-Lime "UYGULA"
 */
class InGameModOverlay(
    context: Context,
    private val storage: ModStorageManager? = null,
    private val profileId: String = "default"
) : FrameLayout(context) {

    private companion object {
        val DIM_INDIGO = Color.argb(148, 22, 17, 44)      // #16112C @ ~58%
        val STONE_TOP = Color.rgb(154, 160, 188)
        val STONE_MID = Color.rgb(139, 145, 173)          // #8B91AD
        val STONE_DARK = Color.rgb(104, 110, 140)         // #686E8C
        val STONE_LIGHT = Color.rgb(217, 217, 230)        // #D9D9E6
        val STONE_PLAQUE_HI = Color.rgb(234, 235, 244)
        val INK_OUTLINE = Color.rgb(32, 27, 50)           // #201B32
        val INK_MUTED = Color.rgb(74, 68, 97)
        val ACID_LIME = Color.rgb(182, 245, 44)           // #B6F52C
        val ACID_LIME_DEEP = Color.rgb(104, 168, 22)
        val SUN_GOLD = Color.rgb(255, 214, 50)            // #FFD632
        val WOOD_LIGHT = Color.rgb(180, 106, 54)
        val WOOD_MID = Color.rgb(135, 67, 35)             // #874323
        val WOOD_DARK = Color.rgb(88, 42, 18)
        val PARCHMENT = Color.rgb(255, 240, 184)          // #FFF0B8
        val DANGER = Color.rgb(214, 58, 52)
        val TURQUOISE = Color.rgb(101, 232, 222)
    }

    private val dp = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val logBuilder = SpannableStringBuilder()
    private val jsonCodec = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private var lastLogSeq = 0L
    private var panelVisible = false
    private var running = false
    private var currentTab = 0 // 0=Console, 1=GMCM, 2=Mods

    private val fabTray: LinearLayout
    private val dimBackdrop: FrameLayout
    private val statusStrip: TextView

    private val tabConsoleCard: LinearLayout
    private val tabGmcmCard: LinearLayout
    private val tabModsCard: LinearLayout

    // Tab 1: Console
    private val consolePage: LinearLayout
    private val logTextView: TextView
    private val logScroll: ScrollView
    private val commandInput: EditText

    // Tab 2: Live GMCM
    private val gmcmPage: LinearLayout
    private val gmcmModChipsRow: LinearLayout
    private val gmcmFieldsContainer: LinearLayout
    private val gmcmStatusLabel: TextView
    private var gmcmMods: List<Pair<InstalledMod, ConfigSchema>> = emptyList()
    private var selectedGmcmIndex = 0
    private val gmcmWorkingValues = linkedMapOf<String, JsonElement>()

    // Tab 3: Mods
    private val modsPage: LinearLayout
    private val modsTelemetryText: TextView
    private val modsListContainer: LinearLayout

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (panelVisible) refreshFromNative()
            handler.postDelayed(this, 450L)
        }
    }

    init {
        // Load real PvZ main.pak bitmaps into RAM cache once for authentic icons/checkboxes/knobs
        storage?.baseDir?.let { PvzPakAssetCache.ensureLoaded(it) }

        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        isClickable = false
        isFocusable = false

        // ==================== 1. MINIMIZED SUNBANK / SHOVEL FLOATING TRIGGER ====================
        fabTray = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = 8 * dp
            setPadding((7 * dp).toInt(), (5 * dp).toInt(), (7 * dp).toInt(), (5 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(WOOD_LIGHT, WOOD_MID, WOOD_DARK)
            ).apply {
                cornerRadius = 11 * dp
                setStroke((2 * dp).toInt(), INK_OUTLINE)
            }
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = (10 * dp).toInt()
                rightMargin = (12 * dp).toInt()
            }
        }
        val triggerSunBmp = PvzPakAssetCache.get(PvzAssetKey.SUN_ICON)
        val triggerIcon1 = ImageView(context).apply {
            if (triggerSunBmp != null) setImageBitmap(triggerSunBmp) else setImageResource(R.drawable.pvz_mod_badge)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val s = (28 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s).apply { marginEnd = (5 * dp).toInt() }
        }
        val triggerLabel = TextView(context).apply {
            text = "MOD"
            setTextColor(SUN_GOLD)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(2f, 0f, 1.5f, INK_OUTLINE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (5 * dp).toInt() }
        }
        val triggerShovelBmp = PvzPakAssetCache.get(PvzAssetKey.SHOVEL)
        fabTray.addView(triggerIcon1)
        fabTray.addView(triggerLabel)
        if (triggerShovelBmp != null) {
            fabTray.addView(ImageView(context).apply {
                setImageBitmap(triggerShovelBmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val s = (24 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(s, s)
            })
        }
        setupDraggableFab(fabTray)

        // ==================== 2. DIMMED BACKDROP + GRAVESTONE MODAL ====================
        dimBackdrop = FrameLayout(context).apply {
            visibility = View.GONE
            setBackgroundColor(DIM_INDIGO)
            isClickable = true
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val screenW = context.resources.displayMetrics.widthPixels.coerceAtLeast((360 * dp).toInt())
        val screenH = context.resources.displayMetrics.heightPixels.coerceAtLeast((240 * dp).toInt())
        val maxModalW = (screenW - (18 * dp).toInt()).coerceAtLeast((260 * dp).toInt())
        val maxModalH = (screenH - (14 * dp).toInt()).coerceAtLeast((200 * dp).toInt())
        val modalW = (screenW * 0.86f).toInt().coerceIn((260 * dp).toInt(), maxModalW)
        val modalH = (screenH * 0.88f).toInt().coerceIn((200 * dp).toInt(), maxModalH)

        val gravestoneDialog = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(STONE_TOP, STONE_MID, STONE_DARK)
            ).apply {
                cornerRadii = floatArrayOf(
                    28 * dp, 28 * dp,
                    28 * dp, 28 * dp,
                    18 * dp, 18 * dp,
                    18 * dp, 18 * dp
                )
                setStroke((3 * dp).toInt(), INK_OUTLINE)
            }
            layoutParams = LayoutParams(modalW, modalH).apply { gravity = Gravity.CENTER }
        }
        dimBackdrop.addView(gravestoneDialog)

        // Top Gravestone Arch Header ("MOD MENÜSÜ" in Acid-Lime + live telemetry + stone 'X')
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt())
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleText = TextView(context).apply {
            text = "MOD MENÜSÜ"
            setTextColor(ACID_LIME)
            textSize = 18.5f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(4f, 0f, 2f, INK_OUTLINE)
        }
        statusStrip = TextView(context).apply {
            text = "  •  Hazır"
            setTextColor(STONE_PLAQUE_HI)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(2f, 0f, 1f, INK_OUTLINE)
        }
        titleCol.addView(titleText)
        titleCol.addView(statusStrip)

        val closeBtn = makeStoneButton("✕", STONE_MID, Color.WHITE) { togglePanel(false) }.apply {
            layoutParams = LinearLayout.LayoutParams((38 * dp).toInt(), (34 * dp).toInt())
            setPadding(0, 0, 0, 0)
        }
        headerRow.addView(titleCol)
        headerRow.addView(closeBtn)
        gravestoneDialog.addView(headerRow)

        // Body Split: Left 25% Wooden SeedBank Tab Tray | Right 75% Light-Stone Content Panel
        val bodyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        gravestoneDialog.addView(bodyRow)

        // LEFT: Wooden SeedBank Vertical Tray
        val seedBankTray = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(WOOD_LIGHT, WOOD_MID, WOOD_DARK)
            ).apply {
                cornerRadius = 12 * dp
                setStroke((2.2f * dp).toInt(), INK_OUTLINE)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.25f).apply {
                marginEnd = (8 * dp).toInt()
            }
        }
        tabConsoleCard = makeSeedBankTab("Konsol", PvzAssetKey.ZOMBIENOTE_SMALL) { selectTab(0) }
        tabGmcmCard = makeSeedBankTab("Ayarlar", PvzAssetKey.SUN_ICON) { selectTab(1) }
        tabModsCard = makeSeedBankTab("Modlar", PvzAssetKey.ALMANAC) { selectTab(2) }
        seedBankTray.addView(tabConsoleCard)
        seedBankTray.addView(tabGmcmCard)
        seedBankTray.addView(tabModsCard)
        bodyRow.addView(seedBankTray)

        // RIGHT: Carved Light-Stone Inner Panel (#D9D9E6 with dark ink text)
        val rightStoneHost = FrameLayout(context).apply {
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(STONE_PLAQUE_HI, STONE_LIGHT, Color.rgb(194, 197, 214))
            ).apply {
                cornerRadius = 12 * dp
                setStroke((2.2f * dp).toInt(), INK_OUTLINE)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.75f)
        }
        bodyRow.addView(rightStoneHost)

        // ==================== TAB 1: CONSOLE & QUICK STONE TOOLS ====================
        consolePage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        val chipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val quickCmds = listOf(
            "+1000 Güneş" to "sun 1000",
            "1x Hız" to "speed 1",
            "2x Hız" to "speed 2",
            "3x Hız" to "speed 3",
            "Modları Yenile" to "reload",
            "Hybrid Demo" to "hybrid_demo",
            "Temizle" to "killall",
            "Kazan" to "win",
            "Yardım" to "help"
        )
        for ((label, cmd) in quickCmds) {
            chipsRow.addView(makeStoneButton(label, STONE_PLAQUE_HI, INK_OUTLINE) {
                PvzModBridge.safeExecute(cmd)
                handler.postDelayed({ refreshFromNative() }, 150L)
            })
        }
        chipsScroll.addView(chipsRow)
        consolePage.addView(chipsScroll)

        // Zombie Note Parchment Log Scroll
        logTextView = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(INK_OUTLINE)
            text = "PvZ-SMAPI konsolu hazır. Yukarıdaki taş butonlara dokunabilir veya komut yazabilirsiniz.\n"
        }
        logScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                cornerRadius = 9 * dp
                setColor(PARCHMENT)
                setStroke((1.8f * dp).toInt(), WOOD_MID)
            }
            setPadding((9 * dp).toInt(), (7 * dp).toInt(), (9 * dp).toInt(), (7 * dp).toInt())
            addView(logTextView)
        }
        consolePage.addView(logScroll)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        commandInput = EditText(context).apply {
            hint = "Komut girin (ör: spawn gargantuar 2, sun 2000)"
            setHintTextColor(INK_MUTED)
            setTextColor(INK_OUTLINE)
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(Color.WHITE)
                setStroke((1.6f * dp).toInt(), INK_OUTLINE)
            }
            setPadding((9 * dp).toInt(), (6 * dp).toInt(), (9 * dp).toInt(), (6 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * dp).toInt()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    submitInput()
                    true
                } else false
            }
        }
        val sendBtn = makeStoneButton("ÇALIŞTIR", ACID_LIME, INK_OUTLINE) { submitInput() }
        inputRow.addView(commandInput)
        inputRow.addView(sendBtn)
        consolePage.addView(inputRow)

        // ==================== TAB 2: LIVE GMCM WITH REAL PVZ CHECKBOX & SLIDER ====================
        gmcmPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val gmcmModScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        gmcmModChipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        gmcmModScroll.addView(gmcmModChipsRow)
        gmcmPage.addView(gmcmModScroll)

        gmcmFieldsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
        }
        val gmcmScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(gmcmFieldsContainer)
        }
        gmcmPage.addView(gmcmScroll)

        val gmcmFooter = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        gmcmStatusLabel = TextView(context).apply {
            text = "Ayarlar anında uygulanır."
            setTextColor(INK_MUTED)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val resetBtn = makeStoneButton("Varsayılan", STONE_MID, Color.WHITE) { resetCurrentGmcmDefaults() }
        val applyBtn = makeStoneButton("UYGULA", ACID_LIME, INK_OUTLINE) { applyCurrentGmcmConfig() }
        gmcmFooter.addView(gmcmStatusLabel)
        gmcmFooter.addView(resetBtn)
        gmcmFooter.addView(applyBtn)
        gmcmPage.addView(gmcmFooter)

        // ==================== TAB 3: MODS ROSTER ====================
        modsPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val teleBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 9 * dp
                setColor(STONE_PLAQUE_HI)
                setStroke((1.5f * dp).toInt(), INK_OUTLINE)
            }
        }
        modsTelemetryText = TextView(context).apply {
            text = "Durum okunuyor..."
            setTextColor(INK_OUTLINE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val reloadBtn = makeStoneButton("↻ Yenile", ACID_LIME, INK_OUTLINE) {
            PvzModBridge.safeExecute("reload")
            handler.postDelayed({ refreshFromNative() }, 250L)
        }
        teleBar.addView(modsTelemetryText)
        teleBar.addView(reloadBtn)
        modsPage.addView(teleBar)

        modsListContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, (4 * dp).toInt())
        }
        val modsScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = (4 * dp).toInt()
            }
            addView(modsListContainer)
        }
        modsPage.addView(modsScroll)

        rightStoneHost.addView(consolePage)
        rightStoneHost.addView(gmcmPage)
        rightStoneHost.addView(modsPage)

        addView(dimBackdrop)
        addView(fabTray)
        selectTab(0)
    }

    private fun makeSeedBankTab(label: String, assetKey: PvzAssetKey, onClick: () -> Unit): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }
            setOnClickListener { onClick() }
        }
        val bmp = PvzPakAssetCache.get(assetKey)
        val iconView = ImageView(context).apply {
            if (bmp != null) setImageBitmap(bmp) else setImageResource(R.drawable.pvz_mod_badge)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val s = (30 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s).apply { bottomMargin = (3 * dp).toInt() }
        }
        val labelView = TextView(context).apply {
            text = label
            setTextColor(INK_OUTLINE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        card.addView(iconView)
        card.addView(labelView)
        return card
    }

    private fun styleSeedBankTab(card: LinearLayout, selected: Boolean) {
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            if (selected) intArrayOf(Color.rgb(255, 244, 150), SUN_GOLD)
            else intArrayOf(STONE_PLAQUE_HI, STONE_LIGHT)
        ).apply {
            cornerRadius = 10 * dp
            setStroke((if (selected) 2.5f else 1.8f).times(dp).toInt(), if (selected) Color.WHITE else INK_OUTLINE)
        }
    }

    private fun selectTab(index: Int) {
        currentTab = index
        consolePage.visibility = if (index == 0) View.VISIBLE else View.GONE
        gmcmPage.visibility = if (index == 1) View.VISIBLE else View.GONE
        modsPage.visibility = if (index == 2) View.VISIBLE else View.GONE

        styleSeedBankTab(tabConsoleCard, index == 0)
        styleSeedBankTab(tabGmcmCard, index == 1)
        styleSeedBankTab(tabModsCard, index == 2)

        if (index == 1) loadGmcmModsIfNeeded()
        if (index == 2) refreshFromNative()
    }

    private fun makeStoneButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(textColor)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = 9 * dp
                setColor(bgColor)
                setStroke((1.8f * dp).toInt(), INK_OUTLINE)
            }
            minHeight = (36 * dp).toInt()
            minimumHeight = (36 * dp).toInt()
            minWidth = 0
            minimumWidth = 0
            setPadding((11 * dp).toInt(), (4 * dp).toInt(), (11 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * dp).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun loadGmcmModsIfNeeded() {
        val mgr = storage
        if (mgr == null) {
            gmcmFieldsContainer.removeAllViews()
            gmcmFieldsContainer.addView(TextView(context).apply {
                text = "Profil depolama erişimi yok."
                setTextColor(INK_MUTED)
            })
            return
        }
        val prof = mgr.loadProfile(profileId)
        val installed = mgr.scanInstalledMods()
        val resolved = DependencyResolver.resolve(installed, prof)
        gmcmMods = resolved.orderedLoaded.mapNotNull { entry ->
            val schema = mgr.loadConfigSchema(entry.mod) ?: return@mapNotNull null
            if (schema.fields.isEmpty()) return@mapNotNull null
            entry.mod to schema
        }

        gmcmModChipsRow.removeAllViews()
        if (gmcmMods.isEmpty()) {
            gmcmFieldsContainer.removeAllViews()
            gmcmFieldsContainer.addView(TextView(context).apply {
                text = "Aktif modlar arasında GMCM ayar şeması olan mod yok."
                setTextColor(INK_MUTED)
                setPadding((8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt())
            })
            return
        }

        if (selectedGmcmIndex >= gmcmMods.size) selectedGmcmIndex = 0
        gmcmMods.forEachIndexed { idx, (mod, _) ->
            val selected = idx == selectedGmcmIndex
            val chip = makeStoneButton(
                mod.manifest.displayName(),
                if (selected) TURQUOISE else STONE_PLAQUE_HI,
                INK_OUTLINE
            ) {
                selectedGmcmIndex = idx
                loadGmcmModsIfNeeded()
            }
            gmcmModChipsRow.addView(chip)
        }
        renderSelectedGmcmFields()
    }

    private fun renderSelectedGmcmFields() {
        val mgr = storage ?: return
        val (mod, schema) = gmcmMods.getOrNull(selectedGmcmIndex) ?: return
        val saved = mgr.loadModConfig(profileId, mod.manifest.uniqueId)

        gmcmWorkingValues.clear()
        for (f in schema.fields) {
            val initVal = saved[f.key] ?: f.default
            if (initVal != null) gmcmWorkingValues[f.key] = initVal
        }

        val cbOffBmp = PvzPakAssetCache.get(PvzAssetKey.OPTIONS_CHECKBOX0)
        val cbOnBmp = PvzPakAssetCache.get(PvzAssetKey.OPTIONS_CHECKBOX1)
        val knobBmp = PvzPakAssetCache.get(PvzAssetKey.OPTIONS_SLIDERKNOB)

        gmcmFieldsContainer.removeAllViews()
        for (field in schema.fields) {
            val rowCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((9 * dp).toInt(), (7 * dp).toInt(), (9 * dp).toInt(), (7 * dp).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 9 * dp
                    setColor(STONE_PLAQUE_HI)
                    setStroke((1.4f * dp).toInt(), Color.rgb(122, 126, 152))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * dp).toInt() }
            }
            val label = field.label.ifBlank { field.key }

            when (field.type.lowercase()) {
                "bool" -> {
                    var isChecked = gmcmWorkingValues[field.key]?.jsonPrimitive?.booleanOrNull ?: false
                    val hRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = (44 * dp).toInt()
                    }
                    val cbView = createPvzCheckboxView(isChecked, cbOffBmp, cbOnBmp)
                    val textCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = (10 * dp).toInt()
                        }
                    }
                    textCol.addView(TextView(context).apply {
                        text = label; setTextColor(INK_OUTLINE); textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD
                    })
                    if (field.description.isNotBlank()) {
                        textCol.addView(TextView(context).apply {
                            text = field.description; setTextColor(INK_MUTED); textSize = 11f
                        })
                    }
                    hRow.addView(cbView)
                    hRow.addView(textCol)
                    hRow.setOnClickListener {
                        isChecked = !isChecked
                        gmcmWorkingValues[field.key] = JsonPrimitive(isChecked)
                        updatePvzCheckboxView(cbView, isChecked, cbOffBmp, cbOnBmp)
                    }
                    rowCard.addView(hRow)
                }

                "int", "float" -> {
                    val isInt = field.type.lowercase() == "int"
                    val min = field.min ?: 0.0
                    val max = field.max ?: 100.0
                    val cur = (gmcmWorkingValues[field.key]?.jsonPrimitive?.doubleOrNull ?: min).coerceIn(min, max)
                    val steps = 100
                    val valueText = TextView(context).apply {
                        text = "$label: " + if (isInt) cur.roundToInt().toString() else String.format("%.2f", cur)
                        setTextColor(INK_OUTLINE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                    }
                    rowCard.addView(valueText)
                    if (field.description.isNotBlank()) {
                        rowCard.addView(TextView(context).apply {
                            text = field.description; setTextColor(INK_MUTED); textSize = 11f
                        })
                    }
                    val seek = SeekBar(context).apply {
                        this.max = steps
                        progress = if (max > min) (((cur - min) / (max - min)) * steps).roundToInt().coerceIn(0, steps) else 0
                        progressDrawable = makePvzSliderTrack()
                        val knobSize = (26 * dp).toInt().coerceAtLeast(16)
                        val scaledKnob = knobBmp?.takeUnless { it.isRecycled }?.let {
                            runCatching { Bitmap.createScaledBitmap(it, knobSize, knobSize, true) }.getOrNull()
                        }
                        if (scaledKnob != null) {
                            thumb = BitmapDrawable(resources, scaledKnob)
                        } else {
                            thumb = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setSize((22 * dp).toInt(), (22 * dp).toInt())
                                setColor(WOOD_LIGHT)
                                setStroke((2 * dp).toInt(), INK_OUTLINE)
                            }
                        }
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                                val v = min + (max - min) * (p.toDouble() / steps.toDouble())
                                if (isInt) {
                                    val iv = v.roundToInt()
                                    gmcmWorkingValues[field.key] = JsonPrimitive(iv)
                                    valueText.text = "$label: $iv"
                                } else {
                                    val rv = (v * 100.0).roundToInt() / 100.0
                                    gmcmWorkingValues[field.key] = JsonPrimitive(rv)
                                    valueText.text = "$label: " + String.format("%.2f", rv)
                                }
                            }
                            override fun onStartTrackingTouch(sb: SeekBar?) {}
                            override fun onStopTrackingTouch(sb: SeekBar?) {}
                        })
                    }
                    rowCard.addView(seek)
                }

                "enum" -> {
                    rowCard.addView(TextView(context).apply {
                        text = label; setTextColor(INK_OUTLINE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                    })
                    if (field.description.isNotBlank()) {
                        rowCard.addView(TextView(context).apply {
                            text = field.description; setTextColor(INK_MUTED); textSize = 11f
                        })
                    }
                    val optScroll = HorizontalScrollView(context).apply {
                        isHorizontalScrollBarEnabled = false
                        setPadding(0, (4 * dp).toInt(), 0, 0)
                    }
                    val optRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val curVal = gmcmWorkingValues[field.key]?.jsonPrimitive?.contentOrNull ?: field.options.firstOrNull().orEmpty()
                    val optButtons = mutableListOf<Pair<String, Button>>()
                    for (opt in field.options) {
                        val b = makeStoneButton(
                            opt,
                            if (opt == curVal) ACID_LIME else STONE_LIGHT,
                            INK_OUTLINE
                        ) {
                            gmcmWorkingValues[field.key] = JsonPrimitive(opt)
                            optButtons.forEach { (o, btn) ->
                                btn.background = GradientDrawable().apply {
                                    cornerRadius = 9 * dp
                                    setColor(if (o == opt) ACID_LIME else STONE_LIGHT)
                                    setStroke((1.8f * dp).toInt(), INK_OUTLINE)
                                }
                            }
                        }
                        optButtons += opt to b
                        optRow.addView(b)
                    }
                    optScroll.addView(optRow)
                    rowCard.addView(optScroll)
                }

                else -> {
                    rowCard.addView(TextView(context).apply {
                        text = label; setTextColor(INK_OUTLINE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                    })
                    val curStr = gmcmWorkingValues[field.key]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val et = EditText(context).apply {
                        setText(curStr)
                        setTextColor(INK_OUTLINE)
                        textSize = 12.5f
                        isSingleLine = true
                        background = GradientDrawable().apply {
                            cornerRadius = 7 * dp
                            setColor(Color.WHITE)
                            setStroke((1.4f * dp).toInt(), INK_OUTLINE)
                        }
                        setPadding((8 * dp).toInt(), (5 * dp).toInt(), (8 * dp).toInt(), (5 * dp).toInt())
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                            override fun afterTextChanged(s: Editable?) {
                                gmcmWorkingValues[field.key] = JsonPrimitive(s?.toString().orEmpty())
                            }
                        })
                    }
                    rowCard.addView(et)
                }
            }
            gmcmFieldsContainer.addView(rowCard)
        }
    }

    private fun createPvzCheckboxView(checked: Boolean, offBmp: Bitmap?, onBmp: Bitmap?): View {
        val size = (32 * dp).toInt()
        return if (offBmp != null && onBmp != null) {
            ImageView(context).apply {
                setImageBitmap(if (checked) onBmp else offBmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(size, size)
            }
        } else {
            TextView(context).apply {
                text = if (checked) "✓" else ""
                gravity = Gravity.CENTER
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(INK_OUTLINE)
                background = GradientDrawable().apply {
                    cornerRadius = 7 * dp
                    setColor(if (checked) ACID_LIME else STONE_MID)
                    setStroke((2 * dp).toInt(), INK_OUTLINE)
                }
                layoutParams = LinearLayout.LayoutParams(size, size)
            }
        }
    }

    private fun updatePvzCheckboxView(view: View, checked: Boolean, offBmp: Bitmap?, onBmp: Bitmap?) {
        if (view is ImageView && offBmp != null && onBmp != null) {
            view.setImageBitmap(if (checked) onBmp else offBmp)
        } else if (view is TextView) {
            view.text = if (checked) "✓" else ""
            view.background = GradientDrawable().apply {
                cornerRadius = 7 * dp
                setColor(if (checked) ACID_LIME else STONE_MID)
                setStroke((2 * dp).toInt(), INK_OUTLINE)
            }
        }
    }

    private fun makePvzSliderTrack(): LayerDrawable {
        val bg = GradientDrawable().apply {
            cornerRadius = 6 * dp
            setColor(Color.rgb(66, 74, 60))
            setStroke((1.5f * dp).toInt(), INK_OUTLINE)
        }
        val fill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(ACID_LIME_DEEP, ACID_LIME)
        ).apply {
            cornerRadius = 6 * dp
        }
        val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
        val ld = LayerDrawable(arrayOf(bg, clip))
        ld.setId(0, android.R.id.background)
        ld.setId(1, android.R.id.progress)
        return ld
    }

    private fun resetCurrentGmcmDefaults() {
        val (_, schema) = gmcmMods.getOrNull(selectedGmcmIndex) ?: return
        gmcmWorkingValues.clear()
        for (f in schema.fields) f.default?.let { gmcmWorkingValues[f.key] = it }
        applyCurrentGmcmConfig()
        renderSelectedGmcmFields()
    }

    private fun applyCurrentGmcmConfig() {
        val mgr = storage ?: return
        val (mod, _) = gmcmMods.getOrNull(selectedGmcmIndex) ?: return
        val cfgObj = JsonObject(gmcmWorkingValues.toMap())
        mgr.saveModConfig(profileId, mod.manifest.uniqueId, cfgObj)
        val rawJson = jsonCodec.encodeToString(JsonObject.serializer(), cfgObj)
        PvzModBridge.safeNotifyConfigUpdated(mod.manifest.uniqueId, rawJson)
        gmcmStatusLabel.text = "✓ ${mod.manifest.displayName()} uygulandı!"
        gmcmStatusLabel.setTextColor(Color.rgb(42, 118, 22))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDraggableFab(view: View) {
        var downRawX = 0f
        var downRawY = 0f
        var startTransX = 0f
        var startTransY = 0f
        var dragged = false

        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startTransX = v.translationX
                    startTransY = v.translationY
                    dragged = false
                    v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(80).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (abs(dx) > 8 * dp || abs(dy) > 8 * dp) dragged = true
                    if (dragged) {
                        v.translationX = startTransX + dx
                        v.translationY = startTransY + dy
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    if (!dragged && ev.actionMasked == MotionEvent.ACTION_UP) {
                        togglePanel(!panelVisible)
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun startPolling() {
        if (running) return
        running = true
        handler.post(pollRunnable)
    }

    fun stopPolling() {
        running = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun togglePanel(show: Boolean) {
        panelVisible = show
        dimBackdrop.visibility = if (show) View.VISIBLE else View.GONE
        fabTray.visibility = if (show) View.GONE else View.VISIBLE
        if (show) {
            refreshFromNative()
            if (currentTab == 1) loadGmcmModsIfNeeded()
        }
    }

    private fun submitInput() {
        val cmd = commandInput.text.toString().trim()
        if (cmd.isEmpty()) return
        commandInput.setText("")
        PvzModBridge.safeExecute(cmd)
        handler.postDelayed({ refreshFromNative() }, 150L)
    }

    private fun refreshFromNative() {
        runCatching {
            val statusJson = Json.parseToJsonElement(PvzModBridge.safeGetStatusJson()).jsonObject
            val loaded = statusJson["loadedCount"]?.jsonPrimitive?.int ?: 0
            val skipped = statusJson["skippedCount"]?.jsonPrimitive?.int ?: 0
            val speed = statusJson["speed"]?.jsonPrimitive?.content ?: "1.0"
            val sun = statusJson["sun"]?.jsonPrimitive?.int ?: 0
            val wave = statusJson["wave"]?.jsonPrimitive?.int ?: 0
            val totalWaves = statusJson["totalWaves"]?.jsonPrimitive?.int ?: 0
            val profName = statusJson["profileId"]?.jsonPrimitive?.contentOrNull ?: profileId
            statusStrip.text = "  •  $loaded Mod  •  ${speed}x  •  ☀$sun  •  Dalga $wave/$totalWaves"

            if (currentTab == 2) {
                modsTelemetryText.text = "Profil: $profName • Aktif: $loaded • Atlanan: $skipped • ${speed}x"
                modsListContainer.removeAllViews()

                val modsArr = statusJson["mods"]?.jsonArray
                modsArr?.forEach { el ->
                    val o = el.jsonObject
                    val name = o["name"]?.jsonPrimitive?.contentOrNull ?: o["id"]?.jsonPrimitive?.contentOrNull ?: "?"
                    val id = o["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val ver = o["version"]?.jsonPrimitive?.contentOrNull ?: "1.0.0"
                    val stateName = o["stateName"]?.jsonPrimitive?.contentOrNull ?: "Loaded"
                    val reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val isBad = stateName.contains("Failed", true) || stateName.contains("Suspended", true)
                    modsListContainer.addView(makeModStatusRow(name, "$id • v$ver", if (isBad) "✕ Hata" else "✓ Aktif", reason, isBad))
                }

                val skippedArr = statusJson["skippedMods"]?.jsonArray
                if (skippedArr != null && skippedArr.isNotEmpty()) {
                    modsListContainer.addView(TextView(context).apply {
                        text = "Devre Dışı / Karantinadaki Modlar (${skippedArr.size})"
                        setTextColor(DANGER)
                        textSize = 12f
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding((2 * dp).toInt(), (8 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt())
                    })
                    skippedArr.forEach { el ->
                        val o = el.jsonObject
                        val name = o["name"]?.jsonPrimitive?.contentOrNull ?: o["id"]?.jsonPrimitive?.contentOrNull ?: "?"
                        val id = o["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val ver = o["version"]?.jsonPrimitive?.contentOrNull ?: "1.0.0"
                        val stateName = o["stateName"]?.jsonPrimitive?.contentOrNull ?: "Disabled"
                        val reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        modsListContainer.addView(makeModStatusRow(name, "$id • v$ver", stateName, reason, true))
                    }
                }
            }
        }

        runCatching {
            val arr = Json.parseToJsonElement(PvzModBridge.safeGetLogsJson(lastLogSeq)).jsonArray
            if (arr.isEmpty()) return
            for (el in arr) {
                val obj = el.jsonObject
                val seq = obj["seq"]?.jsonPrimitive?.long ?: continue
                if (seq > lastLogSeq) lastLogSeq = seq
                val lvl = obj["level"]?.jsonPrimitive?.int ?: 2
                val lvlName = obj["levelName"]?.jsonPrimitive?.content ?: "INFO"
                val src = obj["source"]?.jsonPrimitive?.content ?: "SMAPI"
                val msg = obj["message"]?.jsonPrimitive?.content ?: ""

                val color = when (lvl) {
                    0 -> INK_MUTED
                    1 -> Color.rgb(36, 86, 140)
                    2 -> INK_OUTLINE
                    3 -> Color.rgb(154, 92, 0)
                    else -> Color.rgb(181, 44, 39)
                }
                val start = logBuilder.length
                logBuilder.append("[$src $lvlName] $msg\n")
                logBuilder.setSpan(
                    ForegroundColorSpan(color),
                    start,
                    logBuilder.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (logBuilder.length > 36_000) {
                logBuilder.delete(0, logBuilder.length - 28_000)
            }
            logTextView.text = logBuilder
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun makeModStatusRow(
        title: String,
        subtitle: String,
        badge: String,
        reason: String,
        isWarningOrError: Boolean
    ): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((9 * dp).toInt(), (6 * dp).toInt(), (9 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(if (isWarningOrError) Color.rgb(248, 214, 212) else STONE_PLAQUE_HI)
                setStroke((1.5f * dp).toInt(), if (isWarningOrError) DANGER else INK_OUTLINE)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (5 * dp).toInt() }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val left = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        left.addView(TextView(context).apply {
            text = title; setTextColor(INK_OUTLINE); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
        })
        left.addView(TextView(context).apply {
            text = subtitle; setTextColor(INK_MUTED); textSize = 10.5f
        })
        val badgeView = TextView(context).apply {
            text = badge
            setTextColor(if (isWarningOrError) Color.WHITE else INK_OUTLINE)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 7 * dp
                setColor(if (isWarningOrError) DANGER else ACID_LIME)
                setStroke((1.2f * dp).toInt(), INK_OUTLINE)
            }
        }
        row.addView(left)
        row.addView(badgeView)
        card.addView(row)
        if (reason.isNotBlank()) {
            card.addView(TextView(context).apply {
                text = reason
                setTextColor(DANGER)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, (3 * dp).toInt(), 0, 0)
            })
        }
        return card
    }
}
