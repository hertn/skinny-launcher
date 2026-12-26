package app.skinnylauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Newer versions of skins that came from the skin library. Only looks while Settings is open, at most once an hour, and installs nothing by itself. */
object SkinUpdates {
    /** The file the library puts in a download: which skin it is. */
    const val STAMP = "library.json"
    /** Skins on this TV that have something newer, by their id here. Only used on the main thread, like [text]. */
    var found = emptyMap<String, JSONObject>(); private set
    /** What goes on during an update, or what went wrong. */
    var text = ""; private set
    var changed: () -> Unit = {}
    /** A skin was replaced. */
    var replaced: (String) -> Unit = {}
    private val main = Handler(Looper.getMainLooper()); private var lookedAt = 0L

    private fun stamps(shelf: SkinShelf) = shelf.mine().mapNotNull { id -> val f = shelf.file(id, STAMP); try { if (f.exists()) id to (JSONObject(f.readText()).optString("skin") to JSONObject(shelf.file(id, "skin.json").readText()).optString("version")) else null } catch (e: IOException) { null } catch (e: JSONException) { null } }.toMap()

    fun look(shelf: SkinShelf) {
        val now = SystemClock.elapsedRealtime(); if (lookedAt > 0 && now - lookedAt < 3_600_000) return
        lookedAt = now
        thread(name = "skin updates") {
            try {
                val here = stamps(shelf); if (here.isEmpty()) return@thread
                val c = open(LIBRARY + "skins.json"); val new = newerSkins(JSONArray(c.inputStream.use { it.readBytes().decodeToString() }), here)
                main.post { found = new; changed() }
            } catch (e: IOException) { Log.w("skin", "the library does not answer", e); main.post { lookedAt = 0 } } catch (e: JSONException) { Log.w("skin", "cannot read the library", e) }
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 20_000; setRequestProperty("User-Agent", "SkinnyLauncher"); if (responseCode != 200) throw IOException("$url answered $responseCode") }

    /** Gets all of them, one after the other. A skin that fails stays as it was. */
    fun install(context: Context, shelf: SkinShelf) {
        val todo = found; if (todo.isEmpty() || !PhoneLink.begin()) return
        text = "Getting it"; changed()
        thread(name = "skin update") {
            var wrong = ""
            for ((id, entry) in todo) {
                val zip = File(context.cacheDir, "skin-update.zip")
                try {
                    if (!shelf.file(id, "skin.json").exists()) { main.post { found = found - id }; continue }   // removed in the meantime
                    pack(entry, id.removePrefix("my/"), zip); unpackSkin(context, shelf, zip, id.removePrefix("my/")) { t -> main.post { text = t; changed() } }
                    main.post { found = found - id; replaced(id) }
                } catch (e: SkinError) { Log.w("skin", "cannot update $id", e); wrong = if (e.message.orEmpty().let { "not something a skin" in it || "must be one of" in it }) "Update the launcher first" else "Failed, try again"
                } catch (e: Exception) { Log.w("skin", "cannot update $id", e); wrong = "Failed, try again" }
                finally { zip.delete() }
            }
            PhoneLink.busy = false; main.post { text = wrong; changed() }
        }
    }

    /** The same zip the library page makes. */
    private fun pack(entry: JSONObject, folder: String, to: File) {
        fun safe(p: String) = p.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val path = entry.optString("path"); val base = "https://raw.githubusercontent.com/" + entry.getString("repo") + "/" + entry.getString("sha") + "/" + (if (path.isEmpty()) "" else safe(path) + "/")
        val files = entry.getJSONArray("files"); var total = 0L
        ZipOutputStream(to.outputStream().buffered()).use { z ->
            for (i in 0 until files.length()) {
                val f = files.getString(i); z.putNextEntry(ZipEntry("$folder/$f"))
                open(base + safe(f)).inputStream.use { s -> val b = ByteArray(65_536); while (true) { val n = s.read(b); if (n < 0) break; total += n; if (total > MAX_SKIN) throw IOException("bigger than a skin can be"); z.write(b, 0, n) } }
                z.closeEntry()
            }
            z.putNextEntry(ZipEntry("$folder/$STAMP")); z.write(JSONObject().put("skin", idOf(entry)).toString().toByteArray()); z.closeEntry()
        }
    }
}

private fun idOf(o: JSONObject) = (o.getString("repo") + o.optString("path").let { if (it.isEmpty()) "" else "/$it" }).lowercase()

/** [here]: for the skins on this TV that came from the library, which one it is there and its version. */
fun newerSkins(list: JSONArray, here: Map<String, Pair<String, String>>): Map<String, JSONObject> {
    val there = (0 until list.length()).map { list.getJSONObject(it) }.associateBy { idOf(it) }
    return here.mapNotNull { (id, skin) -> there[skin.first]?.takeIf { newer(it.optString("version"), skin.second) }?.let { id to it } }.toMap()
}
