package com.phonecleaner.ai.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.shizuku.ShellHub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * Lets the app see and operate the screen on this phone. Android only starts it
 * after the user has switched it on. It does nothing by itself: it acts only
 * while a task the user started is running, and reads the pairing box only
 * while the user is connecting.
 */
class PhoneControlService : AccessibilityService(), PhoneControl {
    private var lastEventAt = 0L
    private var lastPairScan = 0L
    private var observedPkg = ""
    lateinit var overlay: ControlOverlay
        private set

    override fun onServiceConnected() {
        overlay = ControlOverlay(this)
        instance = this
        _connected.value = true
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        gone()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        if (instance !== this) return
        overlay.hideAll()
        instance = null
        _connected.value = false
        AgentRunner.stop()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        lastEventAt = SystemClock.uptimeMillis()
        if (AdbManager.autoPair && lastEventAt - lastPairScan > 400) {
            lastPairScan = lastEventAt
            runCatching { readPairingBox() }
        }
    }

    /** While connecting: picks up the code and port the phone shows in its own Settings app. */
    private fun readPairingBox() {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg != "com.android.settings" && !pkg.startsWith("com.miui.") && !pkg.startsWith("com.xiaomi.")) return
        val texts = ArrayList<String>()
        fun collect(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || texts.size > 200) return
            n.text?.toString()?.let { texts += it }
            for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, depth + 1) }
        }
        collect(root, 0)
        AdbManager.onPairingInfo(PairingDialog.parse(texts))
    }

    // ---- Reading the screen ----

    private fun convert(n: AccessibilityNodeInfo, depth: Int, budget: IntArray): RawNode {
        val r = Rect().also { n.getBoundsInScreen(it) }
        val children = ArrayList<RawNode>()
        if (depth < 60) for (i in 0 until n.childCount) {
            if (budget[0]-- <= 0) break
            val c = n.getChild(i) ?: continue
            if (c.isVisibleToUser) children += convert(c, depth + 1, budget)
        }
        @Suppress("DEPRECATION")
        return RawNode(
            text = n.text?.toString(), desc = n.contentDescription?.toString(), cls = n.className?.toString().orEmpty(),
            viewId = n.viewIdResourceName, box = Box(r.left, r.top, r.right, r.bottom),
            clickable = n.isClickable, longClickable = n.isLongClickable, checkable = n.isCheckable, checked = n.isChecked,
            editable = n.isEditable, scrollable = n.isScrollable, password = n.isPassword, enabled = n.isEnabled,
            selected = n.isSelected, children = children, handle = n,
        )
    }

    private fun screenSize(): Pair<Int, Int> {
        val b = getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        return b.width() to b.height()
    }

    private fun relevantWindows(): List<AccessibilityWindowInfo> {
        val (_, height) = screenSize()
        val all = windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION || (
                it.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                    Rect().also { r -> it.getBoundsInScreen(r) }.height() > height / 4
                )
        }
        val active = all.firstOrNull { it.isActive } ?: all.maxByOrNull { it.layer } ?: return emptyList()
        // The active window first, then anything on top of it (menus, dialogs).
        return listOf(active) + all.filter { it !== active && it.layer > active.layer }.sortedByDescending { it.layer }
    }

    override suspend fun observe(): ScreenState = withContext(Dispatchers.Main) {
        val (w, h) = screenSize()
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(PowerManager::class.java).isInteractive
        val budget = intArrayOf(2500)
        val raw = relevantWindows().mapNotNull { win ->
            val root = win.root ?: return@mapNotNull null
            RawWindow(root.packageName?.toString().orEmpty(), win.title?.toString(), convert(root, 0, budget))
        }.ifEmpty {
            rootInActiveWindow?.let { listOf(RawWindow(it.packageName?.toString().orEmpty(), null, convert(it, 0, budget))) }.orEmpty()
        }
        ScreenReader.read(raw, w, h, locked).also { observedPkg = it.pkg }
    }

    override suspend fun screenshot(): Shot? {
        // Split screen or picture-in-picture could show a private app next to the active one.
        val hidden = withContext(Dispatchers.Main) {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && Guard.hidden(it.root?.packageName?.toString().orEmpty()) }
        }
        if (hidden) return null
        overlay.visible(false)
        delay(120)
        try {
            repeat(3) {
                val result = CompletableDeferred<Bitmap?>()
                var tooSoon = false
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(s: ScreenshotResult) {
                        val bmp = runCatching {
                            s.hardwareBuffer.use { b -> Bitmap.wrapHardwareBuffer(b, s.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }
                        }.getOrNull()
                        result.complete(bmp)
                    }

                    override fun onFailure(errorCode: Int) {
                        tooSoon = errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
                        result.complete(null)
                    }
                })
                val bmp = withTimeoutOrNull(5000) { result.await() }
                if (bmp != null) return withContext(Dispatchers.Default) { shrink(bmp) }
                if (!tooSoon) return null
                delay(1100)
            }
            return null
        } finally {
            overlay.visible(true)
        }
    }

    /** Small enough that Claude receives it at exactly this size, so coordinates match. */
    private fun shrink(bmp: Bitmap): Shot {
        val scale = minOf(1.0, 720.0 / bmp.width, 1680.0 / bmp.height)
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val small = if (scale < 1.0) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Shot(out.toByteArray(), w, h)
    }

    // ---- Acting ----

    /** The live node, if it still shows what Claude (and the safety rules) saw. */
    private fun live(e: UiElement): AccessibilityNodeInfo? {
        val n = e.handle as? AccessibilityNodeInfo ?: return null
        val text = n.text?.toString()
        val desc = n.contentDescription?.toString()
        if (!n.refresh() || !n.isVisibleToUser) return null
        if (n.packageName?.toString() != e.pkg) return null
        if (n.text?.toString() != text || n.contentDescription?.toString() != desc) return null
        // Rows are recycled while scrolling: make sure the label is still the one that was judged.
        val now = ScreenReader.read(listOf(RawWindow(e.pkg, null, convert(n, 0, intArrayOf(300)))), Int.MAX_VALUE, Int.MAX_VALUE)
        val label = now.elements.firstOrNull()?.label.orEmpty()
        if (label == e.label) return n
        // An unlabelled switch was judged by the text of its row, so that row must still say the same.
        if (label.isNotEmpty()) return null
        var p = n.parent
        repeat(4) {
            val row = p ?: return null
            val texts = ArrayList<String>()
            fun all(x: RawNode) {
                listOfNotNull(x.text, x.desc).map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.forEach { texts += it }
                x.children.forEach { all(it) }
            }
            all(convert(row, 0, intArrayOf(300)))
            if (texts.isNotEmpty()) return if (texts.all { t -> e.label.contains(t.take(60)) }) n else null
            p = row.parent
        }
        return null
    }

    override suspend fun click(e: UiElement, long: Boolean): Boolean {
        val n = withContext(Dispatchers.Main) { live(e) } ?: return false
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (withContext(Dispatchers.Main) { n.performAction(action) }) return true
        val r = Rect().also { n.getBoundsInScreen(it) }
        return stroke(r.centerX(), r.centerY(), r.centerX(), r.centerY(), if (long) 700 else 60)
    }

    override suspend fun tap(x: Int, y: Int): Boolean {
        // Something else may have come to the front since Claude looked.
        val pkg = withContext(Dispatchers.Main) { rootInActiveWindow?.packageName?.toString().orEmpty() }
        if (pkg != observedPkg || Guard.hidden(pkg)) return false
        return stroke(x, y, x, y, 60)
    }

    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int): Boolean = stroke(x1, y1, x2, y2, 350)

    private suspend fun stroke(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        overlay.touchable(false)
        delay(40)
        try {
            val path = Path().apply {
                moveTo(x1.toFloat().coerceAtLeast(0f), y1.toFloat().coerceAtLeast(0f))
                if (x1 != x2 || y1 != y2) lineTo(x2.toFloat().coerceAtLeast(0f), y2.toFloat().coerceAtLeast(0f))
            }
            val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
            val done = CompletableDeferred<Boolean>()
            val sent = withContext(Dispatchers.Main) {
                dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { done.complete(true) }
                    override fun onCancelled(g: GestureDescription?) { done.complete(false) }
                }, null)
            }
            return sent && (withTimeoutOrNull(ms + 3000) { done.await() } ?: false)
        } finally {
            overlay.touchable(true)
        }
    }

    override suspend fun type(e: UiElement, text: String, submit: Boolean): Boolean = withContext(Dispatchers.Main) {
        val n = e.handle as? AccessibilityNodeInfo ?: return@withContext false
        if (!n.refresh() || n.isPassword || n.packageName?.toString() != e.pkg) return@withContext false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok && submit) {
            delay(200)
            n.refresh()
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        ok
    }

    override suspend fun press(key: String): Boolean = performGlobalAction(
        when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false
        }
    )

    private suspend fun frontPackage() = withContext(Dispatchers.Main) { rootInActiveWindow?.packageName?.toString().orEmpty() }

    /**
     * Starts an activity and checks that something came to the front. HyperOS can
     * silently block starts from the background; then the shell is used if connected.
     */
    private suspend fun launch(intent: Intent, shellCommand: String, expected: String?): Boolean {
        val before = frontPackage()
        val started = runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        suspend fun arrived(): Boolean {
            repeat(12) {
                delay(200)
                val now = frontPackage()
                if (now.isNotEmpty() && (if (expected != null) now == expected else now != before)) return true
            }
            return false
        }
        if (started && arrived()) return true
        if (ShellHub.isReady()) {
            if (runCatching { ShellHub.exec(shellCommand).ok }.getOrDefault(false) && arrived()) return true
        }
        // Same app as before, another page: nothing to compare with, so trust the start.
        return started && expected == null && before == frontPackage() && before == "com.android.settings"
    }

    override suspend fun openApp(pkg: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return launch(intent, "monkey -p $pkg -c android.intent.category.LAUNCHER 1", pkg)
    }

    override suspend fun openSettings(page: String, pkg: String?): Boolean {
        val action = SettingsPages.actions[page] ?: return false
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        var shell = "am start -f 0x10008000 -a $action"
        if (page == "app_details") {
            intent.data = Uri.parse("package:$pkg")
            shell += " -d package:$pkg"
        }
        if (page == "app_notifications") {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            shell += " --es android.provider.extra.APP_PACKAGE $pkg"
        }
        if (packageManager.resolveActivity(intent, 0) == null) return false
        return launch(intent, shell, null)
    }

    override suspend fun findApps(query: String): List<InstalledApp> = withContext(Dispatchers.Default) {
        val q = query.trim().lowercase()
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(packageManager).toString()) }
            .distinctBy { it.pkg }
            .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q) }
            .sortedBy { it.label.lowercase() }
    }

    override suspend fun settle() {
        val start = SystemClock.uptimeMillis()
        delay(350)
        while (SystemClock.uptimeMillis() - start < 4000 && SystemClock.uptimeMillis() - lastEventAt < 450) delay(100)
    }

    /** Brings this app back when a task is finished. */
    fun returnToApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { i ->
            runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
        }
    }

    companion object {
        @Volatile var instance: PhoneControlService? = null
            private set
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
        const val COMPONENT = "com.phonecleaner.ai/com.phonecleaner.ai.control.PhoneControlService"
    }
}
