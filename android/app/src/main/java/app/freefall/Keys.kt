package app.freefall

import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

// Real keyboard presses. A normal app may not send these, so they go through Shizuku.
object Keys {
    // Separate from the connection's handler, so keys are still released if the link stops.
    private val handler = Handler(Looper.getMainLooper())
    private val held = LinkedHashSet<Int>()
    private var downTime = 0L
    private val release = Runnable { releaseAll() }

    private val names = mapOf(
        "space" to KeyEvent.KEYCODE_SPACE, "shift" to KeyEvent.KEYCODE_SHIFT_LEFT,
        "ctrl" to KeyEvent.KEYCODE_CTRL_LEFT, "alt" to KeyEvent.KEYCODE_ALT_LEFT,
        "enter" to KeyEvent.KEYCODE_ENTER, "escape" to KeyEvent.KEYCODE_ESCAPE,
        "tab" to KeyEvent.KEYCODE_TAB, "backspace" to KeyEvent.KEYCODE_DEL,
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
        "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "slash" to KeyEvent.KEYCODE_SLASH, "f5" to KeyEvent.KEYCODE_F5,
    )

    private fun code(name: String): Int {
        names[name]?.let { return it }
        val c = name.singleOrNull() ?: error("unknown_key_$name")
        return when (c) {
            in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a')
            in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
            else -> error("unknown_key_$name")
        }
    }

    private val inject: (InputEvent) -> Unit by lazy {
        HiddenApiBypass.addHiddenApiExemptions("Landroid/hardware/input/", "Landroid/view/MotionEvent;")
        val binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("input"))
        val service = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        val method = service.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val send: (InputEvent) -> Unit = { check(method.invoke(service, it, 0) == true) { "key_rejected" } }
        send
    }

    private fun meta(): Int {
        var state = 0
        if (KeyEvent.KEYCODE_SHIFT_LEFT in held) state = state or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (KeyEvent.KEYCODE_CTRL_LEFT in held) state = state or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (KeyEvent.KEYCODE_ALT_LEFT in held) state = state or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        return state
    }

    private fun send(action: Int, key: Int) = inject(KeyEvent(downTime, SystemClock.uptimeMillis(), action, key, 0, meta(),
        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD))

    fun releaseAll() {
        handler.removeCallbacks(release)
        for (key in held.toList().reversed()) {
            held.remove(key)
            try { send(KeyEvent.ACTION_UP, key) } catch (_: Exception) {}
        }
    }

    private fun ready() {
        check(Shizuku.pingBinder()) { "shizuku_not_running" }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(1)
            error("approve_the_shizuku_prompt_then_try_again")
        }
    }

    private var releaseButton: Runnable? = null

    fun releaseMouse() {
        releaseButton?.let { handler.removeCallbacks(it); it.run() }
    }

    private fun motion(down: Long, action: Int, x: Float, y: Float, buttons: Int, button: Int = 0,
                       source: Int = InputDevice.SOURCE_MOUSE) {
        val who = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val where = MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (buttons == 0) 0f else 1f
            if (source == InputDevice.SOURCE_MOUSE_RELATIVE) {
                setAxisValue(MotionEvent.AXIS_RELATIVE_X, x)
                setAxisValue(MotionEvent.AXIS_RELATIVE_Y, y)
            }
        }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(who), arrayOf(where),
            meta(), buttons, 1f, 1f, 0, 0, source, 0)
        try {
            if (button != 0) MotionEvent::class.java.getMethod("setActionButton", Int::class.javaPrimitiveType).invoke(event, button)
            inject(event)
        } finally {
            event.recycle()
        }
    }

    // Puts the pointer on a screen position.
    fun move(x: Float, y: Float) {
        ready()
        releaseMouse()
        motion(SystemClock.uptimeMillis(), MotionEvent.ACTION_HOVER_MOVE, x, y, 0)
    }

    // Moves the mouse by a distance, which is how games turn the camera.
    fun look(dx: Float, dy: Float) {
        ready()
        require(dx in -2000f..2000f && dy in -2000f..2000f) { "movement_too_large" }
        // Small steps behave more like a real mouse than one big jump.
        repeat(10) {
            motion(SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, dx / 10, dy / 10, 0, source = InputDevice.SOURCE_MOUSE_RELATIVE)
        }
    }

    fun click(x: Float, y: Float, name: String, millis: Long) {
        require(millis in 20L..10000L) { "duration_must_be_20_to_10000_ms" }
        val button = when (name) {
            "left" -> MotionEvent.BUTTON_PRIMARY
            "right" -> MotionEvent.BUTTON_SECONDARY
            "middle" -> MotionEvent.BUTTON_TERTIARY
            else -> error("button_must_be_left_right_or_middle")
        }
        move(x, y)
        val down = SystemClock.uptimeMillis()
        val release = Runnable {
            releaseButton = null
            try {
                motion(down, MotionEvent.ACTION_BUTTON_RELEASE, x, y, 0, button)
            } catch (_: Exception) {}
            try { motion(down, MotionEvent.ACTION_UP, x, y, 0) } catch (_: Exception) {}
        }
        releaseButton = release
        try {
            motion(down, MotionEvent.ACTION_DOWN, x, y, button)
            motion(down, MotionEvent.ACTION_BUTTON_PRESS, x, y, button, button)
        } catch (e: Exception) {
            releaseMouse()
            throw e
        }
        handler.postDelayed(release, millis)
    }

    fun press(keys: String, millis: Long) {
        require(millis in 20L..10000L) { "duration_must_be_20_to_10000_ms" }
        val codes = keys.split(",").map { code(it.trim().lowercase()) }.distinct()
        require(codes.size <= 6) { "too_many_keys" }
        ready()
        releaseAll()
        downTime = SystemClock.uptimeMillis()
        try {
            for (key in codes) { held.add(key); send(KeyEvent.ACTION_DOWN, key) }
        } catch (e: Exception) {
            releaseAll()
            throw e
        }
        handler.postDelayed(release, millis)
    }
}
