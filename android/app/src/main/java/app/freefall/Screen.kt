package app.freefall

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.accessibility.*
import org.json.*

fun screenBounds(context: android.content.Context): Rect {
    val manager = context.getSystemService(WindowManager::class.java)
    if (android.os.Build.VERSION.SDK_INT >= 30) return manager.maximumWindowMetrics.bounds
    val metrics = android.util.DisplayMetrics()
    @Suppress("DEPRECATION")
    manager.defaultDisplay.getRealMetrics(metrics)
    return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
}

class ScreenService : AccessibilityService() {
    companion object { var instance: ScreenService? = null }
    private var cursor: View? = null
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var lastX = -1f
    private var lastY = -1f
    private var glide: android.animation.ValueAnimator? = null

    // Screenshots are shrunk, and every coordinate the AI sees or sends uses that smaller size.
    fun factor(): Float {
        val b = screenBounds(this)
        return maxOf(1f, maxOf(b.width(), b.height()) / 1024f)
    }

    fun screenshot(done: (JSONObject?) -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 30) return done(null)
        val wait = 120L
        removeCursor()
        android.os.Handler(mainLooper).postDelayed({
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(shot: ScreenshotResult) {
                    val result = try {
                        val full = Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace)
                            ?.copy(Bitmap.Config.ARGB_8888, false) ?: error("screenshot_failed")
                        try {
                            val f = factor()
                            val width = maxOf(1, (full.width / f).toInt())
                            val height = maxOf(1, (full.height / f).toInt())
                            val small = Bitmap.createScaledBitmap(full, width, height, true)
                            try {
                                val bytes = java.io.ByteArrayOutputStream()
                                    .also { small.compress(Bitmap.CompressFormat.JPEG, 60, it) }.toByteArray()
                                JSONObject().put("image", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                                    .put("width", small.width).put("height", small.height)
                            } finally {
                                if (small !== full) small.recycle()
                            }
                        } finally {
                            full.recycle()
                        }
                    } catch (_: Exception) {
                        null
                    } finally {
                        shot.hardwareBuffer.close()
                    }
                    mainExecutor.execute {
                        flashScreenshot()
                        done(result)
                    }
                }
                override fun onFailure(code: Int) { mainExecutor.execute { done(null) } }
            })
        }, wait)
    }

    private fun flashScreenshot() {
        val windows = getSystemService(WindowManager::class.java)
        val overlay = View(this).apply {
            setBackgroundColor(Color.WHITE)
            alpha = 0.5f
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        try {
            windows.addView(overlay, params)
            android.animation.ValueAnimator.ofFloat(0.5f, 0f).apply {
                duration = 1000L
                addUpdateListener { overlay.alpha = it.animatedValue as Float }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (overlay.isAttachedToWindow) windows.removeView(overlay)
                    }
                })
                start()
            }
        } catch (_: Exception) {
            if (overlay.isAttachedToWindow) windows.removeView(overlay)
        }
    }

    private val hide = Runnable { removeCursor() }

    var bar: Bar? = null
    var feed: ActionFeed? = null
    override fun onServiceConnected() {
        instance = this
        feed = ActionFeed(this)
        bar = Bar(this).also { it.show() }
        if (prefs(this).getBoolean("wanted", false)) startLink(this)
    }
    override fun onUnbind(intent: android.content.Intent?): Boolean { removeCursor(); bar?.remove(); bar = null; feed = null; instance = null; return false }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun removeCursor() {
        glide?.cancel()
        cursor?.let { getSystemService(WindowManager::class.java).removeView(it) }
        cursor = null
    }

    private fun point(x: Float, y: Float) {
        val size = (prefs(this).getInt("cursor_size", 28) * resources.displayMetrics.density).toInt()
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.LEFT
        val fromX = if (lastX < 0) x else lastX
        val fromY = if (lastY < 0) y else lastY
        lastX = x
        lastY = y
        params.x = fromX.toInt() - size / 2
        params.y = fromY.toInt() - size / 2
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val windows = getSystemService(WindowManager::class.java)
        val view = cursor ?: View(this).also { windows.addView(it, params); cursor = it }
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(prefs(this@ScreenService).getString("cursor_color", "#AAC7FF")))
            setStroke(4, Color.BLACK)
        }
        windows.updateViewLayout(view, params)
        glide?.cancel()
        glide = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            addUpdateListener {
                val t = it.animatedValue as Float
                params.x = (fromX + (x - fromX) * t).toInt() - size / 2
                params.y = (fromY + (y - fromY) * t).toInt() - size / 2
                if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
            }
            start()
        }
        view.removeCallbacks(hide)
        view.postDelayed(hide, 4000)
    }

    fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, millis: Long) {
        require(x1 >= 0 && y1 >= 0 && x2 >= 0 && y2 >= 0) { "bad_coordinates" }
        require(millis in 100L..30000L) { "duration_must_be_100_to_30000_ms" }
        val f = factor()
        point(x2 * f, y2 * f)
        val path = Path().apply { moveTo(x1 * f, y1 * f); if (x1 != x2 || y1 != y2) lineTo(x2 * f, y2 * f) }
        check(dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 230, millis)).build(), null, null)) { "gesture_failed" }
    }

    fun read(): JSONObject {
        val items = JSONArray()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || items.length() >= 200) return
            val label = if (node.isPassword) "password field" else (node.text ?: node.contentDescription)?.toString() ?: ""
            if (node.isVisibleToUser && (label.isNotEmpty() || node.isClickable)) {
                val r = Rect().also { node.getBoundsInScreen(it) }
                items.put(JSONObject().put("text", label).put("x", (r.centerX() / factor()).toInt()).put("y", (r.centerY() / factor()).toInt()).put("clickable", node.isClickable))
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(rootInActiveWindow)
        return JSONObject().put("items", items)
    }

    fun type(text: String, submit: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Sends text the way a keyboard does, which also reaches fields games do not expose.
            val input = inputMethod?.currentInputConnection
            if (input != null && inputMethod?.currentInputStarted == true) {
                input.commitText(text, 1, null)
                if (submit) {
                    input.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    input.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                return
            }
        }
        val field = checkNotNull(findFocus(AccessibilityNodeInfo.FOCUS_INPUT)) { "no_text_field_tap_one_first" }
        val value = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value)) { "typing_failed" }
        if (submit && android.os.Build.VERSION.SDK_INT >= 30) {
            check(field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) { "typed_but_not_submitted" }
        }
    }

    fun press(button: String) {
        val action = mapOf("back" to GLOBAL_ACTION_BACK, "home" to GLOBAL_ACTION_HOME, "recents" to GLOBAL_ACTION_RECENTS)[button]
        check(performGlobalAction(requireNotNull(action) { "bad_button" })) { "press_failed" }
    }
}
