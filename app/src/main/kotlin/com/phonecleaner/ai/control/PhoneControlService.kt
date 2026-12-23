package com.phonecleaner.ai.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
    @Volatile private var lastEventAt = 0L
    @Volatile private var observedPkg = ""
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var overlay: ControlOverlay
        private set

    override fun onServiceConnected() {
        overlay = ControlOverlay(this)
        instance = this
        _connected.value = true
        // Only while the user is connecting: look for the pairing box once a second.
        scope.launch {
            AdbManager.autoPairing.collectLatest { on ->
                while (on) {
                    runCatching { readPairingBox() }
                    delay(1000)
                }
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        gone()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        gone()
        scope.cancel()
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
            if (budget[0]-- <= 0 || SystemClock.uptimeMillis() > readUntil) break
            val c = n.getChild(i) ?: continue
            if (c.isVisibleToUser) children += convert(c, depth + 1, budget)
        }
        @Suppress("DEPRECATION")
        return RawNode(
            text = if (n.isShowingHintText) null else n.text?.toString(), desc = n.contentDescription?.toString(), cls = n.className?.toString().orEmpty(),
            viewId = n.viewIdResourceName, box = Box(r.left, r.top, r.right, r.bottom),
            clickable = n.isClickable, longClickable = n.isLongClickable, checkable = n.isCheckable, checked = n.isChecked,
            editable = n.isEditable, scrollable = n.isScrollable, password = n.isPassword, enabled = n.isEnabled,
            selected = n.isSelected, pkg = n.packageName?.toString(), hint = n.hintText?.toString(), children = children, handle = n,
        )
    }

    /** A busy app can answer slowly; reading the screen gives up at this time. */
    @Volatile private var readUntil = Long.MAX_VALUE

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

    override suspend fun observe(): ScreenState = withContext(Dispatchers.IO) {
        readUntil = SystemClock.uptimeMillis() + 8000
        val (w, h) = screenSize()
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(PowerManager::class.java).isInteractive
        val budget = intArrayOf(2500)
        val raw = relevantWindows().mapNotNull { win ->
            val root = win.root ?: return@mapNotNull null
            val pkg = root.packageName?.toString().orEmpty()
            RawWindow(
                pkg, win.title?.toString(), convert(root, 0, budget),
                shade = win.type == AccessibilityWindowInfo.TYPE_SYSTEM && pkg == "com.android.systemui",
            )
        }.ifEmpty {
            rootInActiveWindow?.let { listOf(RawWindow(it.packageName?.toString().orEmpty(), null, convert(it, 0, budget))) }.orEmpty()
        }
        ScreenReader.read(raw, w, h, locked).also { observedPkg = it.pkg }
    }

    /** The active window's id if nothing private (or unknown) is anywhere on the screen, else null. */
    private fun publicWindow(): Int? {
        var active: Int? = null
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION && w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            val height = Rect().also { w.getBoundsInScreen(it) }.height()
            if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && height <= screenSize().second / 4) continue
            val pkg = w.root?.packageName?.toString()
            if (pkg.isNullOrEmpty() || Guard.hidden(pkg) || Guard.secretPage(w.title?.toString())) return null
            if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && pkg == "com.android.systemui") return null
            if (w.isActive) active = w.id
        }
        return active
    }

    override suspend fun screenshot(): Shot? {
        val window = withContext(Dispatchers.IO) { publicWindow() } ?: return null
        val bounds = withContext(Dispatchers.IO) { windows.firstOrNull { it.id == window }?.let { w -> Rect().also { w.getBoundsInScreen(it) } } } ?: return null
        overlay.visible(false)
        delay(120)
        try {
            repeat(3) {
                val result = CompletableDeferred<Bitmap?>()
                var tooSoon = false
                val callback = object : TakeScreenshotCallback {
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
                }
                // From Android 14 only the app's own window is captured: no status bar, notifications or other apps.
                if (Build.VERSION.SDK_INT >= 34) takeScreenshotOfWindow(window, mainExecutor, callback)
                else takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
                val bmp = withTimeoutOrNull(5000) { result.await() }
                if (bmp != null) {
                    // Something may have come up while the picture was taken: then throw it away.
                    if (withContext(Dispatchers.IO) { publicWindow() } != window) return null
                    return withContext(Dispatchers.Default) {
                        if (Build.VERSION.SDK_INT >= 34) shrink(bmp, bounds.left, bounds.top) else shrink(bmp, 0, 0)
                    }
                }
                if (!tooSoon) return null
                delay(1100)
            }
            return null
        } finally {
            overlay.visible(true)
        }
    }

    /** Small enough that Claude receives it at exactly this size, so coordinates match. */
    private fun shrink(bmp: Bitmap, left: Int, top: Int): Shot {
        val scale = minOf(1.0, 720.0 / bmp.width, 1680.0 / bmp.height)
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val small = if (scale < 1.0) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Shot(out.toByteArray(), w, h, bmp.width.toDouble() / w, left, top)
    }

    // ---- Acting ----

    /** The live node, if it still shows what Claude (and the safety rules) saw. */
    private fun live(e: UiElement): AccessibilityNodeInfo? {
        readUntil = SystemClock.uptimeMillis() + 5000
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
        val n = withContext(Dispatchers.IO) { live(e) } ?: return false
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (withContext(Dispatchers.IO) { n.performAction(action) }) return true
        // Not clickable by itself: press on it, but only if nothing lies on top.
        val r = Rect().also { n.getBoundsInScreen(it) }
        val now = observe()
        if (now.at(r.centerX(), r.centerY())?.label != e.label) return false
        return stroke(r.centerX(), r.centerY(), r.centerX(), r.centerY(), if (long) 700 else 60)
    }

    override suspend fun tap(x: Int, y: Int): Boolean {
        // Something else may have come to the front since Claude looked.
        val pkg = frontPackage()
        if (pkg != observedPkg || Guard.hidden(pkg)) return false
        return stroke(x, y, x, y, 60)
    }

    override suspend fun scroll(area: UiElement?, direction: String): Boolean {
        val screen = observe()
        if (Guard.hidden(screen.pkg)) return false
        val target = if (area != null) screen.elements.filter { it.scrollable }.firstOrNull { it.box == area.box && it.pkg == area.pkg }
        else screen.elements.filter { it.scrollable }.maxByOrNull { it.box.area }
        val node = target?.handle as? AccessibilityNodeInfo
        if (node != null) {
            val exact = when (direction) {
                "down" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
                "up" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
                "left" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
                else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            }
            val plain = if (direction == "down" || direction == "right") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (withContext(Dispatchers.IO) { node.performAction(exact.id) || node.performAction(plain) }) return true
        }
        // Sideways swipes can archive mail or slide a "power off" control, so only up and down are done by gesture.
        if (direction != "down" && direction != "up") return false
        val box = target?.box ?: Box(0, screen.height / 5, screen.width, screen.height * 4 / 5)
        val dy = (box.bottom - box.top) * 3 / 10 * if (direction == "down") 1 else -1
        return stroke(box.centerX, box.centerY + dy, box.centerX, box.centerY - dy, 350)
    }

    private suspend fun stroke(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        // Keep the bar, and above all its stop button, away from Claude's own finger.
        overlay.makeRoom(minOf(y1, y2), screenSize().second)
        overlay.touchable(false)
        delay(150)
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

    override suspend fun type(e: UiElement, text: String, submit: Boolean): Boolean = withContext(Dispatchers.IO) {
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
            else -> return false
        }
    )

    private suspend fun frontPackage() = withContext(Dispatchers.IO) { rootInActiveWindow?.packageName?.toString().orEmpty() }

    /** App, window and title of what is in front, to tell whether another page has opened. */
    private suspend fun front(): Triple<String, Int, String> = withContext(Dispatchers.IO) {
        val root = rootInActiveWindow
        val id = root?.windowId ?: -1
        Triple(root?.packageName?.toString().orEmpty(), id, windows.firstOrNull { it.id == id }?.title?.toString().orEmpty())
    }

    /**
     * Starts an activity and checks that something came to the front. HyperOS can
     * silently block starts from the background; then the shell is used if connected.
     */
    private suspend fun launch(intent: Intent, shellCommand: String, expected: String?): Boolean {
        val before = front()
        if (expected != null && before.first == expected) return true
        val started = runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        suspend fun arrived(): Boolean {
            repeat(14) {
                delay(200)
                val now = front()
                if (now.first.isNotEmpty() && (if (expected != null) now.first == expected else now != before)) return true
            }
            return false
        }
        if (started && arrived()) return true
        return ShellHub.isReady() && runCatching { ShellHub.exec(shellCommand).ok }.getOrDefault(false) && arrived()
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

    /** Brings this app back when a task is finished. False if the phone did not allow it. */
    suspend fun returnToApp(): Boolean {
        val i = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        return launch(i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), "am start -n $packageName/.MainActivity", packageName)
    }

    companion object {
        @Volatile var instance: PhoneControlService? = null
            private set
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
        const val COMPONENT = "com.phonecleaner.ai/com.phonecleaner.ai.control.PhoneControlService"
    }
}
