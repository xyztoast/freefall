package app.freefall

import android.app.*
import android.content.*
import android.net.*
import android.os.*
import android.security.keystore.*
import android.util.Base64
import androidx.compose.runtime.*
import okhttp3.*
import org.json.*
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

// Everything the AI can ask for. Each one is set to deny, ask or allow.
val ACTIONS = linkedMapOf(
    "device_info" to "Phone model and Android version",
    "battery_info" to "Battery",
    "storage_info" to "Storage space",
    "network_info" to "Network status",
    "list_apps" to "List installed apps",
    "launch_app" to "Open apps",
    "open_url" to "Open web links",
    "screenshot" to "Take screenshots",
    "screen_read" to "Read the screen",
    "tap" to "Tap",
    "swipe" to "Swipe",
    "hold" to "Hold a touch point",
    "drag" to "Timed drag",
    "type_text" to "Type text",
    "press_button" to "Back, home and recents",
    "key_press" to "Keyboard keys (needs Shizuku)",
    "mouse" to "Mouse clicks and movement (needs Shizuku)",
)

object State {
    var status by mutableStateOf("Disconnected")
    var featureStatus by mutableStateOf("Checking…")
    var version by mutableIntStateOf(0)
    var visible = false
}

fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("freefall", Context.MODE_PRIVATE)

