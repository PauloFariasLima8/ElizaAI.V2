package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer
import java.util.Locale

private const val TAG = "ElizaAccessibilitySvc"
private const val TASK_TIMEOUT_MS = 5_500L

class ElizaAccessibilityService : AccessibilityService() {

    private sealed interface PendingTask {
        val expiresAtMs: Long

        data class ForceStopApp(
            val targetPackage: String,
            val appLabel: String,
            override val expiresAtMs: Long,
            var clickedForceStop: Boolean = false,
            var clickedConfirm: Boolean = false
        ) : PendingTask

        data class CloseAllRecents(
            override val expiresAtMs: Long,
            var clickedClearAll: Boolean = false
        ) : PendingTask
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingTask: PendingTask? = null

    private val pollRunnable = object : Runnable {
        override fun run() {
            val task = pendingTask ?: return
            if (System.currentTimeMillis() > task.expiresAtMs) {
                Log.d(TAG, "Pending close task timed out safely")
                pendingTask = null
                return
            }
            processActiveTask()
            if (pendingTask != null) {
                mainHandler.postDelayed(this, 260L)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "ElizaAccessibilityService connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearPendingTask()
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearPendingTask()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    override fun onInterrupt() {
        clearPendingTask()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && !isSystemOrSelfPackage(pkg)) {
                lastExternalPackage = pkg
                lastExternalUpdatedAtMs = System.currentTimeMillis()
            }
        }

        if (pendingTask != null) {
            processActiveTask()
        }
    }

    private fun startForceStopTask(targetPackage: String, appLabel: String) {
        clearPendingTask()
        pendingTask = PendingTask.ForceStopApp(
            targetPackage = targetPackage,
            appLabel = appLabel,
            expiresAtMs = System.currentTimeMillis() + TASK_TIMEOUT_MS
        )
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$targetPackage")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        try {
            startActivity(settingsIntent)
            mainHandler.postDelayed(pollRunnable, 300L)
        } catch (e: Exception) {
            Log.e(TAG, "Failed opening app settings for force stop", e)
            clearPendingTask()
        }
    }

    private fun startCloseAllRecentsTask() {
        clearPendingTask()
        pendingTask = PendingTask.CloseAllRecents(
            expiresAtMs = System.currentTimeMillis() + 3_500L
        )
        val openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS)
        if (!openedRecents) {
            clearPendingTask()
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        mainHandler.postDelayed(pollRunnable, 320L)
    }

    private fun processActiveTask() {
        val task = pendingTask ?: return
        if (System.currentTimeMillis() > task.expiresAtMs) {
            clearPendingTask()
            return
        }

        when (task) {
            is PendingTask.ForceStopApp -> handleForceStopStep(task)
            is PendingTask.CloseAllRecents -> handleCloseAllRecentsStep(task)
        }
    }

    private fun handleForceStopStep(task: PendingTask.ForceStopApp) {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString().orEmpty()
        if (!isSettingsWindow(pkg) && !task.clickedForceStop) {
            return
        }

        if (!task.clickedForceStop) {
            val forceStopNode = findClickableNodeByLabels(
                root = root,
                acceptedLabels = forceStopLabels,
                requireButtonClass = false
            )
            if (forceStopNode != null) {
                if (!forceStopNode.isEnabled) {
                    // Already stopped — finish cleanly without leaving user stuck in Settings
                    clearPendingTask()
                    mainHandler.postDelayed({
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }, 180L)
                } else {
                    val clicked = forceStopNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (clicked) {
                        task.clickedForceStop = true
                    }
                }
            }
            return
        }

        if (!task.clickedConfirm) {
            val confirmButton = findDialogConfirmNode(root)
            if (confirmButton != null && confirmButton.isEnabled) {
                val confirmed = confirmButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (confirmed) {
                    task.clickedConfirm = true
                    clearPendingTask()
                    mainHandler.postDelayed({
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }, 260L)
                }
            } else {
                // Some OEMs stop the app immediately on clicking "Force stop" without showing a dialog;
                // if the Force Stop button became disabled, we're already done!
                val recheck = findClickableNodeByLabels(
                    root = root,
                    acceptedLabels = forceStopLabels,
                    requireButtonClass = false
                )
                if (recheck != null && !recheck.isEnabled) {
                    clearPendingTask()
                    mainHandler.postDelayed({
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }, 180L)
                }
            }
        }
    }

