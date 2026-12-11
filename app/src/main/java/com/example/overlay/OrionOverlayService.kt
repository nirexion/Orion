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
import android.widget.EditText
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
    val selectedModelId: String = "gemini-2.5-flash",
    val selectedModelDisplay: String = "Gemini 2.5 Flash",
    val activeProviderId: String = "GEMINI",
    val activeProfile: String = "AUTONOMOUS",
    val chatHistoryPolicyLabel: String = "AI Provider History Only (Zero Local DB Chat)",
    val taskStatusText: String = "ORION Standby • Ready for Mission",
    val lastMiniChatReply: String = "Tap Pause, Approve, or Emergency Stop anytime while ORION operates another app.",
    val hasPendingApproval: Boolean = false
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
    var onApprovePendingRequested: (() -> Unit)? = null
    var onRefreshObservationRequested: (() -> Unit)? = null

    fun updateState(transform: (OverlayBridgeState) -> OverlayBridgeState) {
        _state.value = transform(_state.value)
    }
}

/**
 * Movable Floating ORION Autonomous Control & Emergency-Stop Overlay (WindowManager).
 * Lets the user monitor active mission progress, approve pending gates, pause/resume,
 * launch a quick mission, or trigger an immediate Emergency Stop while Colab/Drive is open.
 */
class OrionOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootContainer: FrameLayout? = null
    private var collapsedOrbView: View? = null
    private var expandedCardView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ValueAnimator? = null

    private var modelBadgeView: TextView? = null
    private var taskProgressView: TextView? = null
    private var statusDetailView: TextView? = null
    private var approveButtonView: Button? = null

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
            x = dp(12)
            y = dp(120)
        }
        layoutParams = params

        val container = FrameLayout(this)

        // 1. Collapsed Draggable ORION Core Orb (60dp)
        val orbFrame = FrameLayout(this).apply {
            val sizePx = dp(60)
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#FF5B9BFF"),
                    Color.parseColor("#FF3A6BFF"),
                    Color.parseColor("#FF0A1022")
                )
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#CC77D7FF"))
            }
            elevation = dp(10).toFloat()
        }

        val orbLabel = TextView(this).apply {
            text = "ORION\nAGENT"
            setTextColor(Color.parseColor("#FFF5F8FF"))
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
                    }
                    true
                }
                else -> false
            }
        }
        collapsedOrbView = orbFrame

        // 2. Expanded ORION Autonomous Control Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#F5070B14"),
                    Color.parseColor("#F5101829")
                )
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#665B9BFF"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(320), FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(this).apply {
            text = "ORION AUTONOMOUS CONTROL"
            setTextColor(Color.parseColor("#FF5B9BFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val collapseBtn = createActionChip("Minimize", "#FF8C9AB5") {
            setExpandedMode(false)
        }
        headerRow.addView(titleView)
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        val currentState = OrionOverlayBus.state.value
        val modelBadge = TextView(this).apply {
            text = "Provider: ${currentState.selectedModelDisplay} (${currentState.activeProviderId})"
            setTextColor(Color.parseColor("#FFF5F8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(0, dp(4), 0, dp(4))
        }
        modelBadgeView = modelBadge
        card.addView(modelBadge)

        val taskStatus = TextView(this).apply {
            text = currentState.taskStatusText
            setTextColor(Color.parseColor("#FF5B9BFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A3A6BFF"))
                cornerRadius = dp(8).toFloat()
            }
        }
        taskProgressView = taskStatus
        card.addView(taskStatus)

        val detailBox = TextView(this).apply {
            text = currentState.lastMiniChatReply
            setTextColor(Color.parseColor("#FFCBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, dp(8))
        }
        statusDetailView = detailBox
        card.addView(detailBox)

        // Contextual Approve button (only visible when an approval/intervention gate is active)
        val approveBtn = createActionChip("Approve & Continue Pending Step", "#FF38E8B0") {
            OrionOverlayBus.onApprovePendingRequested?.invoke()
            refreshDynamicLabels()
        }.apply {
            visibility = if (currentState.hasPendingApproval) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        approveButtonView = approveBtn
        card.addView(approveBtn)

        // Quick Mission Input
        val inputEdit = EditText(this).apply {
            hint = "Enter mission objective for ORION…"
            setHintTextColor(Color.parseColor("#FF56637D"))
            setTextColor(Color.parseColor("#FFF5F8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF151C2C"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#339CB8FF"))
            }
        }
        card.addView(inputEdit)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(2))
        }
        row1.addView(createActionChip("Plan Mission", "#FF5B9BFF") {
            val text = inputEdit.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                inputEdit.setText("")
                setExpandedMode(false)
                OrionOverlayBus.onQuickPromptSubmitted?.invoke(text)
                openMainApp()
            }
        })
        row1.addView(createActionChip("Observe", "#FF6B7CFF") {
            OrionOverlayBus.onRefreshObservationRequested?.invoke()
            refreshDynamicLabels()
        })
        row1.addView(createActionChip("Pause/Resume", "#FFFFC857") {
            OrionOverlayBus.onPauseResumeRequested?.invoke()
            refreshDynamicLabels()
        })
        card.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        row2.addView(createActionChip("EMERGENCY STOP", "#FFFF5C77") {
            OrionOverlayBus.onCancelTaskRequested?.invoke()
            refreshDynamicLabels()
        })
        row2.addView(createActionChip("Command Center", "#FF38E8B0") {
            setExpandedMode(false)
            openMainApp()
        })
        row2.addView(createActionChip("Close", "#FF8C9AB5") {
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
        } catch (_: Exception) {
            OrionOverlayBus.updateState { it.copy(isRunning = false) }
            stopSelf()
        }
    }

    private fun openMainApp() {
        val activityIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(activityIntent) }
    }

    private fun createActionChip(label: String, colorHex: String, onClick: () -> Unit): Button {
        val parsed = Color.parseColor(colorHex)
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(parsed)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            minHeight = dp(34)
            minimumHeight = dp(34)
            minWidth = 0
            minimumWidth = 0
            background = GradientDrawable().apply {
                setColor(Color.argb(36, Color.red(parsed), Color.green(parsed), Color.blue(parsed)))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), parsed)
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
        modelBadgeView?.text = "Provider: ${state.selectedModelDisplay} (${state.activeProviderId})"
        taskProgressView?.text = state.taskStatusText
        statusDetailView?.text = state.lastMiniChatReply
        approveButtonView?.visibility = if (state.hasPendingApproval) View.VISIBLE else View.GONE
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
            runCatching { context.startService(intent) }
        }
    }
}
