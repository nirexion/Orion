package com.example.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class OverlayBridgeState(
    val isRunning: Boolean = false,
    val isExpanded: Boolean = false,
    val selectedModelId: String = "gemini-4-hydrogen",
    val selectedModelDisplay: String = "Gemini 4 Hydrogen",
    val activeProviderId: String = "GEMINI",
    val activeProfile: String = "PRO",
    val chatHistoryPolicyLabel: String = "AI Provider History Only (Zero Local DB Chat)",
    val taskStatusText: String = "AI ↔ Android & MCP Bridge Ready",
    val lastMiniChatReply: String = "Copy any AI response/code/MCP tool call from Gemini, Claude, or ChatGPT, or code directly in GitHub/Browser."
)

object OrionOverlayBus {
    private val _state = MutableStateFlow(OverlayBridgeState())
    val state: StateFlow<OverlayBridgeState> = _state.asStateFlow()

    var onQuickPromptSubmitted: ((String) -> Unit)? = null
    var onSelectModelRequested: ((String) -> Unit)? = null
    var onLaunchOfficialAiAppRequested: ((String) -> Unit)? = null
    var onRunClipboardCommandRequested: (() -> Unit)? = null
    var onQuickMobileOsActionRequested: ((String) -> Unit)? = null
    var onOpenGitHubCodingRequested: ((String) -> Unit)? = null
    var onOpenBrowserIdeRequested: ((String) -> Unit)? = null
    var onPauseResumeRequested: (() -> Unit)? = null
    var onCancelTaskRequested: (() -> Unit)? = null
    var onVoiceToggleRequested: (() -> Unit)? = null

    fun updateState(transform: (OverlayBridgeState) -> OverlayBridgeState) {
        _state.value = transform(_state.value)
    }
}

/**
 * Movable Floating Orion AI ↔ Android, GitHub Coding & MCP Execution Bridge using WindowManager.
 * - No static preset option menus: provides a live free-form execution bridge between AI models
 *   (Gemini, Claude, ChatGPT), MCP Servers, Direct GitHub App / Browser Coding, and Android OS execution.
 */
class OrionOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootContainer: FrameLayout? = null
    private var collapsedOrbView: View? = null
    private var expandedCardView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ValueAnimator? = null

    private var modelBadgeView: TextView? = null
    private var historyPolicyBadgeView: TextView? = null
    private var taskProgressView: TextView? = null
    private var miniReplyView: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OVERLAY -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SYNC_TELEMETRY -> {
                refreshDynamicLabels()
                return START_NOT_STICKY
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            OrionOverlayBus.updateState { it.copy(isRunning = false) }
            stopSelf()
            return START_NOT_STICKY
        }

        if (rootContainer == null) {
            createOverlayWindow()
        } else {
            refreshDynamicLabels()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlayWindow() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(110)
        }
        layoutParams = params

        val container = FrameLayout(this)

        // 1. Collapsed Floating Orion Bridge Orb (64dp)
        val orbFrame = FrameLayout(this).apply {
            val sizePx = dp(64)
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#FF77D7FF"),
                    Color.parseColor("#FF7777FF"),
                    Color.parseColor("#FF080D18")
                )
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#CC77D7FF"))
            }
            elevation = dp(10).toFloat()
        }

        val orbLabel = TextView(this).apply {
            text = "ORION\nBRIDGE"
            setTextColor(Color.parseColor("#FFF3F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        orbFrame.addView(
            orbLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        pulseAnimator = ValueAnimator.ofFloat(0.95f, 1.06f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                orbFrame.scaleX = scale
                orbFrame.scaleY = scale
            }
            start()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        orbFrame.setOnTouchListener { _, event ->
            val currentParams = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = currentParams.x
                    initialY = currentParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        isDragging = true
                    }
                    currentParams.x = initialX + dx
                    currentParams.y = initialY + dy
                    runCatching { wm.updateViewLayout(container, currentParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        setExpandedMode(true)
                    }
                    true
                }
                else -> false
            }
        }
        collapsedOrbView = orbFrame

        // 2. Expanded Local Android Device Workflow & GitHub/Browser Coding Bridge Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#F5080D18"),
                    Color.parseColor("#F5101A2B")
                )
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#6677D7FF"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(340), FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this).apply {
            text = "ORION AI ↔ LOCAL ANDROID WORKFLOW BRIDGE"
            setTextColor(Color.parseColor("#FF77D7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val collapseBtn = createActionChip("Minimize", "#FF93A4BD") {
            setExpandedMode(false)
        }
        headerRow.addView(titleView)
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        val currentState = OrionOverlayBus.state.value
        val modelBadge = TextView(this).apply {
            text = "AI Presence: ${currentState.selectedModelDisplay} (${currentState.activeProviderId}) • ${currentState.activeProfile}"
            setTextColor(Color.parseColor("#FFF3F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(0, dp(4), 0, dp(2))
        }
        modelBadgeView = modelBadge
        card.addView(modelBadge)

        val historyPolicyBadge = TextView(this).apply {
            text = "${currentState.chatHistoryPolicyLabel} • Local Android Runtime"
            setTextColor(Color.parseColor("#FF38E8B0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setPadding(0, 0, 0, dp(6))
        }
        historyPolicyBadgeView = historyPolicyBadge
        card.addView(historyPolicyBadge)

        val scrollContainer = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(300)
            )
        }
        val deckContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Section 1: AI Provider & GitHub App Bridge Handoff
        deckContent.addView(createSectionHeader("1. AI PRESENCE & GITHUB APP LIVE BRIDGE"))
        deckContent.addView(
            createHorizontalChipRow(
                listOf(
                    Triple("ChatGPT App", "#FF38E8B0") {
                        setExpandedMode(false)
                        OrionOverlayBus.onLaunchOfficialAiAppRequested?.invoke("OPENAI")
                    },
                    Triple("Gemini App", "#FF77D7FF") {
                        setExpandedMode(false)
                        OrionOverlayBus.onLaunchOfficialAiAppRequested?.invoke("GEMINI")
                    },
                    Triple("Claude App", "#FF7777FF") {
                        setExpandedMode(false)
                        OrionOverlayBus.onLaunchOfficialAiAppRequested?.invoke("ANTHROPIC")
                    },
                    Triple("GitHub App", "#FFFFC857") {
                        setExpandedMode(false)
                        OrionOverlayBus.onLaunchOfficialAiAppRequested?.invoke("GITHUB")
                    }
                )
            )
        )

        // Section 2: Instant Clipboard AI Output / Code Local Workflow Runner
        deckContent.addView(createSectionHeader("2. RUN COPIED AI OUTPUT ON LOCAL ANDROID DEVICE"))
        val clipboardBtn = createActionChip(
            "▶ Execute Copied AI Output / Code on Local Device",
            "#FFFFC857"
        ) {
            OrionOverlayBus.onRunClipboardCommandRequested?.invoke()
            refreshDynamicLabels()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }
        deckContent.addView(clipboardBtn)

        // Section 3: Direct GitHub Repo & Browser Coding Injector inside the Overlay
        deckContent.addView(createSectionHeader("3. DIRECT GITHUB & BROWSER CODING BRIDGE"))
        val repoPathInput = EditText(this).apply {
            setText("google/artemis:README.md")
            hint = "owner/repo:path/to/file.kt or https://github.dev/..."
            setHintTextColor(Color.parseColor("#FF5E718D"))
            setTextColor(Color.parseColor("#FFF3F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF152238"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#33A0CDFF"))
            }
        }
        deckContent.addView(repoPathInput)

        deckContent.addView(
            createHorizontalChipRow(
                listOf(
                    Triple("Code in GitHub App", "#FFFFC857") {
                        val target = repoPathInput.text?.toString()?.trim().orEmpty()
                        setExpandedMode(false)
                        OrionOverlayBus.onOpenGitHubCodingRequested?.invoke(target)
                    },
                    Triple("Code in Browser IDE (github.dev)", "#FF77D7FF") {
                        val target = repoPathInput.text?.toString()?.trim()?.substringBefore(":").orEmpty()
                        setExpandedMode(false)
                        OrionOverlayBus.onOpenBrowserIdeRequested?.invoke(target)
                    }
                )
            )
        )

        // Section 4: Live Execution Bridge Telemetry & Output Trace
        val taskStatus = TextView(this).apply {
            text = currentState.taskStatusText
            setTextColor(Color.parseColor("#FF93A4BD"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A77D7FF"))
                cornerRadius = dp(8).toFloat()
            }
        }
        taskProgressView = taskStatus
        deckContent.addView(taskStatus)

        val replyBox = TextView(this).apply {
            text = currentState.lastMiniChatReply
            setTextColor(Color.parseColor("#FFF3F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, dp(6))
        }
        miniReplyView = replyBox
        deckContent.addView(replyBox)

        scrollContainer.addView(deckContent)
        card.addView(scrollContainer)

        // Section 5: Free-Form Dynamic AI / MCP / Android OS Directive Input
        val inputEdit = EditText(this).apply {
            hint = "Enter any free-form AI directive, MCP JSON-RPC, URL, or OS command…"
            setHintTextColor(Color.parseColor("#FF5E718D"))
            setTextColor(Color.parseColor("#FFF3F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF152238"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#33A0CDFF"))
            }
        }
        card.addView(inputEdit)

        val actionRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(2))
        }
        val sendBtn = createActionChip("Execute Bridge", "#FF77D7FF") {
            val text = inputEdit.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                inputEdit.setText("")
                OrionOverlayBus.onQuickPromptSubmitted?.invoke(text)
                refreshDynamicLabels()
            }
        }
        val voiceBtn = createActionChip("Voice Mic", "#FF7777FF") {
            OrionOverlayBus.onVoiceToggleRequested?.invoke()
        }
        val pauseBtn = createActionChip("Pause/Resume", "#FFFFC857") {
            OrionOverlayBus.onPauseResumeRequested?.invoke()
            refreshDynamicLabels()
        }
        actionRow1.addView(sendBtn)
        actionRow1.addView(voiceBtn)
        actionRow1.addView(pauseBtn)
        card.addView(actionRow1)

        val actionRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }
        val cancelTaskBtn = createActionChip("Cancel", "#FFFF5C77") {
            OrionOverlayBus.onCancelTaskRequested?.invoke()
            refreshDynamicLabels()
        }
        val expandFullBtn = createActionChip("Open MCP Studio", "#FF38E8B0") {
            setExpandedMode(false)
            val activityIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(activityIntent)
        }
        val closeOverlayBtn = createActionChip("Close Orb", "#FF93A4BD") {
            stopSelf()
        }
        actionRow2.addView(cancelTaskBtn)
        actionRow2.addView(expandFullBtn)
        actionRow2.addView(closeOverlayBtn)
        card.addView(actionRow2)

        expandedCardView = card

        container.addView(orbFrame)
        container.addView(card)
        rootContainer = container

        try {
            wm.addView(container, params)
            OrionOverlayBus.updateState { it.copy(isRunning = true, isExpanded = false) }
        } catch (_: Exception) {
            OrionOverlayBus.updateState { it.copy(isRunning = false) }
            stopSelf()
        }
    }

    private fun createSectionHeader(title: String): TextView {
        return TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#FF77D7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(4))
        }
    }

    private fun createHorizontalChipRow(
        items: List<Triple<String, String, () -> Unit>>
    ): HorizontalScrollView {
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(4)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        items.forEach { (label, hex, action) ->
            row.addView(createActionChip(label, hex, action))
        }
        scroll.addView(row)
        return scroll
    }

    private fun setExpandedMode(expanded: Boolean) {
        val wm = windowManager ?: return
        val container = rootContainer ?: return
        val params = layoutParams ?: return

        collapsedOrbView?.visibility = if (expanded) View.GONE else View.VISIBLE
        expandedCardView?.visibility = if (expanded) View.VISIBLE else View.GONE

        params.flags = if (expanded) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        refreshDynamicLabels()
        runCatching { wm.updateViewLayout(container, params) }
        OrionOverlayBus.updateState { it.copy(isExpanded = expanded) }
    }

    private fun refreshDynamicLabels() {
        val state = OrionOverlayBus.state.value
        modelBadgeView?.text =
            "Brain: ${state.selectedModelDisplay} (${state.activeProviderId}) • ${state.activeProfile}"
        historyPolicyBadgeView?.text =
            "${state.chatHistoryPolicyLabel} • Live MCP Host"
        taskProgressView?.text = state.taskStatusText
        miniReplyView?.text = state.lastMiniChatReply
    }

    private fun createActionChip(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(hexColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            minHeight = dp(30)
            minimumHeight = dp(30)
            minWidth = 0
            minimumWidth = 0
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18FFFFFF"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor(hexColor))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    override fun onDestroy() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        try {
            rootContainer?.let { windowManager?.removeView(it) }
        } catch (_: Exception) {
        }
        rootContainer = null
        OrionOverlayBus.updateState { it.copy(isRunning = false, isExpanded = false) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OVERLAY = "com.nirexion.orion.action.START_OVERLAY"
        const val ACTION_STOP_OVERLAY = "com.nirexion.orion.action.STOP_OVERLAY"
        const val ACTION_SYNC_TELEMETRY = "com.nirexion.orion.action.SYNC_OVERLAY_TELEMETRY"

        fun canDrawOverlays(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }

        fun startOverlay(context: Context) {
            if (!canDrawOverlays(context)) return
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_START_OVERLAY
            }
            context.startService(intent)
        }

        fun stopOverlay(context: Context) {
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_STOP_OVERLAY
            }
            context.startService(intent)
        }

        fun syncTelemetry(context: Context) {
            if (!OrionOverlayBus.state.value.isRunning) return
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_SYNC_TELEMETRY
            }
            context.startService(intent)
        }
    }
}
