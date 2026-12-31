package app.freefall

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.accessibility.*
import org.json.*

class ScreenService : AccessibilityService() {
    companion object { var instance: ScreenService? = null }
    private var cursor: View? = null
    private val hide = Runnable { removeCursor() }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { removeCursor(); instance = null; return false }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun removeCursor() {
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
        params.x = x.toInt() - size / 2
        params.y = y.toInt() - size / 2
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        val windows = getSystemService(WindowManager::class.java)
        val view = cursor ?: View(this).also { windows.addView(it, params); cursor = it }
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(prefs(this@ScreenService).getString("cursor_color", "#AAC7FF")))
            setStroke(4, Color.BLACK)
        }
        windows.updateViewLayout(view, params)
        view.removeCallbacks(hide)
        view.postDelayed(hide, 4000)
    }

    fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, millis: Long) {
        require(x1 >= 0 && y1 >= 0 && x2 >= 0 && y2 >= 0) { "bad_coordinates" }
        point(x2, y2)
        val path = Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        check(dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, millis)).build(), null, null)) { "gesture_failed" }
    }

    fun read(): JSONObject {
        val items = JSONArray()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null || items.length() >= 200) return
            val label = if (node.isPassword) "password field" else (node.text ?: node.contentDescription)?.toString() ?: ""
            if (node.isVisibleToUser && (label.isNotEmpty() || node.isClickable)) {
                val r = Rect().also { node.getBoundsInScreen(it) }
                items.put(JSONObject().put("text", label).put("x", r.centerX()).put("y", r.centerY()).put("clickable", node.isClickable))
            }
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(rootInActiveWindow)
        return JSONObject().put("items", items)
    }

    fun press(button: String) {
        val action = mapOf("back" to GLOBAL_ACTION_BACK, "home" to GLOBAL_ACTION_HOME, "recents" to GLOBAL_ACTION_RECENTS)[button]
        check(performGlobalAction(requireNotNull(action) { "bad_button" })) { "press_failed" }
    }
}
