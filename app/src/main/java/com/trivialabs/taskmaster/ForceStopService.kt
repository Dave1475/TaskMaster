package com.trivialabs.taskmaster

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional helper. Android gives no API to force-stop another app, so for apps the user picks
 * this service opens the system "App info" page and taps "Force stop" + "OK" for them.
 */
class ForceStopService : AccessibilityService() {

    private enum class Stage { IDLE, WAIT_INFO, WAIT_CONFIRM }

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()
    private var stage = Stage.IDLE
    private var disabledHits = 0
    private val timeout = Runnable { advance() }

    override fun onServiceConnected() { instance = this }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    private fun enqueueInternal(pkgs: List<String>) {
        pkgs.forEach { if (it !in queue) queue.addLast(it) }
        if (stage == Stage.IDLE) next()
    }

    private fun next() {
        val pkg = queue.removeFirstOrNull()
        if (pkg == null) { finish(); return }
        stage = Stage.WAIT_INFO
        disabledHits = 0
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 7_000)
    }

    private fun advance() {
        handler.removeCallbacks(timeout)
        stage = Stage.IDLE
        handler.postDelayed({ next() }, 450)
    }

    private fun finish() {
        handler.removeCallbacks(timeout)
        stage = Stage.IDLE
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (stage == Stage.IDLE) return
        val root = rootInActiveWindow ?: return
        when (stage) {
            Stage.WAIT_INFO -> {
                val btn = findForceStop(root) ?: return
                if (btn.isEnabled) {
                    if (click(btn)) { stage = Stage.WAIT_CONFIRM }
                } else if (++disabledHits >= 4) {
                    advance() // already stopped
                }
            }
            Stage.WAIT_CONFIRM -> {
                val ok = findConfirm(root) ?: return
                if (click(ok)) advance()
            }
            Stage.IDLE -> Unit
        }
    }

    private fun findForceStop(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("com.android.settings:id/right_button")
            ?.firstOrNull { matches(it.text, FORCE_STOP_LABELS) }?.let { return it }
        for (label in FORCE_STOP_LABELS) {
            root.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { matches(it.text, FORCE_STOP_LABELS) }?.let { return it }
        }
        return null
    }

    private fun findConfirm(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("android:id/button1")?.firstOrNull()?.let { return it }
        for (label in CONFIRM_LABELS) {
            root.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { matches(it.text, CONFIRM_LABELS) }?.let { return it }
        }
        return null
    }

    private fun matches(text: CharSequence?, labels: List<String>) =
        text != null && labels.any { it.equals(text.toString().trim(), ignoreCase = true) }

    private fun click(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent
        }
        return false
    }

    companion object {
        @Volatile private var instance: ForceStopService? = null

        private val FORCE_STOP_LABELS = listOf(
            "Force stop", "Force Stop", "Forzar detención", "Forcer l'arrêt", "Beenden erzwingen",
            "Forçar parada", "Forza arresto", "强行停止", "強制停止", "강제 종료",
        )
        private val CONFIRM_LABELS = listOf(
            "OK", "Force stop", "Yes", "Aceptar", "Sí", "Oui", "Ja", "确定", "OK",
        )

        fun isEnabled(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val cn = ComponentName(ctx, ForceStopService::class.java)
            return enabled.split(':').any {
                it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
            }
        }

        /** Returns false if the helper isn't running (user hasn't enabled it). */
        fun enqueue(pkgs: List<String>): Boolean {
            val s = instance ?: return false
            s.handler.post { s.enqueueInternal(pkgs) }
            return true
        }
    }
}