// The token is encrypted with a key that never leaves the Android Keystore.
object Vault {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("token", null) as SecretKey?)?.let { return it }
        val spec = KeyGenParameterSpec.Builder("token", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(spec) }.generateKey()
    }
    fun save(c: Context, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(token.toByteArray())
        prefs(c).edit().putString("token", Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }
    fun load(c: Context): String? = try {
        val data = Base64.decode(prefs(c).getString("token", null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        String(cipher.doFinal(data, 12, data.size - 12))
    } catch (e: Exception) { null }
}

fun history(c: Context) = JSONArray(prefs(c).getString("history", "[]"))

fun record(c: Context, text: String) {
    val old = history(c)
    val list = JSONArray().put("${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())}  $text")
    for (i in 0 until minOf(old.length(), 49)) list.put(old.getString(i))
    prefs(c).edit().putString("history", list.toString()).apply()
    State.version++
}

fun startLink(c: Context) {
    try { c.startForegroundService(Intent(c, LinkService::class.java)) } catch (e: Exception) { State.status = "Open the app to connect" }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (prefs(context).getBoolean("wanted", false)) startLink(context)
    }
}

class LinkService : Service() {
    private var lastCommand = 0L
    private var sentInstructions = ""
    private val client = OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var stopped = false
    private var delay = 1000L
    private val seen = LinkedHashSet<String>()
    private val waiting = HashMap<String, JSONObject>()
    private val retry = Runnable { connect() }
    private val notes by lazy { getSystemService(NotificationManager::class.java) }

    @Suppress("DEPRECATION")
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "freefall:task").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        notes.createNotificationChannel(NotificationChannel("link", "Connection", NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel("ask", "Approvals and actions", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, Notification.Builder(this, "link").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Freefall is running").setContentIntent(tap(Intent(this, MainActivity::class.java), 0)).build())
        val id = intent?.getStringExtra("id")
        if (id != null) {
            notes.cancel(id, 2)
            waiting.remove(id)?.let { finish(it, intent.action == "allow", true) }
        }
        // A notification action can recreate this service after Android killed its process.
        if (socket == null) connect()
        return START_STICKY
    }

    private fun connect() {
        main.removeCallbacks(retry)
        val url = prefs(this).getString("url", null)
        val token = Vault.load(this)
        if (url == null || token == null) { stopSelf(); return }
        State.status = "Connecting"
        val request = Request.Builder().url("$url/ws").header("Authorization", "Bearer $token").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) { main.post { delay = 1000; State.status = "Connected" } }
            override fun onMessage(ws: WebSocket, text: String) { main.post { receive(text) } }
            override fun onClosing(ws: WebSocket, code: Int, reason: String) { ws.close(1000, null); main.post { lost(ws, code == 4001) } }
            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) { main.post { lost(ws, response?.code == 401) } }
        })
    }

    private fun lost(ws: WebSocket, rejected: Boolean) {
        if (stopped || ws !== socket) return
        socket = null
        if (rejected) { State.status = "Pairing removed. Pair again."; stopSelf(); return }
        State.status = "Reconnecting"
        main.postDelayed(retry, delay)
        delay = minOf(delay * 2, 30000)
    }

    private fun receive(text: String) {
        val cmd = try { JSONObject(text) } catch (e: JSONException) { return }
        val id = cmd.optString("id")
        if (cmd.optString("type") != "command" || id.isEmpty() || !seen.add(id)) return
        if (seen.size > 1024) seen.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
        if (cmd.optInt("protocolVersion") != 1) return reply(cmd, false, "unsupported_version", false)
        if (Chat.stopped) return reply(cmd, false, "stopped_by_user", false)
        awake.acquire(120000)
        val operation = cmd.optString("operation")
        if (operation !in ACTIONS) return reply(cmd, false, "unsupported", false)
        when (prefs(this).getString("perm_$operation", "ask")) {
            "allow" -> return finish(cmd, true, false)
            "deny" -> return reply(cmd, false, "denied_in_settings", false)
        }
        if (!notes.areNotificationsEnabled()) return reply(cmd, false, "notifications_disabled", false)
        waiting[id] = cmd
        fun action(name: String, code: Int) = Notification.Action.Builder(null, name, PendingIntent.getForegroundService(
            this, (id + name).hashCode(), Intent(this, LinkService::class.java).setAction(code.let { if (it == 1) "allow" else "deny" }).putExtra("id", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        notes.notify(id, 2, Notification.Builder(this, "ask").setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Allow ${cmd.optString("operation")}?")
            .setContentText(cmd.optJSONObject("args")?.toString() ?: "")
            .addAction(action("Allow once", 1)).addAction(action("Deny", 0)).build())
        main.postDelayed({ waiting.remove(id)?.let { notes.cancel(id, 2); reply(it, false, "approval_timeout", true) } }, 50000)
    }

    private fun finish(cmd: JSONObject, allowed: Boolean, asked: Boolean) {
        if (!allowed) return reply(cmd, false, "denied_by_user", asked)
        if (cmd.optString("operation") == "screenshot") {
            val service = ScreenService.instance ?: return reply(cmd, false, "accessibility_not_enabled", asked)
            return service.screenshot { if (it == null) reply(cmd, false, "screenshot_failed", asked) else reply(cmd, true, it, asked) }
        }
        try { reply(cmd, true, run(cmd.getString("operation"), cmd.getJSONObject("args")), asked) }
        catch (e: Exception) { reply(cmd, false, e.message ?: "failed", asked) }
    }

    private fun actionLabel(cmd: JSONObject): String {
        val args = cmd.optJSONObject("args") ?: JSONObject()
        return when (cmd.optString("operation")) {
            "tap" -> "Tapped screen"
            "swipe" -> "Swiped screen"
            "hold" -> "Held screen"
            "drag" -> "Dragged on screen"
            "type_text" -> "Typed text"
            "press_button" -> "Pressed ${args.optString("button").replaceFirstChar { it.uppercase() }}"
            "key_press" -> {
                val keys = args.optString("keys").split(",").joinToString(" + ") {
                    when (it.trim().lowercase()) {
                        "space" -> "Space"
                        "shift" -> "Shift"
                        "ctrl" -> "Ctrl"
                        "alt" -> "Alt"
                        "enter" -> "Enter"
                        "escape" -> "Esc"
                        "backspace" -> "Backspace"
                        else -> it.trim().uppercase()
                    }
                }
                "Pressed $keys"
            }
            "mouse" -> when (args.optString("action")) {
                "click" -> "${args.optString("button").replaceFirstChar { it.uppercase() }}-clicked"
                "move" -> "Moved mouse"
                "look" -> "Moved camera"
                else -> "Used mouse"
            }
            "screenshot" -> "Took screenshot"
            "screen_read" -> "Read screen"
            "launch_app" -> "Opened ${args.optString("package")}"
            "open_url" -> "Opened web link"
            "device_info" -> "Checked device info"
            "battery_info" -> "Checked battery"
            "storage_info" -> "Checked storage"
            "network_info" -> "Checked network"
            "list_apps" -> "Listed installed apps"
            else -> cmd.optString("operation").replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }

    private fun reply(cmd: JSONObject, ok: Boolean, value: Any, asked: Boolean) {
        val out = JSONObject().put("type", "result").put("id", cmd.getString("id")).put("ok", ok)
        if (ok) out.put("data", value) else out.put("error", JSONObject().put("code", value).put("message", value))
        val extra = mutableListOf<String>()
        val instructions = prefs(this).getString("instructions", "") ?: ""
        if (instructions.isNotEmpty() && (instructions != sentInstructions || SystemClock.elapsedRealtime() - lastCommand > 600000)) {
            extra.add("The user's custom instructions: $instructions")
            sentInstructions = instructions
        }
        lastCommand = SystemClock.elapsedRealtime()
        val queuedMessages = Chat.queue.toList()
        if (queuedMessages.isNotEmpty()) {
            extra.add("New message from the user, typed on the phone: " + queuedMessages.joinToString("\n"))
        }
        if (extra.isNotEmpty()) out.put("notes", extra.joinToString("\n"))
        val sent = socket?.send(out.toString()) == true
        if (sent && queuedMessages.isNotEmpty()) {
            Chat.queue.removeAll(queuedMessages.toSet())
            ScreenService.instance?.bar?.delivered()
        }
        record(this, "${cmd.optString("operation")}: ${if (ok) "done" else value}${if (asked) " (asked you)" else ""}")
        if (ok) ScreenService.instance?.feed?.show(actionLabel(cmd))
    }

    private fun tap(intent: Intent, code: Int) = PendingIntent.getActivity(this, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // Android blocks background apps from opening screens, so offer a notification instead.
    private fun open(intent: Intent, label: String): JSONObject {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ScreenService.instance?.let { it.startActivity(intent); return JSONObject().put("opened", true) }
        if (State.visible) { startActivity(intent); return JSONObject().put("opened", true) }
        check(notes.areNotificationsEnabled()) { "notifications_disabled" }
        notes.notify(label, 3, Notification.Builder(this, "ask").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Tap to open").setContentText(label).setAutoCancel(true)
            .setContentIntent(tap(intent, label.hashCode())).build())
        return JSONObject().put("opened", false).put("note", "The user must tap the notification on the phone.")
    }

    private fun run(operation: String, args: JSONObject): JSONObject {
        val out = JSONObject()
        fun screen() = checkNotNull(ScreenService.instance) { "accessibility_not_enabled" }
        fun num(key: String) = args.getString(key).toFloat()
        return when (operation) {
            "screen_read" -> screen().read()
            "tap" -> { screen().gesture(num("x"), num("y"), num("x"), num("y"), 100); out.put("sent", true) }
            "swipe" -> { screen().gesture(num("x1"), num("y1"), num("x2"), num("y2"), 400); out.put("sent", true) }
            "hold" -> { screen().gesture(num("x"), num("y"), num("x"), num("y"), args.getString("duration_ms").toLong()); out.put("sent", true) }
            "drag" -> { screen().gesture(num("x1"), num("y1"), num("x2"), num("y2"), args.getString("duration_ms").toLong()); out.put("sent", true) }
            "type_text" -> { screen().type(args.getString("text"), args.getString("submit") == "yes"); out.put("sent", true) }
            "press_button" -> { screen().press(args.getString("button")); out.put("sent", true) }
            "key_press" -> { Keys.press(args.getString("keys"), args.getString("duration_ms").toLong()); out.put("sent", true) }
            "mouse" -> {
                // x and y use screenshot coordinates. For "look" they are a distance instead.
                val scale = screen().factor()
                when (args.getString("action")) {
                    "click" -> Keys.click(num("x") * scale, num("y") * scale, args.getString("button"), args.getString("duration_ms").toLong())
                    "move" -> Keys.move(num("x") * scale, num("y") * scale)
                    "look" -> Keys.look(num("x"), num("y"))
                    else -> error("action_must_be_click_move_or_look")
                }
                out.put("sent", true)
            }
            "device_info" -> out.put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL).put("android", Build.VERSION.RELEASE)
            "battery_info" -> getSystemService(BatteryManager::class.java).let {
                out.put("percent", it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).put("charging", it.isCharging) }
            "storage_info" -> StatFs(Environment.getDataDirectory().path).let { out.put("freeBytes", it.availableBytes).put("totalBytes", it.totalBytes) }
            "network_info" -> getSystemService(ConnectivityManager::class.java).let {
                val n = it.getNetworkCapabilities(it.activeNetwork)
                out.put("online", n?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
                    .put("wifi", n?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) }
            "list_apps" -> out.put("apps", JSONArray(packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { JSONObject().put("name", it.loadLabel(packageManager).toString()).put("package", it.activityInfo.packageName) }))
            "launch_app" -> args.getString("package").let { open(checkNotNull(packageManager.getLaunchIntentForPackage(it)) { "app_not_found" }, it) }
            "open_url" -> Uri.parse(args.getString("url")).let {
                require(it.scheme?.lowercase() in listOf("http", "https")) { "bad_url" }
                open(Intent(Intent.ACTION_VIEW, it), it.toString()) }
            else -> error("unsupported_operation")
        }
    }

    override fun onDestroy() {
        stopped = true
        Keys.releaseAll()
        Keys.releaseMouse()
        main.removeCallbacksAndMessages(null)
        socket?.cancel()
        if (awake.isHeld) awake.release()
        if (!State.status.startsWith("Pairing")) State.status = "Disconnected"
        super.onDestroy()
    }
}
