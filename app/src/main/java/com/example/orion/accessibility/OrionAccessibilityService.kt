package com.example.orion.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class UiNodeSnapshot(
    val index: Int,
    val className: String,
    val text: String,
    val contentDescription: String,
    val viewIdResourceName: String,
    val boundsLeft: Int,
    val boundsTop: Int,
    val boundsRight: Int,
    val boundsBottom: Int,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    val isEnabled: Boolean,
    val isPassword: Boolean
) {
    val centerX: Float get() = (boundsLeft + boundsRight) / 2f
    val centerY: Float get() = (boundsTop + boundsBottom) / 2f
    val primaryLabel: String
        get() = when {
            isPassword -> "[REDACTED_PASSWORD_FIELD]"
            text.isNotBlank() -> text
            contentDescription.isNotBlank() -> contentDescription
            viewIdResourceName.isNotBlank() -> viewIdResourceName.substringAfterLast('/')
            else -> className.substringAfterLast('.')
        }
}

data class AccessibilityRuntimeSnapshot(
    val isConnected: Boolean = false,
    val activePackageName: String = "",
    val activeWindowClass: String = "",
    val nodes: List<UiNodeSnapshot> = emptyList(),
    val visibleTextAggregate: String = "",
    val hierarchyHash: String = "0x00000000",
    val sensitiveAuthDetected: Boolean = false,
    val sensitiveAuthReason: String? = null,
    val lastEventAtMs: Long = 0L
) {
    val interactiveNodesCount: Int
        get() = nodes.count { it.isClickable || it.isEditable || it.isScrollable }
}

data class AccessibilityDispatchOutcome(
    val success: Boolean,
    val methodUsed: String,
    val summary: String
)

object OrionAccessibilityStateBus {
    private val _snapshot = MutableStateFlow(AccessibilityRuntimeSnapshot())
    val snapshot: StateFlow<AccessibilityRuntimeSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var serviceRef: OrionAccessibilityService? = null

    fun attachService(service: OrionAccessibilityService) {
        serviceRef = service
        _snapshot.value = _snapshot.value.copy(isConnected = true)
    }

    fun detachService() {
        serviceRef = null
        _snapshot.value = _snapshot.value.copy(isConnected = false)
    }

    fun publishSnapshot(snapshot: AccessibilityRuntimeSnapshot) {
        _snapshot.value = snapshot
    }

    fun getActiveService(): OrionAccessibilityService? = serviceRef

    fun isServiceEnabledInSystemSettings(context: Context): Boolean {
        if (serviceRef != null) return true
        val expected = ComponentName(context, OrionAccessibilityService::class.java).flattenToString()
        val shortName = ComponentName(context, OrionAccessibilityService::class.java).flattenToShortString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { entry ->
            entry.equals(expected, ignoreCase = true) || entry.equals(shortName, ignoreCase = true)
        }
    }
}

/**
 * Genuine Android AccessibilityService for ORION computer-use automation.
 * - Inspects active window UI hierarchy safely (memory-capped for 6GB RAM Android devices)
 * - Masks password fields so secrets are never passed to AI models
 * - Detects CAPTCHA, MFA, 2FA, and account sign-in prompts for mandatory human intervention
 * - Dispatches verified node clicks, text input, scrolling, and coordinate GestureDescription fallbacks
 */
class OrionAccessibilityService : AccessibilityService() {

