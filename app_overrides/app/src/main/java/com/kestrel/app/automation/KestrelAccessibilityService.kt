package com.kestrel.app.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

class KestrelAccessibilityService : AccessibilityService() {
    companion object {
        private val active = AtomicReference<KestrelAccessibilityService?>(null)
        fun current(): KestrelAccessibilityService? = active.get()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active.set(this)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { }
    override fun onInterrupt() { }
    override fun onDestroy() {
        active.compareAndSet(this, null)
        super.onDestroy()
    }

    private fun requireOptIn() {
        check(getSharedPreferences("kestrel_automation", MODE_PRIVATE).getBoolean("enabled", false)) {
            "Kestrel automation is disabled. Enable it in Kestrel Settings and Android Accessibility settings."
        }
    }

    suspend fun readScreen(): String = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        val root = rootInActiveWindow ?: error("No active app screen is available.")
        val out = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo) {
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        walk(root)
        out.distinct().joinToString("\n").take(12000).ifBlank { "No readable text was exposed." }
    }

    suspend fun tapText(text: String): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        require(text.isNotBlank()) { "Enter visible text to find." }
        val root = rootInActiveWindow ?: error("No active app screen is available.")
        val match = root.findAccessibilityNodeInfosByText(text).orEmpty()
        val target = match.firstOrNull { it.isClickable }
            ?: match.firstOrNull()?.let { node ->
                var parent = node.parent
                var result: AccessibilityNodeInfo? = null
                while (parent != null && result == null) {
                    if (parent.isClickable) result = parent else parent = parent.parent
                }
                result
            }
        target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    suspend fun tap(x: Float, y: Float): Boolean = gesture(Path().apply { moveTo(x, y) }, 80)
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 350)

    private suspend fun gesture(path: Path, duration: Long): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        suspendCancellableCoroutine { c ->
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, duration.coerceIn(80, 2000)))
                .build()
            val accepted = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (c.isActive) c.resume(true)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (c.isActive) c.resume(false)
                }
            }, null)
            if (!accepted && c.isActive) c.resume(false)
        }
    }

    suspend fun typeText(value: String): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        require(value.length <= 4000) { "Text input is limited to 4,000 characters." }
        val root = rootInActiveWindow ?: error("No active app screen is available.")
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: error("No focused text field was found. Tap a text field first.")
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun back(): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        performGlobalAction(GLOBAL_ACTION_BACK)
    }
    suspend fun home(): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }
    suspend fun openApp(packageName: String): Boolean = withContext(Dispatchers.Main.immediate) {
        requireOptIn()
        require(packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) { "Enter a valid package name." }
        val intent: Intent = packageManager.getLaunchIntentForPackage(packageName)
            ?: error("That app is not installed or has no launch screen.")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        true
    }
}
