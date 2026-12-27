package app.skinnylauncher

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.*
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * The page a computer or phone opens to put skins and videos on the TV. It exists only while "Add skins and videos" is on the screen,
 * and only for this home network. It answers only to its own address, so no website can send things to the TV through someone's browser.
 */
class PhoneLink(private val context: Context, private val shelf: SkinShelf, private val apps: List<App>, private val worn: () -> String, private val picture: (String) -> Bitmap?, private val changed: () -> Unit, private val added: (what: String, id: String) -> Unit) {
    @Volatile var status = ""; private set
    @Volatile private var failed = false
    private val pool = Executors.newFixedThreadPool(4)
    private val server: ServerSocket? = try { ServerSocket(8080) } catch (e: IOException) { try { ServerSocket(0) } catch (e: IOException) { null } }

    /** What to scan or type, or null when the TV is on no home network. */
    private val host: String? = server?.let { s -> homeAddress()?.let { "$it:${s.localPort}" } }
    val address: String? = host?.let { "http://$it" }

    init { server?.let { s -> thread(name = "phone") { try { while (true) { val c = s.accept(); pool.execute { serve(c) } } } catch (e: IOException) { /* closed */ } } } }

    fun close() { try { server?.close() } catch (e: IOException) { }; pool.shutdown() }

    private fun homeAddress(): String? = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .sortedBy { n -> listOf("eth", "wlan").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress

    private fun say(text: String, bad: Boolean = false) { status = text; failed = bad; changed() }

    private fun serve(socket: Socket): Unit = socket.use { s ->
        try {
            s.soTimeout = 30_000
            val input = BufferedInputStream(s.getInputStream(), 65_536)
            fun line(): String { val b = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == 10) return b.toString().trimEnd('\r'); if (b.length > 4000) throw IOException("line too long"); b.append(c.toChar()) } }
            val (method, target) = line().split(" ").let { if (it.size < 2) return else it[0] to it[1] }
            var length = -1L; var lines = 0; var asked = ""; var origin: String? = null
            while (true) { val h = line(); if (h.isEmpty()) break; if (++lines > 60) throw IOException("too many headers"); val v = h.substringAfter(':').trim(); when (h.substringBefore(':').lowercase()) { "content-length" -> length = v.toLongOrNull() ?: -1; "host" -> asked = v; "origin" -> origin = v } }
            fun answer(status: String, type: String, body: ByteArray) { s.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() } }
            fun json(o: JSONObject) = answer("200 OK", "application/json", o.toString().toByteArray())

            val path = target.substringBefore('?'); val name = Regex("[?&]name=([^&]*)").find(target)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
            if (asked != host || (origin != null && origin != address)) return answer("403 Forbidden", "text/plain; charset=utf-8", "Open the address exactly as the TV shows it.".toByteArray())
            when ("$method $path") {
                "GET /" -> answer("200 OK", "text/html; charset=utf-8", context.assets.open("phone.html").use { it.readBytes() })
                "GET /status" -> json(JSONObject().put("text", status).put("busy", busy).put("failed", failed)
                    .put("skins", JSONArray(shelf.ids().map { JSONObject().put("id", it).put("name", shelf.name(it)).put("on", it == worn()).put("own", it.startsWith("my/")).put("size", shelf.size(it)) }))
                    .put("tapes", JSONArray(shelf.tapes().map { JSONObject().put("id", it).put("name", it.removePrefix("own/").removeSuffix(".mp4")).put("own", true).put("size", shelf.size(it)) }))
                    .put("free", context.cacheDir.usableSpace).put("maxSkin", MAX_SKIN).put("maxVideo", MAX_VIDEO).put("maxVideos", MAX_VIDEOS))
                "GET /picture" -> {
                    val b = if (name in shelf.tapes()) shelf.still(name).takeIf { it.exists() }?.readBytes()
                        else if (name in shelf.ids()) picture(name)?.let { p -> java.io.ByteArrayOutputStream().also { p.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray() } else null
                    if (b != null) answer("200 OK", "image/jpeg", b) else answer("404 Not Found", "text/plain", "No picture".toByteArray())
                }
                "GET /apps" -> json(JSONObject().put("apps", JSONArray(apps.map { JSONArray(listOf(it.name, it.id)) })))
                "POST /skin", "POST /video" -> {
                    if (!begin()) return json(JSONObject().put("error", "The TV is still working on the last one"))
                    val skin = path.endsWith("/skin"); val file = File(context.cacheDir, "upload"); var handed = false
                    try {
                        if (!skin && shelf.tapes().size >= MAX_VIDEOS) throw SkinError("The TV has $MAX_VIDEOS videos already, and that is the most. Remove one first")
                        receive(input, length, file, if (skin) MAX_SKIN else MAX_VIDEO)
                        handed = true
                        thread(name = "install") { try { if (skin) addSkin(file, name) else addVideo(file, name) }
                            catch (e: Exception) { Log.w("phone", "cannot add $name", e); say((e as? SkinError)?.message ?: "That did not work", true) }
                            finally { file.delete(); busy = false; changed() } }
                        json(JSONObject().put("ok", true))
                    } catch (e: SkinError) { say(e.message!!, true); json(JSONObject().put("error", e.message)) }
                    finally { if (!handed) { file.delete(); busy = false; if (status.startsWith("Receiving")) say("The sending was interrupted", true) } }
                }
                "POST /remove" -> { val gone = shelf.remove(name); if (gone) added("gone", name); json(JSONObject().put("ok", gone)) }
                else -> answer("404 Not Found", "text/plain", "Not here".toByteArray())
            }
        } catch (e: IOException) { Log.i("phone", "connection ended: $e") } catch (e: IllegalArgumentException) { Log.i("phone", "bad request: $e") }
    }

    private fun receive(input: InputStream, length: Long, to: File, most: Long) {
        if (length <= 0) throw SkinError("The file is empty")
        if (length > most) throw SkinError("The file is too big: ${most shr 20} MB is the most")
        if (context.cacheDir.usableSpace - length < KEEP_FREE) throw SkinError("The TV is too full for that: ${KEEP_FREE shr 20} MB has to stay free")
        var got = 0L; var shown = -1L; val b = ByteArray(65_536)
        to.outputStream().use { o ->
            while (got < length) {
                val n = input.read(b, 0, minOf(b.size.toLong(), length - got).toInt()); if (n < 0) throw IOException("the sender stopped")
                o.write(b, 0, n); got += n
                if (got * 100 / length != shown) { shown = got * 100 / length; say("Receiving $shown %") }
            }
        }
    }

    private fun addVideo(file: File, name: String) {
        val clean = shelf.cleanName(name.substringBeforeLast('.'), "Video"); val made = File(context.cacheDir, "tape.mp4")
        try { tape(file, made); val id = shelf.addTape(made, clean); say("\"$clean\" is ready"); added("tape", id) } finally { made.delete(); TapeMaker.still(made).delete() }
    }

    private fun tape(from: File, to: File) = makeTape(from, to) { say(it) }

    private fun addSkin(zip: File, name: String) { say("Checking the skin"); val (id, title) = unpackSkin(context, shelf, zip, name) { say(it) }; say("\"$title\" is ready"); added("skin", id) }

    companion object {
        /** One at a time, even when the page was closed and opened again while the TV is still making a tape. */
        @Volatile var busy = false
        /** True when nothing else was going on. Whoever gets it sets [busy] to false in the end. */
        fun begin() = synchronized(this) { !busy.also { busy = true } }
    }
}