    private var lastTreeCrawlMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        OrionAccessibilityStateBus.attachService(this)
        refreshHierarchySnapshot(force = true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()
        val now = System.currentTimeMillis()
        // Battery & RAM-conscious throttle (at most once every 220ms on rapid content churn)
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastTreeCrawlMs < 220L) {
            return
        }
        refreshHierarchySnapshot(
            force = true,
            fallbackPackage = pkg,
            fallbackClass = cls
        )
    }

    override fun onInterrupt() {
        // System requested interruption; keep state consistent without crashing.
    }

    override fun onDestroy() {
        OrionAccessibilityStateBus.detachService()
        super.onDestroy()
    }

    fun refreshHierarchySnapshot(
        force: Boolean = false,
        fallbackPackage: String = "",
        fallbackClass: String = ""
    ): AccessibilityRuntimeSnapshot {
        val now = System.currentTimeMillis()
        if (!force && now - lastTreeCrawlMs < 150L) {
            return OrionAccessibilityStateBus.snapshot.value
        }
        lastTreeCrawlMs = now

        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }

        if (root == null) {
            val current = OrionAccessibilityStateBus.snapshot.value
            val updated = current.copy(
                isConnected = true,
                activePackageName = fallbackPackage.ifBlank { current.activePackageName },
                activeWindowClass = fallbackClass.ifBlank { current.activeWindowClass },
                lastEventAtMs = now
            )
            OrionAccessibilityStateBus.publishSnapshot(updated)
            return updated
        }

        val collected = mutableListOf<UiNodeSnapshot>()
        val textParts = mutableListOf<String>()
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_TREE_DEPTH || collected.size >= MAX_COLLECTED_NODES) return
            if (!node.isVisibleToUser) return

            node.getBoundsInScreen(rect)
            val isPassword = node.isPassword
            val rawText = if (isPassword) "[REDACTED_PASSWORD_FIELD]" else node.text?.toString()?.trim().orEmpty()
            val rawDesc = if (isPassword) "" else node.contentDescription?.toString()?.trim().orEmpty()
            val resId = node.viewIdResourceName?.trim().orEmpty()
            val clsName = node.className?.toString().orEmpty()

            val meaningful = rawText.isNotEmpty() || rawDesc.isNotEmpty() ||
                node.isClickable || node.isEditable || node.isScrollable

            if (meaningful && rect.width() > 0 && rect.height() > 0) {
                @Suppress("DEPRECATION")
                val nodeChecked = node.isChecked
                collected.add(
                    UiNodeSnapshot(
                        index = collected.size,
                        className = clsName,
                        text = rawText.take(240),
                        contentDescription = rawDesc.take(200),
                        viewIdResourceName = resId,
                        boundsLeft = rect.left,
                        boundsTop = rect.top,
                        boundsRight = rect.right,
                        boundsBottom = rect.bottom,
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        isCheckable = node.isCheckable,
                        isChecked = nodeChecked,
                        isEnabled = node.isEnabled,
                        isPassword = isPassword
                    )
                )
                if (!isPassword) {
                    if (rawText.isNotBlank()) textParts.add(rawText.take(240))
                    else if (rawDesc.isNotBlank()) textParts.add(rawDesc.take(200))
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (collected.size >= MAX_COLLECTED_NODES) break
                val child = node.getChild(i) ?: continue
                traverse(child, depth + 1)
            }
        }

        val pkgName = root.packageName?.toString()?.ifBlank { fallbackPackage } ?: fallbackPackage
        traverse(root, 0)

        val aggregate = textParts.distinct().joinToString("\n").take(6000)
        val authGateReason = detectSensitiveAuthOrCaptcha(pkgName, aggregate, collected)
        val hash = "0x" + Integer.toHexString((pkgName + "|" + aggregate + "|" + collected.size).hashCode()).uppercase()

        val snapshot = AccessibilityRuntimeSnapshot(
            isConnected = true,
            activePackageName = pkgName,
            activeWindowClass = fallbackClass.ifBlank { root.className?.toString().orEmpty() },
            nodes = collected,
            visibleTextAggregate = aggregate,
            hierarchyHash = hash,
            sensitiveAuthDetected = authGateReason != null,
            sensitiveAuthReason = authGateReason,
            lastEventAtMs = now
        )
        OrionAccessibilityStateBus.publishSnapshot(snapshot)
        return snapshot
    }

    private fun detectSensitiveAuthOrCaptcha(
        packageName: String,
        aggregateText: String,
        nodes: List<UiNodeSnapshot>
    ): String? {
        val lower = aggregateText.lowercase()
        val hasPasswordField = nodes.any { it.isPassword }
        return when {
            lower.contains("i'm not a robot") || lower.contains("recaptcha") ||
                lower.contains("captcha") || lower.contains("verify you are human") ->
                "CAPTCHA challenge detected on screen — manual human verification required."
            lower.contains("2-step verification") || lower.contains("two-factor") ||
                lower.contains("enter verification code") || lower.contains("authenticator app") ||
                lower.contains("verify it's you") ->
                "MFA / 2-Step Verification challenge detected — pausing for user intervention."
            lower.contains("wants to access your google account") ||
                lower.contains("allow google colab to access") ||
                lower.contains("permit this notebook to access your google drive") ->
                "Google Account / Drive OAuth authorization dialog detected — user approval required."
            hasPasswordField || packageName.contains("com.google.android.gms.auth") ->
                "Protected sign-in or password screen detected — ORION will never read or submit credentials automatically."
            else -> null
        }
    }

    fun clickNodeByTextOrId(
        queryText: String,
        resourceIdHint: String? = null
    ): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_NODE_CLICK",
            summary = "No active window root available for node click."
        )

        val targetNode = findMatchingNode(root, queryText, resourceIdHint)
        if (targetNode != null) {
            var clickable: AccessibilityNodeInfo? = targetNode
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return AccessibilityDispatchOutcome(
                    success = true,
                    methodUsed = "ACCESSIBILITY_NODE_CLICK",
                    summary = "Clicked accessibility node matching '$queryText'."
                )
            }
            // Fallback to center bounds gesture tap if node is visible but doesn't expose ACTION_CLICK
            val bounds = Rect()
            targetNode.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                val dispatched = dispatchTapGestureSync(bounds.exactCenterX(), bounds.exactCenterY())
                return AccessibilityDispatchOutcome(
                    success = dispatched,
                    methodUsed = "GESTURE_COORDINATE_FALLBACK",
                    summary = if (dispatched) {
                        "Node '$queryText' lacked ACTION_CLICK; dispatched fallback tap at (${bounds.centerX()}, ${bounds.centerY()})."
                    } else {
                        "Failed to dispatch coordinate fallback tap for '$queryText'."
                    }
                )
            }
        }

        return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_NODE_CLICK",
            summary = "No visible UI element matched '$queryText' in current window."
        )
    }

    fun inputTextInEditableNode(
        targetHint: String?,
        textToEnter: String
    ): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_SET_TEXT",
            summary = "No active window root available for text input."
        )

        val editable = findEditableNode(root, targetHint)
            ?: return AccessibilityDispatchOutcome(
                success = false,
                methodUsed = "ACCESSIBILITY_SET_TEXT",
                summary = "No editable input field found matching '${targetHint ?: "focused"}'."
            )

        if (editable.isPassword) {
            return AccessibilityDispatchOutcome(
                success = false,
                methodUsed = "SECURITY_BLOCK",
                summary = "Blocked automated text injection into a password field for security."
            )
        }

        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToEnter)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return AccessibilityDispatchOutcome(
            success = ok,
            methodUsed = "ACCESSIBILITY_SET_TEXT",
            summary = if (ok) {
                "Entered ${textToEnter.length} characters into editable field."
            } else {
                "Android rejected ACTION_SET_TEXT on target field (may be a WebView/Canvas editor requiring clipboard paste)."
            }
        )
    }

    fun scrollActiveScreen(forward: Boolean): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_SCROLL",
            summary = "No active window root available for scrolling."
        )

        val scrollable = findFirstScrollableNode(root)
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        if (scrollable != null && scrollable.performAction(action)) {
            return AccessibilityDispatchOutcome(
                success = true,
                methodUsed = "ACCESSIBILITY_SCROLL",
                summary = "Scrolled ${if (forward) "down/forward" else "up/backward"} via AccessibilityNodeInfo."
            )
        }

        // Gesture swipe fallback
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val startY = if (forward) dm.heightPixels * 0.72f else dm.heightPixels * 0.30f
        val endY = if (forward) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f
        val swiped = dispatchSwipeGestureSync(cx, startY, cx, endY, 340L)
        return AccessibilityDispatchOutcome(
            success = swiped,
            methodUsed = "GESTURE_SWIPE_FALLBACK",
            summary = if (swiped) {
                "Dispatched fallback ${if (forward) "downward" else "upward"} swipe gesture."
            } else {
                "Failed to scroll active screen."
            }
        )
    }

    fun longPressNodeByTextOrId(
        queryText: String,
        resourceIdHint: String? = null
    ): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_LONG_CLICK",
            summary = "No active window root available for long press."
        )
        val targetNode = findMatchingNode(root, queryText, resourceIdHint)
        if (targetNode != null) {
            var longClickable: AccessibilityNodeInfo? = targetNode
            while (longClickable != null && !longClickable.isLongClickable) {
                longClickable = longClickable.parent
            }
            if (longClickable != null && longClickable.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return AccessibilityDispatchOutcome(
                    success = true,
                    methodUsed = "ACCESSIBILITY_LONG_CLICK",
                    summary = "Long-pressed accessibility node matching '$queryText'."
                )
            }
            val bounds = Rect()
            targetNode.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, 620L))
                    .build()
                val ok = dispatchGesture(gesture, null, null)
                return AccessibilityDispatchOutcome(
                    success = ok,
                    methodUsed = "GESTURE_LONG_PRESS_FALLBACK",
                    summary = if (ok) {
                        "Dispatched 620ms long-press gesture on '$queryText'."
                    } else {
                        "Failed to dispatch long-press gesture on '$queryText'."
                    }
                )
            }
        }
        return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_LONG_CLICK",
            summary = "No visible UI element matched '$queryText' for long press."
        )
    }

    fun selectAllTextInEditableNode(targetHint: String?): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_SET_SELECTION",
            summary = "No active window root available for text selection."
        )
        val editable = findEditableNode(root, targetHint) ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_SET_SELECTION",
            summary = "No editable node found to select text."
        )
        if (editable.isPassword) {
            return AccessibilityDispatchOutcome(
                success = false,
                methodUsed = "SECURITY_BLOCK",
                summary = "Blocked text selection inside password field."
            )
        }
        val len = editable.text?.length ?: 0
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
        return AccessibilityDispatchOutcome(
            success = ok,
            methodUsed = "ACCESSIBILITY_SET_SELECTION",
            summary = if (ok) "Selected $len characters in active editable field." else "Field did not accept ACTION_SET_SELECTION."
        )
    }

    fun pasteIntoEditableNode(targetHint: String?): AccessibilityDispatchOutcome {
        val root = rootInActiveWindow ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_PASTE",
            summary = "No active window root available for paste."
        )
        val editable = findEditableNode(root, targetHint) ?: return AccessibilityDispatchOutcome(
            success = false,
            methodUsed = "ACCESSIBILITY_PASTE",
            summary = "No editable node found for paste."
        )
        if (editable.isPassword) {
            return AccessibilityDispatchOutcome(
                success = false,
                methodUsed = "SECURITY_BLOCK",
                summary = "Blocked paste into password field."
            )
        }
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        return AccessibilityDispatchOutcome(
            success = ok,
            methodUsed = "ACCESSIBILITY_PASTE",
            summary = if (ok) "Pasted clipboard payload into active editable node." else "Field rejected ACTION_PASTE."
        )
    }

    fun dispatchDirectionalSwipe(direction: String): AccessibilityDispatchOutcome {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (sx, sy, ex, ey) = when (direction.lowercase().trim()) {
            "left" -> listOf(w * 0.80f, h * 0.50f, w * 0.20f, h * 0.50f)
            "right" -> listOf(w * 0.20f, h * 0.50f, w * 0.80f, h * 0.50f)
            "down" -> listOf(w * 0.50f, h * 0.30f, w * 0.50f, h * 0.75f)
            else -> listOf(w * 0.50f, h * 0.72f, w * 0.50f, h * 0.28f) // up
        }
        val ok = dispatchSwipeGestureSync(sx, sy, ex, ey, 360L)
        return AccessibilityDispatchOutcome(
            success = ok,
            methodUsed = "GESTURE_SWIPE",
            summary = if (ok) "Swiped ${direction.ifBlank { "up" }} across screen." else "Swipe gesture cancelled."
        )
    }

    suspend fun dispatchTapGesture(x: Float, y: Float): AccessibilityDispatchOutcome {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val completed = suspendCancellableCoroutine { cont ->
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!accepted && cont.isActive) cont.resume(false)
        }
        return AccessibilityDispatchOutcome(
            success = completed,
            methodUsed = "GESTURE_COORDINATE_TAP",
            summary = if (completed) {
                "Tapped screen coordinates (${x.toInt()}, ${y.toInt()})."
            } else {
                "Coordinate tap at (${x.toInt()}, ${y.toInt()}) was cancelled or rejected."
            }
        )
    }

    private fun dispatchTapGestureSync(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 65L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipeGestureSync(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 1200L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun executeGlobalNavigation(globalAction: Int, label: String): AccessibilityDispatchOutcome {
        val ok = performGlobalAction(globalAction)
        return AccessibilityDispatchOutcome(
            success = ok,
            methodUsed = "GLOBAL_ACTION",
            summary = if (ok) "Executed Android global action: $label." else "Global action '$label' failed."
        )
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        queryText: String,
        resourceIdHint: String?
    ): AccessibilityNodeInfo? {
        if (!resourceIdHint.isNullOrBlank()) {
            val byId = root.findAccessibilityNodeInfosByViewId(resourceIdHint)
            val match = byId?.firstOrNull { it.isVisibleToUser && it.isEnabled }
            if (match != null) return match
        }
        if (queryText.isNotBlank()) {
            val byText = root.findAccessibilityNodeInfosByText(queryText)
            val exact = byText?.firstOrNull {
                it.isVisibleToUser &&
                    (it.text?.toString().equals(queryText, ignoreCase = true) ||
                        it.contentDescription?.toString().equals(queryText, ignoreCase = true))
            }
            if (exact != null) return exact
            val partial = byText?.firstOrNull { it.isVisibleToUser }
            if (partial != null) return partial
        }
        // Fallback BFS across contentDescription
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_COLLECTED_NODES) {
            val current = queue.removeFirst()
            visited++
            val desc = current.contentDescription?.toString().orEmpty()
            val txt = current.text?.toString().orEmpty()
            val res = current.viewIdResourceName.orEmpty()
            if (current.isVisibleToUser && queryText.isNotBlank() && (
                    desc.contains(queryText, ignoreCase = true) ||
                        txt.contains(queryText, ignoreCase = true) ||
                        res.contains(queryText, ignoreCase = true)
                    )
            ) {
                return current
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findEditableNode(
        root: AccessibilityNodeInfo,
        targetHint: String?
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var firstEditable: AccessibilityNodeInfo? = null
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_COLLECTED_NODES) {
            val current = queue.removeFirst()
            visited++
            if (current.isVisibleToUser && current.isEditable && current.isEnabled) {
                if (firstEditable == null) firstEditable = current
                if (current.isFocused && targetHint.isNullOrBlank()) return current
                if (!targetHint.isNullOrBlank()) {
                    val hint = current.hintText?.toString().orEmpty()
                    val desc = current.contentDescription?.toString().orEmpty()
                    val res = current.viewIdResourceName.orEmpty()
                    if (hint.contains(targetHint, ignoreCase = true) ||
                        desc.contains(targetHint, ignoreCase = true) ||
                        res.contains(targetHint, ignoreCase = true)
                    ) {
                        return current
                    }
                }
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return firstEditable
    }

    private fun findFirstScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_COLLECTED_NODES) {
            val current = queue.removeFirst()
            visited++
            if (current.isVisibleToUser && current.isScrollable) return current
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    companion object {
        private const val MAX_TREE_DEPTH = 18
        private const val MAX_COLLECTED_NODES = 160
    }
}
