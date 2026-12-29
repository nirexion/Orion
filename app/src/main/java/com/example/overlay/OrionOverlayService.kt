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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

data class OverlayBridgeState(
    val isRunning: Boolean = false,
    val isExpanded: Boolean = false,
    val selectedModelId: String = "mcp-connector",
    val selectedModelDisplay: String = "MCP • ChatGPT / Claude / Gemini",
    val activeProviderId: String = "MCP",
    val activeProfile: String = "AUTONOMOUS",
    val serverThreadPointer: String = "Scope: Entire Device (All Apps)",
    val chatHistoryPolicyLabel: String = "Bridge Only • Zero In-App Chat • Zero Local DB",
    val taskStatusText: String = "MCP Standby • Start bridge to accept AI calls",
    val lastMiniChatReply: String = "Live executions from ChatGPT, Gemini, or Claude appear here. Tap STOP anytime.",
    val isLoopActive: Boolean = false,
    val isPaused: Boolean = false,
    val hasPendingApproval: Boolean = false,
    val pendingApprovalSummary: String = ""
)

object OrionOverlayBus {
    private val _state = MutableStateFlow(OverlayBridgeState())
    val state: StateFlow<OverlayBridgeState> = _state.asStateFlow()

    var onQuickPromptSubmitted: ((String) -> Unit)? = null
    var onRunLiveLoopRequested: ((String) -> Unit)? = null
    var onStepObserveAndSendRequested: (() -> Unit)? = null
    var onPauseResumeRequested: (() -> Unit)? = null
    var onCancelTaskRequested: (() -> Unit)? = null
    var onApprovePendingRequested: (() -> Unit)? = null
    var onDenyPendingRequested: (() -> Unit)? = null
    var onRefreshObservationRequested: (() -> Unit)? = null
    var onSelectModelRequested: ((String) -> Unit)? = null
    var onLaunchOfficialAiAppRequested: ((String) -> Unit)? = null
    var onRunClipboardCommandRequested: (() -> Unit)? = null
    var onQuickMobileOsActionRequested: ((String) -> Unit)? = null
    var onOpenGitHubCodingRequested: ((String) -> Unit)? = null
    var onOpenBrowserIdeRequested: ((String) -> Unit)? = null
    var onVoiceToggleRequested: (() -> Unit)? = null

    fun updateState(transform: (OverlayBridgeState) -> OverlayBridgeState) {
        _state.value = transform(_state.value)
    }
}

/**
 * Draggable Floating ORION Autonomous STOP & Live MCP Status HUD.
 * Stays docked cleanly at the screen edge while ChatGPT, Claude, or Gemini runs
 * autonomous MCP commands across the screen or inside a selected app, giving the
 * user instant 1-tap Pause or Emergency STOP control from anywhere on Android.
 */
class OrionOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootContainer: FrameLayout? = null
    private var collapsedOrbView: FrameLayout? = null
    private var expandedCardView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ValueAnimator? = null

    private var modelBadgeView: TextView? = null
    private var scopePointerView: TextView? = null
    private var taskProgressView: TextView? = null
    private var statusDetailView: TextView? = null
    private var approvalContainerView: LinearLayout? = null
    private var approvalTextView: TextView? = null
    private var pauseResumeButtonView: Button? = null
    private var orbSubLabelView: TextView? = null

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

        if (!Settings.canDrawOverlays(this)) {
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

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(10)
            y = dp(150)
        }
        layoutParams = params

        val container = FrameLayout(this)

        // 1. Collapsed Draggable ORION Floating Cosmic Orb (60dp)
        val orbFrame = FrameLayout(this).apply {
            val sizePx = dp(60)
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            background = createOrbDrawable(Color.parseColor("#FF38BDF8"))
            elevation = dp(16).toFloat()
        }

        val orbStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val orbTitle = TextView(this).apply {
            text = "✦"
            setTextColor(Color.parseColor("#FFE0F2FE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val orbSub = TextView(this).apply {
            text = "ORION"
            setTextColor(Color.parseColor("#FF38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        orbSubLabelView = orbSub
        orbStack.addView(orbTitle)
        orbStack.addView(orbSub)
        orbFrame.addView(orbStack)

        pulseAnimator = ValueAnimator.ofFloat(0.95f, 1.05f).apply {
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
                    } else {
                        val screenWidth = resources.displayMetrics.widthPixels
                        currentParams.x = if (currentParams.x + dp(30) < screenWidth / 2) {
                            dp(10)
                        } else {
                            (screenWidth - dp(70)).coerceAtLeast(dp(10))
                        }
                        runCatching { wm.updateViewLayout(container, currentParams) }
                    }
                    true
                }
                else -> false
            }
        }
        collapsedOrbView = orbFrame

        // 2. Expanded Cosmic Glass Floating AI Overlay Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#F5040712"),
                    Color.parseColor("#F50C1428"),
                    Color.parseColor("#F5131E3A")
                )
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#AA38BDF8"))
            }
            elevation = dp(18).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(312), FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this).apply {
            text = "✦ Orion"
            setTextColor(Color.parseColor("#FFF4F7FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val collapseBtn = createActionChip("Minimize", "#FF94A3C4", marginEndDp = 0) {
            setExpandedMode(false)
        }
        headerRow.addView(titleView)
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        val currentState = OrionOverlayBus.state.value
        val modelBadge = TextView(this).apply {
            text = "${currentState.selectedModelDisplay} • ${currentState.chatHistoryPolicyLabel}"
            setTextColor(Color.parseColor("#FFF5F8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
            setPadding(0, dp(4), 0, dp(2))
        }
        modelBadgeView = modelBadge
        card.addView(modelBadge)

        val scopePointer = TextView(this).apply {
            text = currentState.serverThreadPointer
            setTextColor(Color.parseColor("#FF38E8B0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(6))
        }
        scopePointerView = scopePointer
        card.addView(scopePointer)

        val taskStatus = TextView(this).apply {
            text = currentState.taskStatusText
            setTextColor(Color.parseColor("#FF5B9BFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A3A6BFF"))
                cornerRadius = dp(10).toFloat()
            }
        }
        taskProgressView = taskStatus
        card.addView(taskStatus)

        val detailBox = TextView(this).apply {
            text = currentState.lastMiniChatReply
            setTextColor(Color.parseColor("#FFD2D8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, dp(8))
        }
        statusDetailView = detailBox
        card.addView(detailBox)

        // Optional Contextual Safety Approval Banner (shown only if confirm-sensitive is enabled)
        val approvalBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (currentState.hasPendingApproval) View.VISIBLE else View.GONE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFC857"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#AAFFC857"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val approvalTxt = TextView(this).apply {
            text = currentState.pendingApprovalSummary.ifBlank {
                "Approval required for sensitive MCP tool action."
            }
            setTextColor(Color.parseColor("#FFFFC857"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(6))
        }
        approvalTextView = approvalTxt
        approvalBox.addView(approvalTxt)

        val approvalBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        approvalBtnRow.addView(createActionChip("Approve", "#FF38E8B0", weight = 1f) {
            OrionOverlayBus.onApprovePendingRequested?.invoke()
            refreshDynamicLabels()
        })
        approvalBtnRow.addView(createActionChip("Deny", "#FFFF5C77", marginEndDp = 0, weight = 0.8f) {
            OrionOverlayBus.onDenyPendingRequested?.invoke()
            refreshDynamicLabels()
        })
        approvalBox.addView(approvalBtnRow)
        approvalContainerView = approvalBox
        card.addView(approvalBox)

        // Row 1: Giant Pause & EMERGENCY STOP controls
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(6))
        }
        val pauseBtn = createActionChip(
            if (currentState.isPaused) "Resume MCP" else "Pause MCP",
            "#FFFFC857",
            weight = 1f
        ) {
            OrionOverlayBus.onPauseResumeRequested?.invoke()
            refreshDynamicLabels()
        }
        pauseResumeButtonView = pauseBtn
        row1.addView(pauseBtn)

        row1.addView(createActionChip("EMERGENCY STOP", "#FFFF5C77", marginEndDp = 0, weight = 1.25f) {
            OrionOverlayBus.onCancelTaskRequested?.invoke()
            refreshDynamicLabels()
        })
        card.addView(row1)

        // Row 2: Open ORION Deck & Hide Orb
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row2.addView(createActionChip("ORION Deck", "#FF5B9BFF", weight = 1f) {
            setExpandedMode(false)
            openMainApp()
        })
        row2.addView(createActionChip("Hide Orb", "#FF8C9AB5", marginEndDp = 0, weight = 0.8f) {
            stopSelf()
        })
        card.addView(row2)

        expandedCardView = card

        container.addView(orbFrame)
        container.addView(card)
        rootContainer = container

        try {
            wm.addView(container, params)
            OrionOverlayBus.updateState { it.copy(isRunning = true, isExpanded = false) }
            refreshDynamicLabels()
        } catch (_: Exception) {
            OrionOverlayBus.updateState { it.copy(isRunning = false) }
            stopSelf()
        }
    }

    private fun createOrbDrawable(strokeColor: Int): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.parseColor("#FF38BDF8"),
            Color.parseColor("#FF3B82F6"),
            Color.parseColor("#FF6D28D9"),
            Color.parseColor("#FF0C1428")
        )
    ).apply {
        shape = GradientDrawable.OVAL
        setStroke(dp(2), strokeColor)
    }

    private fun openMainApp() {
        val activityIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(activityIntent) }
    }

    private fun createActionChip(
        label: String,
        colorHex: String,
        marginEndDp: Int = 6,
        weight: Float = 0f,
        onClick: () -> Unit
    ): Button {
        val parsed = Color.parseColor(colorHex)
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(parsed)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(6), dp(8), dp(6))
            minHeight = dp(42)
            minimumHeight = dp(42)
            minWidth = 0
            minimumWidth = 0
            background = GradientDrawable().apply {
                setColor(Color.argb(42, Color.red(parsed), Color.green(parsed), Color.blue(parsed)))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), parsed)
            }
            layoutParams = LinearLayout.LayoutParams(
                if (weight > 0f) 0 else LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                weight
            ).apply {
                marginEnd = dp(marginEndDp)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setExpandedMode(expand: Boolean) {
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val container = rootContainer ?: return

        collapsedOrbView?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedCardView?.visibility = if (expand) View.VISIBLE else View.GONE
        params.flags = if (expand) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        refreshDynamicLabels()
        runCatching { wm.updateViewLayout(container, params) }
        OrionOverlayBus.updateState { it.copy(isExpanded = expand) }
    }

    private fun refreshDynamicLabels() {
        val state = OrionOverlayBus.state.value
        modelBadgeView?.text = "${state.selectedModelDisplay} • ${state.chatHistoryPolicyLabel}"
        scopePointerView?.text = state.serverThreadPointer
        taskProgressView?.text = state.taskStatusText
        statusDetailView?.text = state.lastMiniChatReply
        approvalContainerView?.visibility = if (state.hasPendingApproval) View.VISIBLE else View.GONE
        if (state.pendingApprovalSummary.isNotBlank()) {
            approvalTextView?.text = state.pendingApprovalSummary
        }
        pauseResumeButtonView?.text = if (state.isPaused) "Resume MCP" else "Pause MCP"

        val ringColor = when {
            state.hasPendingApproval -> Color.parseColor("#FFFFC857")
            state.isPaused -> Color.parseColor("#FFFFC857")
            state.isLoopActive -> Color.parseColor("#FF38E8B0")
            else -> Color.parseColor("#CC5B9BFF")
        }
        collapsedOrbView?.background = createOrbDrawable(ringColor)
        orbSubLabelView?.text = when {
            state.hasPendingApproval -> "APPR"
            state.isPaused -> "PAUSE"
            state.isLoopActive -> "MCP"
            else -> "IDLE"
        }
        orbSubLabelView?.setTextColor(ringColor)
    }

    override fun onDestroy() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        val container = rootContainer
        if (container != null) {
            runCatching { windowManager?.removeView(container) }
        }
        rootContainer = null
        OrionOverlayBus.updateState { it.copy(isRunning = false, isExpanded = false) }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        const val ACTION_START_OVERLAY = "com.nirexion.orion.action.START_OVERLAY"
        const val ACTION_STOP_OVERLAY = "com.nirexion.orion.action.STOP_OVERLAY"
        const val ACTION_SYNC_TELEMETRY = "com.nirexion.orion.action.SYNC_OVERLAY"

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun startOverlay(context: Context) {
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_START_OVERLAY
            }
            runCatching { context.startService(intent) }
        }

        fun stopOverlay(context: Context) {
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_STOP_OVERLAY
            }
            runCatching { context.startService(intent) }
        }

        fun syncTelemetry(context: Context) {
            if (!OrionOverlayBus.state.value.isRunning) return
            val intent = Intent(context, OrionOverlayService::class.java).apply {
                action = ACTION_SYNC_TELEMETRY
            }
            runCatching { context.startService(intent) }
        }
    }
}
