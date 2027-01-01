package app.freefall

import android.app.Activity
import android.app.Dialog
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.*
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*

// Messages typed by the user wait here until the next command result carries them to the AI.
object Chat {
    val queue = mutableListOf<String>()
    var stopped = false
    var onSpeech: ((String) -> Unit)? = null
}

class VoiceActivity : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (saved != null) return
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM), 1)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Voice typing is not available", Toast.LENGTH_LONG).show()
            finish()
        }
    }
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { Chat.onSpeech?.invoke(it) }
        finish()
    }
}

class Bar(private val context: Context) {
    private var overlay: Dialog? = null
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val screen get() = screenBounds(context)
    private var root: View? = null
    private var input: EditText? = null
    private var draft = ""
    private var editingInstructions = false
    private var small = true
    private var homeY = 0
    private var restoreBar: Runnable? = null
    private val secureFlags = IDLE or WindowManager.LayoutParams.FLAG_SECURE
    private val params = WindowManager.LayoutParams(0, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        secureFlags,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = dp(12)
        y = screen.height() - dp(100)
    }

    companion object {
        const val IDLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
    }

    private fun shape(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color)); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), Color.parseColor("#3F3F46"))
    }

    private fun glassShape(radius: Int) = GradientDrawable().apply {
        setColor(Color.argb(191, 24, 24, 27)) // 75% opaque, 25% transparent
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.argb(90, 161, 161, 170))
    }

    private fun icon(res: Int, label: String, fill: String?, tint: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(res); setColorFilter(Color.parseColor(tint)); contentDescription = label
        background = fill?.let { shape(it, 22) }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(6) }
        setOnClickListener { action() }
    }

    private fun drag(handle: View, tap: () -> Unit) {
        var startX = 0f; var startY = 0f; var fromX = 0; var fromY = 0; var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY; fromX = params.x; fromY = params.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX; val dy = e.rawY - startY
                    if (moved || kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(8)) {
                        moved = true
                        params.x = (fromX + dx).toInt().coerceIn(0, maxOf(0, screen.width() - params.width))
                        params.y = (fromY + dy).toInt().coerceIn(0, screen.height() - dp(80))
                        overlay?.window?.attributes = params
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) tap()
            }
            true
        }
    }

    fun show() {
        if (root != null || !prefs(context).getBoolean("bar", true)) return
        val view = if (small) bubble() else panel()
        root = view
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            attributes = params
        }
        overlay = dialog
        dialog.show()
        dialog.window?.apply {
            attributes = params
            if (android.os.Build.VERSION.SDK_INT >= 31) setBackgroundBlurRadius(dp(24))
        }
        view.alpha = 0f
        view.scaleX = 0.88f
        view.scaleY = 0.88f
        view.post {
            view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                .start()
        }
    }

    fun remove() {
        input?.let { if (!editingInstructions) draft = it.text.toString() }
        restoreBar?.let { task -> root?.removeCallbacks(task) }
        restoreBar = null
        overlay?.dismiss()
        overlay = null
        root = null; input = null; editingInstructions = false
        params.flags = secureFlags
    }

    private fun rebuild() { remove(); show() }

    // Gets out of the way so screenshots and taps reach the app underneath.
    fun hide(millis: Long) {
        val view = root ?: return
        unfocus()
        view.visibility = View.INVISIBLE
        params.flags = secureFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        overlay?.window?.attributes = params
        restoreBar?.let(view::removeCallbacks)
        val task = Runnable {
            if (root === view) { view.visibility = View.VISIBLE; params.flags = secureFlags; overlay?.window?.attributes = params }
            restoreBar = null
        }
        restoreBar = task
        view.postDelayed(task, millis)
    }

    private fun focus() {
        val field = input ?: return
        if (params.flags == secureFlags) {
            homeY = params.y
            params.y = minOf(params.y, screen.height() / 4)
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE
            overlay?.window?.attributes = params
        }
        field.requestFocus()
        field.postDelayed({ context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }, 100)
    }

    private fun unfocus() {
        val field = input ?: return
        if (params.flags != (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE)) return
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
        params.flags = secureFlags
        params.y = homeY
        overlay?.window?.attributes = params
    }

    private fun bubble(): View {
        params.width = dp(56)
        return ImageView(context).apply {
            setImageResource(R.drawable.ic_chat); setPadding(dp(15), dp(15), dp(15), dp(15))
            background = glassShape(28); contentDescription = "Open Freefall"
            minimumHeight = dp(56); maxHeight = dp(56); adjustViewBounds = true
            drag(this) { small = false; rebuild() }
        }
    }

    private fun panel(): View {
        params.width = minOf(screen.width() - dp(24), dp(440))
        params.x = params.x.coerceIn(0, maxOf(0, screen.width() - params.width))
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = glassShape(28)
            setPadding(dp(14), dp(4), dp(14), dp(12))
        }
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val status = TextView(context).apply {
            text = if (Chat.stopped) "Stopped" else if (Chat.queue.isEmpty()) "Freefall" else "Queued: ${Chat.queue.size}"
            setTextColor(Color.parseColor("#A1A1AA")); textSize = 12f; setPadding(dp(6), 0, 0, 0)
        }
        top.addView(status, LinearLayout.LayoutParams(0, dp(36), 1f))
        status.gravity = Gravity.CENTER_VERTICAL
        top.addView(icon(R.drawable.ic_drag, "Move", null, "#71717A") {}.also { drag(it) {} })
        top.addView(icon(R.drawable.ic_minimize, "Minimize", null, "#A1A1AA") { small = true; rebuild() })
        box.addView(top)

        val field = EditText(context).apply {
            hint = "Ask Freefall"; setText(draft); background = null; textSize = 16f
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#71717A"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2; maxLines = 4; gravity = Gravity.TOP
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_UP) focus(); false }
        }
        input = field
        box.addView(field)

        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(icon(R.drawable.ic_tune, "Custom instructions", "#27272A", "#E4E4E7") {
            editingInstructions = !editingInstructions
            if (editingInstructions) {
                draft = field.text.toString()
                field.setText(prefs(context).getString("instructions", ""))
                status.text = "Custom instructions. Tap the sliders to save."
                focus()
            } else {
                prefs(context).edit().putString("instructions", field.text.toString().trim()).apply()
                field.setText(draft); status.text = "Instructions saved"; unfocus()
            }
        })
        row.addView(Space(context), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(icon(R.drawable.ic_mic, "Voice typing", "#27272A", "#E4E4E7") {
            unfocus()
            Chat.onSpeech = { said -> input?.let { it.setText("${it.text} $said".trim()) } ?: run { draft = "$draft $said".trim() } }
            context.startActivity(Intent(context, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        row.addView(icon(R.drawable.ic_queue, "Queue message", "#FFFFFF", "#18181B") {
            val message = field.text.toString().trim()
            if (!editingInstructions && message.isNotEmpty()) {
                Chat.queue.add(message); Chat.stopped = false; draft = ""; field.setText("")
                unfocus(); status.text = "Queued: ${Chat.queue.size}"
            }
        })
        row.addView(icon(if (Chat.stopped) R.drawable.ic_play else R.drawable.ic_stop, if (Chat.stopped) "Resume" else "Stop", "#DC2626", "#FFFFFF") {
            Chat.stopped = !Chat.stopped; rebuild()
        })
        box.addView(row)
        return box
    }

    fun delivered() { if (root != null && !small && params.flags == secureFlags) rebuild() }
}


// Temporary on-screen history of actions performed by the AI.
class ActionFeed(private val context: Context) {
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var dialog: Dialog? = null
    private var stack: LinearLayout? = null
    private val pending = mutableMapOf<View, Runnable>()

    fun show(message: String) {
        if (!prefs(context).getBoolean("feed_enabled", true)) return
        val duration = prefs(context).getInt("feed_duration", 5).coerceIn(1, 30) * 1000L
        if (dialog == null) create()
        val row = TextView(context).apply {
            text = message
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(224, 24, 24, 27))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(100, 161, 161, 170))
            }
            elevation = dp(5).toFloat()
            alpha = 0f
            translationY = dp(8).toFloat()
        }
        stack?.addView(row, LinearLayout.LayoutParams(dp(280), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
        row.animate().alpha(1f).translationY(0f).setDuration(180).start()
        val task = Runnable {
            row.animate().alpha(0f).translationY(-dp(5).toFloat()).setDuration(300).withEndAction {
                stack?.removeView(row)
                pending.remove(row)
                if (stack?.childCount == 0) close()
            }.start()
        }
        pending[row] = task
        handler.postDelayed(task, duration)
    }

    private fun create() {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val d = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        d.setCancelable(false)
        d.setContentView(content)
        val corner = prefs(context).getString("feed_corner", "bottom_right")
        val gravity = when (corner) {
            "top_left" -> Gravity.TOP or Gravity.LEFT
            "top_right" -> Gravity.TOP or Gravity.RIGHT
            "bottom_left" -> Gravity.BOTTOM or Gravity.LEFT
            else -> Gravity.BOTTOM or Gravity.RIGHT
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            attributes = WindowManager.LayoutParams(
                dp(296), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.TRANSLUCENT
            ).apply {
                this.gravity = gravity
                x = dp(10)
                y = dp(10)
            }
        }
        dialog = d
        stack = content
        d.show()
        d.window?.attributes = d.window?.attributes?.apply { this.gravity = gravity; x = dp(10); y = dp(10) }
    }

    private fun close() {
        pending.values.forEach(handler::removeCallbacks)
        pending.clear()
        dialog?.dismiss()
        dialog = null
        stack = null
    }
}
