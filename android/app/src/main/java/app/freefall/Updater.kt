package app.freefall

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.concurrent.thread

// Downloads the newest APK from GitHub releases and installs it over this app.
object Updater {
    var status by mutableStateOf("")
    var url by mutableStateOf<String?>(null)
    private var busy = false
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient()

    private fun installedDigest(c: Context): String {
        val hash = MessageDigest.getInstance("SHA-256")
        java.io.File(c.applicationInfo.sourceDir).inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return "sha256:" + hash.digest().joinToString("") { "%02x".format(it) }
    }

    fun check(c: Context) {
        status = "Checking for app updates"
        thread {
            var found: String? = null
            val message = try {
                val request = Request.Builder().url("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").build()
                client.newCall(request).execute().use { response ->
                    check(response.isSuccessful)
                    val assets = JSONObject(response.body!!.string()).getJSONArray("assets")
                    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.first { it.getString("name") == "freefall.apk" }
                    if (apk.getString("digest") != installedDigest(c)) found = apk.getString("browser_download_url")
                }
                if (found == null) "App is up to date" else "A new app version is ready"
            } catch (e: Exception) {
                "Could not check for app updates"
            }
            main.post { url = found; status = message }
        }
    }

    fun install(c: Context) {
        val from = url ?: return
        if (busy) return
        if (!c.packageManager.canRequestPackageInstalls()) {
            status = "Allow installs from Freefall, then tap update again"
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
            return
        }
        busy = true
        status = "Downloading update"
        thread {
            try {
                val installer = c.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(c.packageName)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    client.newCall(Request.Builder().url(from).build()).execute().use { response ->
                        check(response.isSuccessful)
                        session.openWrite("freefall.apk", 0, -1).use { out ->
                            response.body!!.byteStream().copyTo(out)
                            session.fsync(out)
                        }
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    session.commit(PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java), flags).intentSender)
                }
                main.post { busy = false; status = "Installing update" }
            } catch (e: Exception) {
                main.post { busy = false; status = "Update failed: ${e.message}" }
            }
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (result != PackageInstaller.STATUS_SUCCESS) {
            Updater.status = "Update failed: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"
        }
    }
}
