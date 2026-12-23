package com.phonecleaner.ai

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.control.ControlOverlay
import com.phonecleaner.ai.control.PhoneControlService
import com.phonecleaner.ai.control.ScreenState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo
import org.robolectric.shadows.ShadowAccessibilityWindowInfo

/** Runs the real accessibility service class against simulated windows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], qualifiers = "w360dp-h800dp-xhdpi")
class PhoneControlServiceTest {
    private lateinit var service: PhoneControlService

    @Before fun start() {
        service = Robolectric.setupService(PhoneControlService::class.java)
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
    }

    @After fun stop() {
        service.onDestroy()
        AdbManager.autoPair = false
    }

    private fun <T> run(block: suspend () -> T): T {
        val d = CoroutineScope(Dispatchers.Main).async { block() }
        await("service call") { d.isCompleted }
        return d.getCompleted()
    }

    private fun node(text: String?, pkg: String, box: Rect, cls: String = "android.widget.TextView", build: AccessibilityNodeInfo.() -> Unit = {}): AccessibilityNodeInfo {
        val n = AccessibilityNodeInfo.obtain()
        n.text = text; n.packageName = pkg; n.className = cls
        n.setBoundsInScreen(box); n.isVisibleToUser = true; n.isEnabled = true
        n.build()
        return n
    }

    private fun show(pkg: String, vararg children: AccessibilityNodeInfo) {
        val root = node(null, pkg, Rect(0, 0, 720, 1600), "android.widget.FrameLayout")
        children.forEach { Shadow.extract<ShadowAccessibilityNodeInfo>(root).addChild(it) }
        val w = AccessibilityWindowInfo.obtain()
        Shadow.extract<ShadowAccessibilityWindowInfo>(w).apply {
            setRoot(root); setType(AccessibilityWindowInfo.TYPE_APPLICATION); setActive(true); setBoundsInScreen(Rect(0, 0, 720, 1600))
        }
        shadowOf(service).setWindows(listOf(w))
    }

    @Test fun isDeclaredAsAnAccessibilityService() {
        val pm = service.packageManager
        val info = pm.getServiceInfo(ComponentName(service, PhoneControlService::class.java), PackageManager.GET_META_DATA)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        assertEquals(PhoneControlService.COMPONENT, "${info.packageName}/${info.name}")
        assertEquals(service, PhoneControlService.instance)
        assertTrue(PhoneControlService.connected.value)
    }

    @Test fun readsTheScreenAndTapsOnlyWhatWasSeen() {
        val row = node("Få rekommendationer", "com.android.settings", Rect(0, 200, 720, 300)) { isClickable = true }
        show("com.android.settings", row)
        val s: ScreenState = run { service.observe() }
        assertEquals("com.android.settings", s.pkg)
        assertEquals("Få rekommendationer", s.elements.single().label)
        assertTrue(run { service.click(s.elements.single(), false) })
        assertTrue(shadowOf(s.elements.single().handle as AccessibilityNodeInfo).performedActions.contains(AccessibilityNodeInfo.ACTION_CLICK))
        // The app that was judged is no longer in front: a tap by coordinates must not go through.
        show("com.miui.gallery", node("Radera", "com.miui.gallery", Rect(0, 0, 10, 10)))
        assertFalse(run { service.tap(100, 250) })
        assertNull("a private app is never photographed", run { service.screenshot() })
    }

    private fun find(v: View, text: String): Button? = when {
        v is Button && v.text.toString() == text -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), text) }
        else -> null
    }

    private fun overlayView(name: String): View? =
        ControlOverlay::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service.overlay) as View?

    @Test fun stopButtonAndQuestionsWork() {
        var stopped = false
        service.overlay.showBar("Letar") { stopped = true }
        shadowOf(Looper.getMainLooper()).idle()
        find(overlayView("bar")!!, service.getString(R.string.control_stop))!!.performClick()
        assertTrue(stopped)

        for ((button, expected) in listOf(R.string.control_allow to true, R.string.control_deny to false)) {
            val d = CoroutineScope(Dispatchers.Main).async { service.overlay.confirm("Okej?", "Ta bort") }
            await("panel") { overlayView("panel") != null }
            find(overlayView("panel")!!, service.getString(button))!!.performClick()
            await("answer") { d.isCompleted }
            assertEquals(expected, d.getCompleted())
            await("closed") { overlayView("panel") == null }
        }
        val q = CoroutineScope(Dispatchers.Main).async { service.overlay.ask("Skriv din PIN") }
        await("question") { overlayView("panel") != null }
        find(overlayView("panel")!!, service.getString(R.string.control_done))!!.performClick()
        await("answer") { q.isCompleted }
        assertNotNull(q.getCompleted())
        service.overlay.hideAll()
        assertNull(overlayView("bar"))
    }
}
