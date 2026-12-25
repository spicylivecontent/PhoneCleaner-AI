package com.phonecleaner.ai

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.control.ControlOverlay
import com.phonecleaner.ai.control.PhoneControlService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the stop bar and the questions that lie on top of other apps, and checks that the buttons always fit. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "sv-w360dp-h780dp-hdpi")
class OverlayLookTest {
    private lateinit var service: PhoneControlService

    @Before fun start() {
        service = Robolectric.setupService(PhoneControlService::class.java)
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
    }

    @After fun stop() {
        service.overlay.hideAll()
        service.onDestroy()
        AdbManager.autoPair = false
    }

    private fun overlay(name: String): View? =
        ControlOverlay::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service.overlay) as View?

    private fun buttons(v: View): List<Button> = when (v) {
        is Button -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** Lays the view out as the window manager would, draws it and measures the buttons. */
    private fun draw(v: View, name: String, margin: Int) {
        val m = service.resources.displayMetrics
        val dp = m.density
        v.measure(
            View.MeasureSpec.makeMeasureSpec(m.widthPixels - (margin * dp).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.AT_MOST),
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val b = Bitmap.createBitmap(m.widthPixels, v.measuredHeight + (24 * dp).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.GRAY); translate(margin * dp / 2, 12 * dp); v.draw(this) }
        File("build/look/${System.getProperty("look")}/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (k in buttons(v)) {
            val r = Rect(0, 0, k.width, k.height)
            (v as ViewGroup).offsetDescendantRectToMyCoords(k, r)
            assertTrue("$name: ${k.text} is outside, $r of ${v.width}x${v.height}", r.left >= 0 && r.right <= v.width && r.top >= 0 && r.bottom <= v.height)
            assertTrue("$name: ${k.text} is too low to hit", k.height >= (48 * dp).toInt())
            assertEquals("$name: ${k.text} is cut", 0, (0 until k.layout.lineCount).sumOf { k.layout.getEllipsisCount(it) })
        }
    }

    private fun all(set: String) {
        service.overlay.showBar("Trycker på Integritet och sedan Annonser") {}
        shadowOf(Looper.getMainLooper()).idle()
        draw(overlay("bar")!!, "$set-overlay-bar", 24)
        val main = CoroutineScope(Dispatchers.Main)
        fun question(name: String, block: suspend () -> Unit) {
            val job = main.launch { block() }
            await("panel") { overlay("panel") != null }
            draw(overlay("panel")!!, "$set-overlay-$name", 32)
            job.cancel()
            await("closed") { overlay("panel") == null }
        }
        question("confirm") { service.overlay.confirm("Får Claude göra det här?", "Trycka på \"Avinstallera\" i Inställningar.") }
        question("long") { service.overlay.confirm("Får Claude göra det här?", "Ett långt steg som måste gå att läsa. ".repeat(80)) }
        question("ask") { service.overlay.ask("Skriv din PIN-kod och tryck sedan på Klart.") }
    }

    @Test fun light() = all("light")
    @Test @Config(qualifiers = "sv-w360dp-h780dp-night-hdpi") fun dark() = all("dark")
    @Test fun large() { RuntimeEnvironment.setFontScale(2f); all("large") }
}
