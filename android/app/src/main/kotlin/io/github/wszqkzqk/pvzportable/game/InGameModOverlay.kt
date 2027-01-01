package io.github.wszqkzqk.pvzportable.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.Switch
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
 * PvZ-themed Floating Draggable "MOD" Badge + 3-Tab In-Game Overlay 2.0:
 *  1) Konsol (Quick action chips + live colorized SMAPI logs + command input)
 *  2) Ayarlar (Live GMCM editor persisted to profile + pushed immediately to LuaRuntime via JNI)
 *  3) Modlar (Loaded/Quarantined/Skipped roster + live telemetry + hot-reload)
 */
class InGameModOverlay(
    context: Context,
    private val storage: ModStorageManager? = null,
    private val profileId: String = "default"
) : FrameLayout(context) {

    private companion object {
        val WOOD_DARK = Color.rgb(66, 39, 18)
        val WOOD_MID = Color.rgb(104, 64, 30)
        val WOOD_BORDER = Color.rgb(166, 114, 58)
        val LAWN_BG = Color.argb(238, 17, 30, 20)
        val CARD_BG = Color.argb(220, 25, 43, 29)
        val CARD_BORDER = Color.rgb(68, 114, 65)
        val GRASS_BRIGHT = Color.rgb(82, 178, 58)
        val GRASS_DARK = Color.rgb(44, 102, 36)
        val SUN_GOLD = Color.rgb(255, 212, 68)
        val CREAM = Color.rgb(245, 236, 208)
        val MUTED = Color.rgb(172, 194, 174)
        val DANGER = Color.rgb(198, 58, 54)
        val WARN = Color.rgb(224, 156, 40)
    }

    private val dp = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val logBuilder = SpannableStringBuilder()
    private val jsonCodec = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private var lastLogSeq = 0L
    private var panelVisible = false
    private var running = false
    private var currentTab = 0 // 0=Console, 1=GMCM, 2=Mods

    private val fabWrapper: LinearLayout
    private val panelOuter: LinearLayout
    private val statusHeader: TextView

    private val tabBtnConsole: Button
    private val tabBtnGmcm: Button
    private val tabBtnMods: Button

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

    // Tab 3: Mods & Telemetry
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
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        isClickable = false
        isFocusable = false

        // 1. Draggable PvZ Wooden-Gear-Sun MOD Badge
        fabWrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            elevation = 8 * dp
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = (10 * dp).toInt()
                rightMargin = (12 * dp).toInt()
            }
        }
        val badgeIcon = ImageView(context).apply {
            setImageResource(R.drawable.pvz_mod_badge)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val size = (50 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        val badgeTag = TextView(context).apply {
            text = "MOD"
            setTextColor(SUN_GOLD)
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding((7 * dp).toInt(), (1 * dp).toInt(), (7 * dp).toInt(), (1 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(Color.argb(230, 56, 33, 15))
                setStroke((1.2f * dp).toInt(), SUN_GOLD)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (-7 * dp).toInt()
            }
        }
        fabWrapper.addView(badgeIcon)
        fabWrapper.addView(badgeTag)
        setupDraggableFab(fabWrapper)

        // 2. PvZ Wooden-Framed Semi-Transparent Panel
        panelOuter = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(WOOD_MID, WOOD_DARK)
            ).apply {
                cornerRadius = 16 * dp
                setStroke((2.2f * dp).toInt(), WOOD_BORDER)
            }
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                val m = (12 * dp).toInt()
                setMargins(m, m, m, m)
            }
        }

        val panelInner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 12 * dp
                setColor(LAWN_BG)
                setStroke((1.2f * dp).toInt(), CARD_BORDER)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        panelOuter.addView(panelInner)

        // Wooden Plank Header Bar
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(112, 69, 32), Color.rgb(74, 44, 20))
            ).apply {
                cornerRadius = 10 * dp
                setStroke((1.5f * dp).toInt(), WOOD_BORDER)
            }
        }
        val headerIcon = ImageView(context).apply {
            setImageResource(R.drawable.pvz_mod_badge)
            val s = (26 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(s, s).apply { marginEnd = (8 * dp).toInt() }
        }
        statusHeader = TextView(context).apply {
            text = "PvZ-SMAPI • Hazır"
            setTextColor(CREAM)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabBtnConsole = makeTabChip("Konsol") { selectTab(0) }
        tabBtnGmcm = makeTabChip("Ayarlar") { selectTab(1) }
        tabBtnMods = makeTabChip("Modlar") { selectTab(2) }
        val closeBtn = makeActionChip("✕", DANGER, Color.rgb(255, 190, 185)) { togglePanel(false) }

        topBar.addView(headerIcon)
        topBar.addView(statusHeader)
        topBar.addView(tabBtnConsole)
        topBar.addView(tabBtnGmcm)
        topBar.addView(tabBtnMods)
        topBar.addView(closeBtn)
        panelInner.addView(topBar)

        val contentHost = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply {
                topMargin = (6 * dp).toInt()
            }
        }
        panelInner.addView(contentHost)

        // ==================== TAB 1: CONSOLE ====================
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
            Triple("☀ +1000 Güneş", "sun 1000", Color.rgb(176, 128, 18)),
            Triple("⚡ 1x", "speed 1", GRASS_DARK),
            Triple("⚡ 2x", "speed 2", Color.rgb(52, 134, 42)),
            Triple("⚡ 3x", "speed 3", Color.rgb(66, 152, 46)),
            Triple("↻ Yenile", "reload", Color.rgb(44, 102, 132)),
            Triple("🧬 Hybrid Demo", "hybrid_demo", Color.rgb(104, 58, 136)),
            Triple("💀 Temizle", "killall", Color.rgb(154, 48, 44)),
            Triple("🏆 Kazan", "win", Color.rgb(148, 104, 24)),
            Triple("📋 Modlar", "list_mods", Color.rgb(64, 78, 66)),
            Triple("❓ Yardım", "help", Color.rgb(64, 78, 66))
        )
        for ((label, cmd, bgColor) in quickCmds) {
            chipsRow.addView(makeActionChip(label, bgColor) {
                PvzModBridge.safeExecute(cmd)
                handler.postDelayed({ refreshFromNative() }, 150L)
            })
        }
        chipsScroll.addView(chipsRow)
        consolePage.addView(chipsScroll)

        logTextView = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(CREAM)
            text = "PvZ-SMAPI konsolu hazır. Komut yazabilir veya yukarıdaki bahçe araçlarını kullanabilirsiniz.\n"
        }
        logScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(Color.argb(200, 9, 16, 11))
                setStroke((1 * dp).toInt(), Color.rgb(52, 86, 54))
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
            hint = "Komut girin (ör: spawn gargantuar 2, plant peashooter 1 2)"
            setHintTextColor(MUTED)
            setTextColor(CREAM)
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(Color.rgb(24, 38, 27))
                setStroke((1 * dp).toInt(), CARD_BORDER)
            }
            setPadding((10 * dp).toInt(), (7 * dp).toInt(), (10 * dp).toInt(), (7 * dp).toInt())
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
        val sendBtn = makeActionChip("Çalıştır", GRASS_BRIGHT, Color.rgb(200, 255, 175)) { submitInput() }
        inputRow.addView(commandInput)
        inputRow.addView(sendBtn)
        consolePage.addView(inputRow)

        // ==================== TAB 2: LIVE GMCM ====================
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
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
        }
        val gmcmScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(CARD_BG)
                setStroke((1 * dp).toInt(), CARD_BORDER)
            }
            addView(gmcmFieldsContainer)
        }
        gmcmPage.addView(gmcmScroll)

        val gmcmFooter = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        gmcmStatusLabel = TextView(context).apply {
            text = "Değişiklikler anında oyuna uygulanır."
            setTextColor(MUTED)
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val resetGmcmBtn = makeActionChip("↺ Varsayılan", Color.rgb(88, 72, 46)) { resetCurrentGmcmDefaults() }
        val applyGmcmBtn = makeActionChip("✓ Uygula & Kaydet", GRASS_BRIGHT, SUN_GOLD) { applyCurrentGmcmConfig() }
        gmcmFooter.addView(gmcmStatusLabel)
        gmcmFooter.addView(resetGmcmBtn)
        gmcmFooter.addView(applyGmcmBtn)
        gmcmPage.addView(gmcmFooter)

        // ==================== TAB 3: MODS & TELEMETRY ====================
        modsPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val teleBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(CARD_BG)
                setStroke((1 * dp).toInt(), WOOD_BORDER)
            }
        }
        modsTelemetryText = TextView(context).apply {
            text = "Durum okunuyor..."
            setTextColor(CREAM)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val reloadBtn = makeActionChip("↻ Modları Yenile", GRASS_BRIGHT, SUN_GOLD) {
            PvzModBridge.safeExecute("reload")
            handler.postDelayed({ refreshFromNative() }, 250L)
        }
        teleBar.addView(modsTelemetryText)
        teleBar.addView(reloadBtn)
        modsPage.addView(teleBar)

        modsListContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt())
        }
        val modsScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = (6 * dp).toInt()
            }
            addView(modsListContainer)
        }
        modsPage.addView(modsScroll)

        contentHost.addView(consolePage)
        contentHost.addView(gmcmPage)
        contentHost.addView(modsPage)

        addView(panelOuter)
        addView(fabWrapper)
        selectTab(0)
    }

    private fun selectTab(index: Int) {
        currentTab = index
        consolePage.visibility = if (index == 0) View.VISIBLE else View.GONE
        gmcmPage.visibility = if (index == 1) View.VISIBLE else View.GONE
        modsPage.visibility = if (index == 2) View.VISIBLE else View.GONE

        styleTabChip(tabBtnConsole, index == 0)
        styleTabChip(tabBtnGmcm, index == 1)
        styleTabChip(tabBtnMods, index == 2)

        if (index == 1) loadGmcmModsIfNeeded()
        if (index == 2) refreshFromNative()
    }

    private fun makeTabChip(label: String, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            minHeight = (30 * dp).toInt()
            minimumHeight = (30 * dp).toInt()
            minWidth = 0
            minimumWidth = 0
            setPadding((10 * dp).toInt(), (3 * dp).toInt(), (10 * dp).toInt(), (3 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (5 * dp).toInt() }
            setOnClickListener { onClick() }
        }
    }

    private fun styleTabChip(btn: Button, selected: Boolean) {
        btn.setTextColor(if (selected) Color.rgb(18, 34, 14) else CREAM)
        btn.background = GradientDrawable().apply {
            cornerRadius = 8 * dp
            setColor(if (selected) SUN_GOLD else Color.rgb(48, 30, 15))
            setStroke((1.2f * dp).toInt(), if (selected) Color.WHITE else WOOD_BORDER)
        }
    }

    private fun makeActionChip(
        label: String,
        bgColor: Int,
        strokeColor: Int = Color.argb(140, 230, 245, 210),
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = 9 * dp
                setColor(bgColor)
                setStroke((1.2f * dp).toInt(), strokeColor)
            }
            minHeight = (32 * dp).toInt()
            minimumHeight = (32 * dp).toInt()
            minWidth = 0
            minimumWidth = 0
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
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
                text = "Profil depolama erişimi mevcut değil."
                setTextColor(MUTED)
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
                setTextColor(MUTED)
                setPadding((8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt())
            })
            return
        }

        if (selectedGmcmIndex >= gmcmMods.size) selectedGmcmIndex = 0
        gmcmMods.forEachIndexed { idx, (mod, _) ->
            val selected = idx == selectedGmcmIndex
            val chip = makeActionChip(
                mod.manifest.displayName(),
                if (selected) GRASS_BRIGHT else Color.rgb(42, 60, 44),
                if (selected) SUN_GOLD else CARD_BORDER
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

        gmcmFieldsContainer.removeAllViews()
        val title = TextView(context).apply {
            text = schema.title.ifBlank { "${mod.manifest.displayName()} Ayarları" }
            setTextColor(SUN_GOLD)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, (6 * dp).toInt())
        }
        gmcmFieldsContainer.addView(title)

        for (field in schema.fields) {
            val rowCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 8 * dp
                    setColor(Color.argb(170, 14, 24, 16))
                    setStroke((1 * dp).toInt(), Color.rgb(52, 86, 54))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * dp).toInt() }
            }
            val label = field.label.ifBlank { field.key }

            when (field.type.lowercase()) {
                "bool" -> {
                    val hRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val textCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    textCol.addView(TextView(context).apply {
                        text = label; setTextColor(CREAM); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
                    })
                    if (field.description.isNotBlank()) {
                        textCol.addView(TextView(context).apply {
                            text = field.description; setTextColor(MUTED); textSize = 11f
                        })
                    }
                    val sw = Switch(context).apply {
                        isChecked = gmcmWorkingValues[field.key]?.jsonPrimitive?.booleanOrNull ?: false
                        setOnCheckedChangeListener { _, checked ->
                            gmcmWorkingValues[field.key] = JsonPrimitive(checked)
                        }
                    }
                    hRow.addView(textCol)
                    hRow.addView(sw)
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
                        setTextColor(CREAM); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
                    }
                    rowCard.addView(valueText)
                    if (field.description.isNotBlank()) {
                        rowCard.addView(TextView(context).apply {
                            text = field.description; setTextColor(MUTED); textSize = 11f
                        })
                    }
                    val seek = SeekBar(context).apply {
                        this.max = steps
                        progress = if (max > min) (((cur - min) / (max - min)) * steps).roundToInt().coerceIn(0, steps) else 0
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
                        text = label; setTextColor(CREAM); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
                    })
                    if (field.description.isNotBlank()) {
                        rowCard.addView(TextView(context).apply {
                            text = field.description; setTextColor(MUTED); textSize = 11f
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
                        val b = makeActionChip(
                            opt,
                            if (opt == curVal) GRASS_BRIGHT else Color.rgb(38, 52, 40),
                            if (opt == curVal) SUN_GOLD else CARD_BORDER
                        ) {
                            gmcmWorkingValues[field.key] = JsonPrimitive(opt)
                            optButtons.forEach { (o, btn) ->
                                btn.background = GradientDrawable().apply {
                                    cornerRadius = 9 * dp
                                    setColor(if (o == opt) GRASS_BRIGHT else Color.rgb(38, 52, 40))
                                    setStroke((1.2f * dp).toInt(), if (o == opt) SUN_GOLD else CARD_BORDER)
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
                        text = label; setTextColor(CREAM); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
                    })
                    val curStr = gmcmWorkingValues[field.key]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val et = EditText(context).apply {
                        setText(curStr)
                        setTextColor(CREAM)
                        textSize = 12f
                        isSingleLine = true
                        setBackgroundColor(Color.rgb(24, 38, 27))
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

    private fun resetCurrentGmcmDefaults() {
        val (_, schema) = gmcmMods.getOrNull(selectedGmcmIndex) ?: return
        gmcmWorkingValues.clear()
        for (f in schema.fields) {
            f.default?.let { gmcmWorkingValues[f.key] = it }
        }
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
        gmcmStatusLabel.text = "✓ ${mod.manifest.displayName()} ayarları uygulandı!"
        gmcmStatusLabel.setTextColor(SUN_GOLD)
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
        panelOuter.visibility = if (show) View.VISIBLE else View.GONE
        fabWrapper.visibility = if (show) View.GONE else View.VISIBLE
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
            statusHeader.text = "PvZ-SMAPI • $loaded Mod • ⚡${speed}x • ☀$sun • Dalga $wave/$totalWaves"

            if (currentTab == 2) {
                modsTelemetryText.text = "Profil: $profName • Yüklü: $loaded • Atlanan: $skipped • Hız: ${speed}x • ☀$sun"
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
                        text = "Devre Dışı / Karantinaya Alınan Modlar (${skippedArr.size})"
                        setTextColor(SUN_GOLD)
                        textSize = 12f
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding((4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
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
                    0 -> Color.rgb(138, 154, 142)
                    1 -> Color.rgb(155, 206, 232)
                    2 -> Color.rgb(220, 244, 214)
                    3 -> SUN_GOLD
                    else -> Color.rgb(255, 112, 108)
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
            setPadding((10 * dp).toInt(), (7 * dp).toInt(), (10 * dp).toInt(), (7 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(if (isWarningOrError) Color.argb(185, 58, 26, 22) else CARD_BG)
                setStroke((1 * dp).toInt(), if (isWarningOrError) WARN else CARD_BORDER)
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
            text = title; setTextColor(CREAM); textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD
        })
        left.addView(TextView(context).apply {
            text = subtitle; setTextColor(MUTED); textSize = 10.5f
        })
        val badgeView = TextView(context).apply {
            text = badge
            setTextColor(Color.WHITE)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 7 * dp
                setColor(if (isWarningOrError) DANGER else GRASS_DARK)
            }
        }
        row.addView(left)
        row.addView(badgeView)
        card.addView(row)
        if (reason.isNotBlank()) {
            card.addView(TextView(context).apply {
                text = reason
                setTextColor(SUN_GOLD)
                textSize = 11f
                setPadding(0, (3 * dp).toInt(), 0, 0)
            })
        }
        return card
    }
}
