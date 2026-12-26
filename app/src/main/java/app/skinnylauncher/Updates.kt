package app.skinnylauncher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONException
import org.json.JSONObject

const val PROJECT = "https://github.com/hertn/skinny-launcher"
const val LIBRARY = "https://hertn.github.io/skinny-launcher-skins/"

/** Looks for a new version on GitHub, only when About is opened. Android itself asks before installing, and refuses an app signed by anyone else. */
object Updates {
    var text = ""; private set
    var changed: () -> Unit = {}
    private var apk: String? = null; private var busy = false
    private val main = Handler(Looper.getMainLooper())

    fun version(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    private fun say(t: String) { main.post { text = t; changed() } }
    private fun work(failed: String, job: () -> Unit) {
        if (busy) return
        busy = true
        thread(name = "update") {
            try { job() } catch (e: IOException) { Log.w("update", failed, e); say(failed) } catch (e: JSONException) { Log.w("update", failed, e); say(failed) }
            finally { main.post { busy = false } }
        }
    }
    private fun get(url: String) = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 20_000; setRequestProperty("User-Agent", "SkinnyLauncher") }

    /** OK on the line: install when something was found, otherwise look again. */
    fun press(context: Context) { if (apk == null) check(context) else install(context.applicationContext) }

    fun check(context: Context) {
        val mine = version(context); apk = null; say("Checking")
        work("No answer from GitHub") {
            val c = get("https://api.github.com/repos/hertn/skinny-launcher/releases/latest")
            if (c.responseCode == 404) return@work say("None yet")
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            val o = JSONObject(c.inputStream.use { it.readBytes().decodeToString() }); val tag = o.getString("tag_name"); val files = o.getJSONArray("assets")
            val url = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }?.getString("browser_download_url")
            if (url != null && newer(tag, mine)) { apk = url; say("Get ${tag.removePrefix("v")}") } else say("Up to date")
        }
    }

    private fun install(context: Context) = work("Failed, try again") {
        val c = get(apk!!); if (c.responseCode != 200) throw IOException("download answered ${c.responseCode}")
        val total = c.contentLengthLong; val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        try {
            installer.openSession(id).use { s ->
                s.openWrite("update.apk", 0, total).use { out ->
                    c.inputStream.use { input ->
                        val b = ByteArray(65_536); var got = 0L; var shown = -1L
                        while (true) { val n = input.read(b); if (n < 0) break; out.write(b, 0, n); got += n; if (total > 0 && got * 100 / total != shown) { shown = got * 100 / total; say("$shown %") } }
                        if (total > 0 && got != total) throw IOException("the download was cut off")
                    }
                    s.fsync(out)
                }
                s.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateAnswer::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)).intentSender)
            }
            say("Installing")
        } catch (e: IOException) { installer.abandonSession(id); throw e }
    }

    fun answered(context: Context, i: Intent) {
        when (val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> @Suppress("DEPRECATION") i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> say("Up to date")
            else -> { Log.w("update", "not installed: $status ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"); say("Not installed") }
        }
    }
}

/** "v1.10" is newer than "1.9.2". */
fun newer(there: String, here: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(there); val b = parts(here)
    for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
    return false
}

/** Private to this app, so no other app can pretend to be Android's installer. */
class UpdateAnswer : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = Updates.answered(context, intent) }
