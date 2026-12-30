package io.github.wszqkzqk.pvzportable.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.abs

/**
 * Floating draggable "MOD" button + semi-transparent in-game SMAPI Console & Quick Actions overlay.
 * Pure Android Views so it sits cleanly inside SDLActivity's RelativeLayout with minimal memory footprint.
 */
class InGameModOverlay(context: Context) : FrameLayout(context) {
    private val dp = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val logBuilder = SpannableStringBuilder()
    private var lastLogSeq = 0L
    private var panelVisible = false
    private var running = false

    private val fabButton: TextView
    private val panelContainer: LinearLayout
    private val statusHeader: TextView
    private val logTextView: TextView
    private val logScroll: ScrollView
    private val commandInput: EditText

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

        // Draggable floating MOD badge
        fabButton = TextView(context).apply {
            text = "MOD"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(185, 34, 139, 34))
                setStroke((2 * dp).toInt(), Color.argb(230, 180, 255, 180))
            }
            val size = (48 * dp).toInt()
            layoutParams = LayoutParams(size, size).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = (14 * dp).toInt()
                rightMargin = (14 * dp).toInt()
            }
        }
        setupDraggableFab(fabButton)

        // Semi-transparent SMAPI Console Overlay Panel
        panelContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp
                setColor(Color.argb(232, 18, 22, 26))
                setStroke((1.5f * dp).toInt(), Color.argb(200, 90, 210, 110))
            }
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                val m = (14 * dp).toInt()
                setMargins(m, m, m, m)
            }
        }

        // Top bar: Title + status + close button
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusHeader = TextView(context).apply {
            text = "PvZ-SMAPI Konsolu"
            setTextColor(Color.rgb(130, 240, 145))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = makeActionChip("✕ Kapat", Color.rgb(175, 55, 55)) { togglePanel(false) }
        topRow.addView(statusHeader)
        topRow.addView(closeBtn)
        panelContainer.addView(topRow)

        // Quick command chips for touch users
        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, (6 * dp).toInt(), 0, (6 * dp).toInt())
        }
        val chipsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val quickCmds = listOf(
            "🧬 Hybrid Demo" to "hybrid_demo",
            "☀ +1000 Güneş" to "sun 1000",
            "⚡ 1x" to "speed 1",
            "⚡ 2x" to "speed 2",
            "⚡ 3x" to "speed 3",
            "↻ Modları Yenile" to "reload",
            "📋 Mod Listesi" to "list_mods",
            "💀 Zombileri Temizle" to "killall",
            "🏆 Bölümü Kazan" to "win",
            "❓ Yardım" to "help"
        )
        for ((label, cmd) in quickCmds) {
            chipsRow.addView(makeActionChip(label, Color.rgb(42, 68, 52)) {
                PvzModBridge.safeExecute(cmd)
                handler.postDelayed({ refreshFromNative() }, 150L)
            })
        }
        chipsScroll.addView(chipsRow)
        panelContainer.addView(chipsScroll)

        // Live colorized SMAPI log scroll
        logTextView = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            setTextColor(Color.rgb(225, 232, 236))
            text = "SMAPI konsolu hazır. Komut yazabilir veya yukarıdaki hızlı tuşları kullanabilirsiniz.\n"
        }
        logScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setBackgroundColor(Color.argb(170, 10, 12, 15))
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            addView(logTextView)
        }
        panelContainer.addView(logScroll)

        // Bottom command input bar
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (6 * dp).toInt(), 0, 0)
        }
        commandInput = EditText(context).apply {
            hint = "Komut girin (ör: spawn gargantuar 2, plant peashooter 1 2)"
            setHintTextColor(Color.rgb(130, 145, 155))
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setBackgroundColor(Color.rgb(30, 36, 44))
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    submitInput()
                    true
                } else false
            }
        }
        val sendBtn = makeActionChip("Çalıştır", Color.rgb(46, 130, 72)) { submitInput() }
        inputRow.addView(commandInput)
        inputRow.addView(sendBtn)
        panelContainer.addView(inputRow)

        addView(panelContainer)
        addView(fabButton)
    }

    private fun makeActionChip(label: String, bgColor: Int, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            textSize = 11.5f
            background = GradientDrawable().apply {
                cornerRadius = 8 * dp
                setColor(bgColor)
            }
            minHeight = (32 * dp).toInt()
            minimumHeight = (32 * dp).toInt()
            minWidth = 0
            minimumWidth = 0
            setPadding((10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (6 * dp).toInt()
            }
            setOnClickListener { onClick() }
        }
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
                MotionEvent.ACTION_UP -> {
                    if (!dragged) togglePanel(!panelVisible)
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
        panelContainer.visibility = if (show) View.VISIBLE else View.GONE
        fabButton.visibility = if (show) View.GONE else View.VISIBLE
        if (show) refreshFromNative()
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
            val speed = statusJson["speed"]?.jsonPrimitive?.content ?: "1.0"
            val sun = statusJson["sun"]?.jsonPrimitive?.int ?: 0
            val wave = statusJson["wave"]?.jsonPrimitive?.int ?: 0
            val totalWaves = statusJson["totalWaves"]?.jsonPrimitive?.int ?: 0
            statusHeader.text = "PvZ-SMAPI • $loaded Mod • Hız ${speed}x • ☀$sun • Dalga $wave/$totalWaves"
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
                    0 -> Color.rgb(130, 140, 150)
                    1 -> Color.rgb(155, 195, 225)
                    2 -> Color.rgb(220, 238, 225)
                    3 -> Color.rgb(255, 212, 96)
                    else -> Color.rgb(255, 110, 110)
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
}