    private fun handleCloseAllRecentsStep(task: PendingTask.CloseAllRecents) {
        if (task.clickedClearAll) return
        val roots = buildList {
            rootInActiveWindow?.let { add(it) }
            windows?.forEach { win -> win.root?.let { add(it) } }
        }
        for (root in roots) {
            val clearNode = findClickableNodeByLabels(
                root = root,
                acceptedLabels = clearAllRecentsLabels,
                requireButtonClass = false
            )
            if (clearNode != null && clearNode.isEnabled) {
                if (clearNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    task.clickedClearAll = true
                    clearPendingTask()
                    return
                }
            }
        }
    }

    private fun findDialogConfirmNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        // 1. Standard Android AlertDialog positive button ID
        val byId = root.findAccessibilityNodeInfosByViewId("android:id/button1")
            ?.firstOrNull { it.isClickable && it.isEnabled }
        if (byId != null) return byId

        // 2. Button class matching confirm labels
        return findClickableNodeByLabels(
            root = root,
            acceptedLabels = confirmDialogLabels,
            requireButtonClass = true
        )
    }

    private fun findClickableNodeByLabels(
        root: AccessibilityNodeInfo,
        acceptedLabels: Set<String>,
        requireButtonClass: Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val textNorm = normalizeLabel(node.text?.toString().orEmpty())
            val descNorm = normalizeLabel(node.contentDescription?.toString().orEmpty())
            val matchesLabel = (textNorm in acceptedLabels) || (descNorm in acceptedLabels)

            if (matchesLabel) {
                val clickableTarget = findNearestClickableAncestor(node)
                if (clickableTarget != null) {
                    val className = clickableTarget.className?.toString().orEmpty()
                    val isButton = className.endsWith("Button", ignoreCase = true) ||
                        clickableTarget.viewIdResourceName?.contains("button", ignoreCase = true) == true
                    if (!requireButtonClass || isButton) {
                        return clickableTarget
                    }
                }
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findNearestClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 4) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }

    private fun clearPendingTask() {
        pendingTask = null
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun isSettingsWindow(pkg: String): Boolean {
        val lower = pkg.lowercase(Locale.ROOT)
        return lower.contains("settings") ||
            lower.contains("securitycenter") ||
            lower.contains("packageinstaller")
    }

    private fun isSystemOrSelfPackage(pkg: String): Boolean {
        if (pkg == packageName) return true
        val lower = pkg.lowercase(Locale.ROOT)
        return lower == "com.android.systemui" ||
            lower.contains("settings") ||
            lower.contains("launcher") ||
            lower.contains("inputmethod") ||
            lower.contains("gboard")
    }

    companion object {
        @Volatile
        private var instance: ElizaAccessibilityService? = null

        @Volatile
        private var lastExternalPackage: String? = null

        @Volatile
        private var lastExternalUpdatedAtMs: Long = 0L

        private val ptBrLocale = Locale.forLanguageTag("pt-BR")

        private val forceStopLabels = setOf(
            "forcar parada",
            "forcar interrupcao",
            "force stop",
            "force close",
            "encerrar",
            "parar"
        )

        private val confirmDialogLabels = setOf(
            "ok",
            "forcar parada",
            "forcar interrupcao",
            "force stop",
            "confirmar",
            "encerrar",
            "sim"
        )

        private val clearAllRecentsLabels = setOf(
            "limpar tudo",
            "fechar tudo",
            "limpar aplicativos",
            "clear all",
            "close all",
            "dismiss all"
        )

        fun isServiceRunning(): Boolean = instance != null

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            return try {
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                val expected = ComponentName(context, ElizaAccessibilityService::class.java)
                val splitter = TextUtils.SimpleStringSplitter(':')
                splitter.setString(enabledServices)
                while (splitter.hasNext()) {
                    val component = ComponentName.unflattenFromString(splitter.next())
                    if (component == expected) return true
                }
                false
            } catch (_: Exception) {
                false
            }
        }

        fun openAccessibilitySettings(context: Context): Boolean {
            return try {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun requestForceStop(targetPackage: String, appLabel: String): Boolean {
            val svc = instance ?: return false
            svc.mainHandler.post {
                svc.startForceStopTask(targetPackage, appLabel)
            }
            return true
        }

        fun requestCloseAllRecents(): Boolean {
            val svc = instance ?: return false
            svc.mainHandler.post {
                svc.startCloseAllRecentsTask()
            }
            return true
        }

        fun getRecentForegroundPackage(context: Context): Pair<String, String>? {
            val pkg = lastExternalPackage ?: return null
            if (System.currentTimeMillis() - lastExternalUpdatedAtMs > 10 * 60_000L) {
                return null
            }
            val label = try {
                val pm = context.packageManager
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            }
            return pkg to label
        }

        private fun normalizeLabel(raw: String): String {
            val decomposed = Normalizer.normalize(raw.trim().lowercase(ptBrLocale), Normalizer.Form.NFD)
            return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
        }
    }
}
