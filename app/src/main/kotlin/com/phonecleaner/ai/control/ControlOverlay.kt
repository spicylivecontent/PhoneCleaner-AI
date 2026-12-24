package com.phonecleaner.ai.control

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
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
import android.widget.TextView
import com.phonecleaner.ai.R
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

    private fun background(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun params(width: Int, flags: Int, gravity: Int, y: Int) = WindowManager.LayoutParams(
        width, WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        this.y = y
    }

    fun showBar(text: String, onStop: () -> Unit) = ui {
        if (bar == null) {
            val label = TextView(service).apply {
                setTextColor(Color.WHITE)
                textSize = 13f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val stop = Button(service).apply {
                this.text = service.getString(R.string.control_stop)
                setTextColor(Color.WHITE)
                background = background(Color.rgb(0xB3, 0x26, 0x1E), 20)
                setOnClickListener { onStop() }
            }
            val row = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = background(Color.argb(235, 0x0B, 0x3D, 0x2E), 24)
                setPadding(dp(16), dp(8), dp(8), dp(8))
                addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
                addView(stop, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)))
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
        orientation = LinearLayout.VERTICAL
        background = background(Color.rgb(0xFB, 0xFD, 0xF9), 20)
        setPadding(dp(20), dp(18), dp(20), dp(12))
        elevation = dp(8).toFloat()
        addView(TextView(service).apply {
            text = title
            textSize = 18f
            setTextColor(Color.rgb(0x19, 0x1C, 0x1A))
        })
        addView(TextView(service).apply {
            text = body
            textSize = 15f
            setTextColor(Color.rgb(0x3F, 0x49, 0x43))
            setPadding(0, dp(8), 0, dp(12))
        })
    }

    private fun buttonRow(vararg buttons: Pair<String, () -> Unit>) = LinearLayout(service).apply {
        gravity = Gravity.END
        buttons.forEach { (label, action) ->
            addView(Button(service).apply { text = label; setOnClickListener { action() } })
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
            val field = EditText(service).apply { visibility = View.GONE }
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