// TVs are small. Two minutes of video from a phone fit in 300 MB, and only its tape of about 20 MB stays
const val MAX_SKIN = 25L shl 20; private const val MAX_VIDEO = 300L shl 20; private const val MAX_VIDEOS = 5; const val KEEP_FREE = 500L shl 20

private fun makeTape(from: File, to: File, say: (String) -> Unit) { say("Making a tape"); var shown = -1; TapeMaker.make(from, to) { val p = (it * 100).toInt(); if (p != shown) { shown = p; say("Making a tape $p %") } } }

/** Unpacks next to the real skins, checks everything, and only then puts it in place. Gives its id and its name. */
fun unpackSkin(context: Context, shelf: SkinShelf, zip: File, name: String, say: (String) -> Unit): Pair<String, String> {
    val temp = File(context.getExternalFilesDir(null) ?: throw SkinError("The TV's storage is not ready"), "new-skin"); temp.deleteRecursively(); temp.mkdirs()
    try {
        var folder = ""; var total = 0L; var count = 0
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break; val parts = e.name.replace('\\', '/').split('/').filter { it.isNotEmpty() }
                if (e.isDirectory || parts.isEmpty() || parts[0] == "__MACOSX" || parts.last().startsWith(".")) continue
                if (parts.size > 2) throw SkinError("\"${e.name}\": a skin has no folders inside it")
                val f = if (parts.size == 2) parts[0] else ""; if (count == 0) folder = f else if (f != folder) throw SkinError("\"${e.name}\": a skin has no folders inside it")
                if (!Regex("[A-Za-z0-9 _-][A-Za-z0-9 ._-]*").matches(parts.last())) throw SkinError("\"${parts.last()}\": use only letters, digits, spaces, . - and _ in file names")
                if (++count > 200) throw SkinError("The skin has too many files")
                File(temp, parts.last()).outputStream().use { o -> val b = ByteArray(65_536); while (true) { val n = z.read(b); if (n < 0) break; total += n; if (total > MAX_SKIN || temp.usableSpace < KEEP_FREE) throw SkinError("The skin is too big for this TV"); o.write(b, 0, n) } }
            }
        }
        val file = File(temp, "skin.json"); if (!file.exists()) throw SkinError("There is no skin.json in that file, so it is not a skin")
        val skin = Skin.parse(file.readText())
        skin.files.forEach { if (!File(temp, it).exists()) throw SkinError("The file \"$it\" is not in the skin") }
        // a normal video in a skin becomes a tape here, so skin makers need no special tools
        for (v in skin.videos) { val f = File(temp, v); if (!TapeMaker.isTape(f)) { val made = File(temp, "tape-in-progress"); makeTape(f, made, say); TapeMaker.still(made).delete(); if (!made.renameTo(f)) throw IOException("cannot replace $v") } }
        val id = shelf.addSkin(temp, shelf.cleanName(folder.ifEmpty { name.substringBeforeLast('.') }, "skin"))
        return id to skin.name
    } catch (e: java.util.zip.ZipException) { throw SkinError("That is not a zip file the TV can open") } finally { temp.deleteRecursively() }
}
