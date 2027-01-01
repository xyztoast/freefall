package app.freefall

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    override fun onStart() { super.onStart(); State.visible = true }
    override fun onStop() { State.visible = false; super.onStop() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        checkFeatureUpdates()
        Updater.check(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            val context = LocalContext.current
            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) { Surface(Modifier.fillMaxSize()) { App() } }
        }
    }

    private fun link() = Intent(this, LinkService::class.java)

    private fun checkFeatureUpdates() {
        val store = prefs(this)
        val url = store.getString("url", null)?.trimEnd('/')?.takeIf { it.startsWith("https://") }
        if (url == null) {
            State.featureStatus = "Pair a Worker to check for updates"
            return
        }
        State.featureStatus = "Checking…"
        thread {
            try {
                val request = Request.Builder().url("$url/features").get().build()
                OkHttpClient().newCall(request).execute().use { response ->
                    check(response.isSuccessful) { "Feature check failed (${response.code})" }
                    val manifest = JSONObject(response.body!!.string())
                    val version = manifest.getInt("version")
                    val cached = store.getInt("feature_version", 0)
                    val status = if (version > cached) "New functionality downloaded" else "Up to date"
                    store.edit()
                        .putString("feature_manifest", manifest.toString())
                        .putInt("feature_version", version)
                        .putString("feature_status", status)
                        .apply()
                    runOnUiThread { State.featureStatus = status }
                }
            } catch (e: Exception) {
                val status = if (store.getString("feature_manifest", null) != null) {
                    "Update check failed; saved manifest retained"
                } else {
                    "Could not check for updates"
                }
                store.edit().putString("feature_status", status).apply()
                runOnUiThread { State.featureStatus = status }
            }
        }
    }

    private fun pair(url: String, code: String, onPaired: () -> Unit) {
        if (!url.startsWith("https://")) { State.status = "Address must start with https://"; return }
        State.status = "Pairing"
        thread {
            try {
                val body = JSONObject().put("code", code).toString().toRequestBody("application/json".toMediaType())
                OkHttpClient().newCall(Request.Builder().url("$url/pair").post(body).build()).execute().use {
                    check(it.isSuccessful) { "Code wrong or expired" }
                    Vault.save(this, JSONObject(it.body!!.string()).getString("token"))
                }
                prefs(this).edit().putString("url", url).putBoolean("wanted", true).apply()
                runOnUiThread {
                    onPaired()
                    stopService(link())
                    startForegroundService(link())
                }
            } catch (e: Exception) { runOnUiThread { State.status = "Pairing failed: ${e.message}" } }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun App() {
        var tab by remember { mutableIntStateOf(0) }
        val store = prefs(this)
        var url by remember { mutableStateOf(store.getString("url", "") ?: "") }
        var code by remember { mutableStateOf("") }
        var paired by remember { mutableStateOf(Vault.load(this@MainActivity) != null) }
        val capabilityChoices = remember {
            mutableStateMapOf<String, String>().apply {
                ACTIONS.forEach { (id, _) -> put(id, store.getString("perm_$id", "ask") ?: "ask") }
            }
        }
        Column(Modifier.safeDrawingPadding()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                listOf("Connection", "Capabilities", "Activity", "Settings").forEachIndexed { i, name ->
                    Tab(tab == i, { tab = i }, text = { Text(name) })
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (Updater.url != null) {
                    Text(Updater.status)
                    Button({ Updater.install(this@MainActivity) }) { Text("Update app") }
                }
                when (tab) {
                    0 -> {
                        Text(State.status, style = MaterialTheme.typography.titleLarge)
                        store.getString("url", null)?.let { Text("Worker: $it") }
                        OutlinedTextField(url, { url = it }, label = { Text("Worker URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            code, { code = it.filter(Char::isDigit).take(8) },
                            label = { Text("Pairing code") }, singleLine = true,
                            enabled = !paired, modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { pair(url.trim().trimEnd('/'), code.trim()) { paired = true; code = "" } },
                            enabled = !paired && code.length == 8
                        ) { Text(if (paired) "Already paired" else "Pair") }
                        OutlinedButton({ store.edit().putBoolean("wanted", true).apply(); startForegroundService(link()) }) { Text("Connect") }
                        OutlinedButton({ store.edit().putBoolean("wanted", false).apply(); stopService(link()) }) { Text("Disconnect") }
                    }
                    1 -> {
                        Text("Choose what the AI can do.")
                        OutlinedButton({ startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Turn on screen control") }
                        Text("Set every capability to:")
                        SingleChoiceSegmentedButtonRow(Modifier.wrapContentWidth()) {
                            listOf("deny" to "Deny", "ask" to "Always ask", "allow" to "Always allow").forEachIndexed { i, (value, label) ->
                                SegmentedButton(
                                    selected = ACTIONS.all { (id, _) -> capabilityChoices[id] == value },
                                    onClick = {
                                        ACTIONS.forEach { (id, _) -> capabilityChoices[id] = value }
                                        store.edit().apply {
                                            ACTIONS.forEach { (id, _) -> putString("perm_$id", value) }
                                        }.apply()
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                                    icon = {},
                                ) { Text(label, maxLines = 1, fontSize = 12.sp) }
                            }
                        }
                        HorizontalDivider()
                        ACTIONS.forEach { (id, name) ->
                            val choice = capabilityChoices[id] ?: "ask"
                            Text(name)
                            SingleChoiceSegmentedButtonRow(Modifier.wrapContentWidth()) {
                                listOf("deny" to "Deny", "ask" to "Always ask", "allow" to "Always allow").forEachIndexed { i, (value, label) ->
                                    SegmentedButton(
                                        selected = choice == value,
                                        onClick = {
                                            capabilityChoices[id] = value
                                            store.edit().putString("perm_$id", value).apply()
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                                        icon = {},
                                    ) { Text(label, maxLines = 1, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    2 -> {
                        State.version
                        val list = history(this@MainActivity)
                        if (list.length() == 0) Text("No actions yet.")
                        for (i in 0 until list.length()) { Text(list.getString(i)); HorizontalDivider() }
                    }
                    else -> {
                        Text("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
                        Text("Feature updates: ${State.featureStatus}")
                        OutlinedButton({ checkFeatureUpdates() }) { Text("Check for feature updates") }
                        Text("App updates: ${Updater.status}")
                        OutlinedButton({ Updater.check(applicationContext) }) { Text("Check for app updates") }
                        Text("Notifications are needed for approvals and for opening things in the background.")
                        var bar by remember { mutableStateOf(store.getBoolean("bar", true)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Floating bar (needs screen control)", Modifier.weight(1f))
                            Switch(bar, {
                                bar = it; store.edit().putBoolean("bar", it).apply()
                                ScreenService.instance?.bar?.let { b -> if (it) b.show() else b.remove() }
                            })
                        }
                        var feedEnabled by remember { mutableStateOf(store.getBoolean("feed_enabled", true)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("AI action messages", Modifier.weight(1f))
                            Switch(feedEnabled, {
                                feedEnabled = it
                                store.edit().putBoolean("feed_enabled", it).apply()
                            })
                        }
                        Text("Action message corner")
                        var feedCorner by remember { mutableStateOf(store.getString("feed_corner", "bottom_right") ?: "bottom_right") }
                        SingleChoiceSegmentedButtonRow(Modifier.wrapContentWidth()) {
                            listOf("top_left" to "top left", "top_right" to "top right",
                                "bottom_left" to "bottom left", "bottom_right" to "bottom right")
                                .forEachIndexed { i, (value, label) ->
                                    SegmentedButton(
                                        selected = feedCorner == value,
                                        onClick = {
                                            feedCorner = value
                                            store.edit().putString("feed_corner", value).apply()
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(i, 4),
                                        icon = {},
                                    ) { Text(label, maxLines = 1, fontSize = 10.sp) }
                                }
                        }
                        var feedDuration by remember { mutableIntStateOf(store.getInt("feed_duration", 5).coerceIn(1, 30)) }
                        Text("Message duration: ${feedDuration}s")
                        Slider(feedDuration.toFloat(), {
                            feedDuration = it.toInt().coerceIn(1, 30)
                            store.edit().putInt("feed_duration", feedDuration).apply()
                        }, valueRange = 1f..30f, steps = 28)
                        var instructions by remember { mutableStateOf(store.getString("instructions", "") ?: "") }
                        OutlinedTextField(instructions, { instructions = it; store.edit().putString("instructions", it).apply() },
                            label = { Text("Custom instructions") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                        OutlinedButton({ startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Battery settings") }
                        var size by remember { mutableIntStateOf(store.getInt("cursor_size", 28)) }
                        Text("Cursor size: $size")
                        Slider(size.toFloat(), { size = it.toInt(); store.edit().putInt("cursor_size", size).apply() }, valueRange = 12f..64f)
                        var color by remember { mutableStateOf(store.getString("cursor_color", "#AAC7FF")) }
                        Text("Cursor color")
                        listOf("#AAC7FF" to "Blue", "#FFFFFF" to "White", "#FF5252" to "Red", "#69F0AE" to "Green").forEach { (hex, name) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(color == hex, { color = hex; store.edit().putString("cursor_color", hex).apply() })
                                Text(name)
                            }
                        }
                        OutlinedButton({
                            stopService(link())
                            store.edit().clear().apply()
                            url = ""
                            code = ""
                            paired = false
                            capabilityChoices.clear()
                            ACTIONS.forEach { (id, _) -> capabilityChoices[id] = "ask" }
                            State.status = "Disconnected"
                        }) { Text("Forget this Worker") }
                    }
                }
            }
        }
    }
}
