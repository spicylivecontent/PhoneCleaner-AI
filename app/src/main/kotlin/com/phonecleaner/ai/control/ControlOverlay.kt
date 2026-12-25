package com.phonecleaner.ai.control

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.phonecleaner.ai.R
import com.phonecleaner.ai.ui.DarkLook
import com.phonecleaner.ai.ui.LightLook
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the user sees while Claude works in other apps: a bar with the current
 * step and a stop button that is always there, and questions when needed.
 * Uses accessibility overlays, so no "draw over other apps" permission.
 */
class ControlOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var bar: LinearLayout? = null
    private var barText: TextView? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var panel: View? = null

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), service.resources.displayMetrics).toInt()
    private fun ui(block: () -> Unit) = if (Looper.myLooper() == Looper.getMainLooper()) block() else { main.post(block); Unit }

    // The same colours and font as the app's own screens.
    private val look get() = if (service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) DarkLook else LightLook
    private val strong by lazy { service.resources.getFont(R.font.barlow_semibold) }
    private val plain by lazy { service.resources.getFont(R.font.barlow_regular) }
    private val heading by lazy { service.resources.getFont(R.font.barlow_narrow_semibold) }

    private fun background(color: Int, radius: Int, edge: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (edge != null) setStroke(dp(2), edge)
    }

    /** Filled for the one main button, only an edge for the others. */
    private fun button(label: String, fill: Color?, edge: Color, ink: Color, action: () -> Unit) = Button(service).apply {
        text = label
        isAllCaps = false
        typeface = strong
        textSize = 17f
        letterSpacing = 0f
        setTextColor(ink.toArgb())
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        minimumHeight = dp(48)
        stateListAnimator = null
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = background((fill ?: Color.Transparent).toArgb(), 10, edge.toArgb())
        setOnClickListener { action() }
    }

    private fun params(width: Int, flags: Int, gravity: Int, y: Int) = WindowManager.LayoutParams(
        width, WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        this.y = y
    }

    fun showBar(text: String, onStop: () -> Unit) = ui {
        if (bar == null) {
            // Always dark, whatever is behind it, with the stop button in the warning colour.
            val c = DarkLook
            val label = TextView(service).apply {
                setTextColor(c.text.toArgb())
                typeface = strong
                textSize = 15f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val stop = button(service.getString(R.string.control_stop), c.warning, c.warning, c.onLine) { onStop() }
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = background(c.ground.toArgb(), 14, c.line.toArgb())
                setPadding(dp(16), dp(8), dp(8), dp(8))
                addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
                addView(stop, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            }
            val p = params(
                service.resources.displayMetrics.widthPixels - dp(24),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, dp(64),
            )
            runCatching { wm.addView(row, p) }.onSuccess {
                bar = row
                barText = label
                barParams = p
            }
        }
        barText?.text = text
    }

    fun visible(on: Boolean) = ui { bar?.visibility = if (on) View.VISIBLE else View.INVISIBLE }

    /** Moves the bar to the other end of the screen from where Claude is about to press. */
    fun makeRoom(y: Int, height: Int) = ui {
        val b = bar ?: return@ui
        val p = barParams ?: return@ui
        val edge = if (y > height * 6 / 10) Gravity.TOP else Gravity.BOTTOM
        if (p.gravity and Gravity.VERTICAL_GRAVITY_MASK != edge) {
            p.gravity = edge or Gravity.CENTER_HORIZONTAL
            runCatching { wm.updateViewLayout(b, p) }
        }
    }

    /** Tells the user that the task is over when this app could not come back by itself. */
    fun notice(title: String, body: String) = ui {
        closePanel()
        val view = sheet(title, body)
        view.addView(buttonRow(service.getString(R.string.ok) to { closePanel() }))
        val p = params(service.resources.displayMetrics.widthPixels - dp(32), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, Gravity.CENTER, 0)
        runCatching { wm.addView(view, p) }.onSuccess { panel = view }
    }

    /** Lets Claude's own taps pass through the bar. */
    fun touchable(on: Boolean) = ui {
        val b = bar ?: return@ui
        val p = barParams ?: return@ui
        val f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        p.flags = if (on) p.flags and f.inv() else p.flags or f
        runCatching { wm.updateViewLayout(b, p) }
    }

    private fun closePanel() {
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
    }

    fun hideAll() = ui {
        closePanel()
        bar?.let { runCatching { wm.removeView(it) } }
        bar = null
        barText = null
    }

    private fun sheet(title: String, body: String): LinearLayout = LinearLayout(service).apply {
        val c = look
        orientation = LinearLayout.VERTICAL
        background = background(c.field.toArgb(), 14, c.line.toArgb())
        setPadding(dp(20), dp(18), dp(20), dp(16))
        elevation = dp(8).toFloat()
        addView(TextView(service).apply {
            text = title
            typeface = heading
            textSize = 22f
            isAccessibilityHeading = true
            setTextColor(c.text.toArgb())
        })
        // Long text scrolls, so the buttons below are always on the screen.
        addView(ScrollView(service).apply {
            addView(TextView(service).apply {
                text = body
                typeface = plain
                textSize = 16f
                setLineSpacing(0f, 1.15f)
                setTextColor(c.text.toArgb())
                setPadding(0, dp(8), 0, dp(16))
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
    }

    /** The last button is the main one. */
    private fun buttonRow(vararg buttons: Pair<String, () -> Unit>) = LinearLayout(service).apply {
        val c = look
        gravity = Gravity.END
        buttons.forEachIndexed { i, (label, action) ->
            val main = i == buttons.lastIndex
            addView(
                button(label, if (main) c.line else null, c.line, if (main) c.onLine else c.text, action),
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) marginStart = dp(10) },
            )
        }
    }

    /** Yes/no question about one step. Null when nobody answers. */
    suspend fun confirm(title: String, body: String): Boolean? {
        val answer = CompletableDeferred<Boolean>()
        ui {
            closePanel()
            val view = sheet(title, body)
            view.addView(
                buttonRow(
                    service.getString(R.string.control_deny) to { answer.complete(false); Unit },
                    service.getString(R.string.control_allow) to { answer.complete(true); Unit },
                )
            )
            val p = params(
                service.resources.displayMetrics.widthPixels - dp(32),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                Gravity.CENTER, 0,
            ).apply { dimAmount = 0.5f }
            runCatching { wm.addView(view, p) }.onSuccess { panel = view }.onFailure { answer.complete(false) }
        }
        try {
            return withTimeoutOrNull(180_000) { answer.await() }
        } finally {
            ui { closePanel() }
        }
    }

    /**
     * A question at the top of the screen. The phone below stays usable, so the
     * user can for example enter a PIN and then press Done.
     */
    suspend fun ask(question: String, reply: Boolean = true): String? {
        val answer = CompletableDeferred<String?>()
        ui {
            closePanel()
            val view = sheet(service.getString(R.string.control_question), question + "\n\n" + service.getString(R.string.control_no_secrets))
            val p = params(
                MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                Gravity.TOP, dp(32),
            )
            val field = EditText(service).apply {
                visibility = View.GONE
                typeface = plain
                textSize = 16f
                setTextColor(look.text.toArgb())
                backgroundTintList = ColorStateList.valueOf(look.line.toArgb())
            }
            view.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            val buttons = ArrayList<Pair<String, () -> Unit>>()
            if (reply) buttons += service.getString(R.string.control_reply) to {
                        if (field.visibility == View.GONE) {
                            field.visibility = View.VISIBLE
                            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                            runCatching { wm.updateViewLayout(view, p) }
                            field.requestFocus()
                            field.postDelayed({
                                service.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
                            }, 200)
                        } else if (field.text.isNotBlank()) answer.complete(field.text.toString().take(500))
                        Unit
            }
            buttons += service.getString(R.string.control_done) to {
                answer.complete(field.text.toString().take(500).ifBlank { "Done / Klart" })
                Unit
            }
            view.addView(buttonRow(*buttons.toTypedArray()))
            runCatching { wm.addView(view, p) }.onSuccess { panel = view }.onFailure { answer.complete(null) }
        }
        try {
            return withTimeoutOrNull(300_000) { answer.await() }
        } finally {
            ui { closePanel() }
        }
    }
}
