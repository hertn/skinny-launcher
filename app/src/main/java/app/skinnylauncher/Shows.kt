package app.skinnylauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.net.Uri
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Something an app offers on the home screen: a film, a series, a video. Some apps, such as Stremio, add a wide picture without words ([wide]) and the title in its own lettering ([logo]) to the poster. */
class Show(val app: String, val section: String, val title: String, val about: String, val picture: String, val link: String, val shape: Float, private val wide: String = "", private val logo: String = "") {
    /** The same show with its wide picture, for the whole screen. */
    val full: Show? by lazy { if (wide.isEmpty() || shape >= 1.2f) null else Show(app, section, title, about, wide, link, 16 / 9f).also { it.lettering = letters; it.isFull = true } }
    private val letters by lazy { if (logo.isEmpty()) null else Show(app, section, title, "", logo, link, 16 / 9f) }
    /** The picture of the title. */
    var lettering: Show? = null; private set
    var isFull = false; private set
}

/** What the shelf shows behind the apps. [frost] is the same picture blurred, for the glass. */
class Poster(val key: String, val picture: Bitmap?, val frost: Bitmap, val title: String, val about: String = "", val index: Int = 0, val count: Int = 0, val row: List<Show> = emptyList(), val logo: Bitmap? = null, val bare: Boolean = false) {
    // logo: the title as a picture; bare: a wide picture without the title in it
}

/** The shows that apps put in the TV's own list for home screens. Reading them needs the user's permission. */
class Shows(private val context: Context) {
    fun allowed() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Slow: call off the main thread. Everything each app offers, with how much it matters. */
    fun load(): Map<String, List<Pair<Int, Show>>> {
        if (!allowed()) return emptyMap()
        val found = ArrayList<Pair<Int, Show>>(); val names = HashMap<String, String>()
        try {
            context.contentResolver.query(TvContract.Channels.CONTENT_URI, arrayOf("_id", "display_name"), null, null, null)?.use { c -> while (c.moveToNext()) names[c.getString(0) ?: continue] = c.getString(1) ?: "" }
            // the TV refuses any filter from normal apps, so everything is read and sorted here
            context.contentResolver.query(TvContract.PreviewPrograms.CONTENT_URI, null, null, null, null)?.use { c ->
                fun Cursor.text(name: String): String { val i = getColumnIndex(name); return if (i < 0) "" else getString(i) ?: "" }
                while (c.moveToNext() && found.size < 2000) {
                    val title = c.text("title"); val episode = c.text("episode_title"); val picture = c.text("poster_art_uri").ifEmpty { c.text("thumbnail_uri") }; val link = c.text("intent_uri"); val film = film(link, picture)
                    if (title.isEmpty() || picture.isEmpty() || link.isEmpty()) continue
                    found += (c.text("weight").toIntOrNull() ?: 0) to Show(c.text("package_name"), names[c.text("channel_id")] ?: "", title, listOf(episode, c.text("short_description")).filter { it.isNotEmpty() && it != title }.joinToString("  ·  "), picture, link, SHAPES.getOrElse(c.text("poster_art_aspect_ratio").toIntOrNull() ?: 0) { 16 / 9f }, c.text("thumbnail_uri").takeIf { it != picture }.orEmpty().ifEmpty { film?.let { "$STREMIO/background/medium/$it/img" } ?: "" }, c.text("logo_uri").ifEmpty { film?.let { "$STREMIO/logo/medium/$it/img" } ?: "" })
                }
            }
        } catch (e: RuntimeException) { Log.w("shows", "the TV's list cannot be read", e) }   // some TVs have no such list, or a broken one
        return found.groupBy { it.second.app }
    }

    /** Slow. The picture of a show, not bigger than it needs to be, or null when it cannot be had. */
    fun picture(address: String): Bitmap? = try {
        val bytes = if (address.startsWith("http://") || address.startsWith("https://")) fetch(address) else if (address.startsWith("content://") || address.startsWith("android.resource://")) context.contentResolver.openInputStream(Uri.parse(address))?.use { it.limited() } else null
        bytes?.let { b ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
            o.inSampleSize = 1; while (o.outWidth / (o.inSampleSize * 2) >= 1200) o.inSampleSize *= 2
            o.inJustDecodeBounds = false; o.inPreferredConfig = Bitmap.Config.RGB_565; BitmapFactory.decodeByteArray(b, 0, b.size, o)   // half the memory
        }
    } catch (e: IOException) { Log.i("shows", "no picture: $e"); null } catch (e: RuntimeException) { Log.i("shows", "no picture: $e"); null }

    private fun fetch(address: String): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection; c.connectTimeout = 5000; c.readTimeout = 8000
        return try { c.inputStream.use { it.limited() } } finally { c.disconnect() }
    }

    private val lists = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Pair<Int, Show>>>>()
    /** Slow. Stremio puts only the user's own titles in the TV's list; what is popular and new comes from its public catalog. Only fetched once the user picks such a row. Empty when it cannot be had. */
    fun discover(app: String, row: String?): List<Pair<Int, Show>> {
        val type = DISCOVER[row ?: return emptyList()] ?: return emptyList(); val key = "$app $row"; val old = lists[key]; val now = System.currentTimeMillis()
        if (fresh(app, row)) return old!!.second
        fun failed(e: Exception): List<Pair<Int, Show>> { Log.i("shows", "no list: $e"); val kept = old?.second ?: emptyList(); lists[key] = now - KEEP + 5 * 60_000 to kept; return kept }   // not again for five minutes
        return try { catalog(app, row, type, String(fetch("https://v3-cinemeta.strem.io/catalog/$type/top.json")), now).also { lists[key] = now to it } }
        catch (e: IOException) { failed(e) } catch (e: org.json.JSONException) { failed(e) }
    }
    /** The list is here already, so [discover] is quick. */
    fun fresh(app: String, row: String?) = lists["$app $row"]?.let { System.currentTimeMillis() - it.first < KEEP } == true

    private fun java.io.InputStream.limited(): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(32_768)
        while (true) { val n = read(b); if (n < 0) return out.toByteArray(); out.write(b, 0, n); if (out.size() > 12 shl 20) throw IOException("too big") }
    }

    /** The link comes from another app, so it may open only that app and is given no rights of ours. */
    fun open(show: Show): Intent? = try {
        Intent.parseUri(show.link, Intent.URI_INTENT_SCHEME).takeIf { it.component == null || it.component!!.packageName == show.app }?.apply {
            selector = null; clipData = null; setPackage(show.app); flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    } catch (e: java.net.URISyntaxException) { null }

    companion object { const val PERMISSION = "android.permission.READ_TV_LISTINGS"; const val MOST = 10
        private const val KEEP = 6 * 3600_000L
        /** The rows of Stremio's Discover page, and what they are made of. */
        private val DISCOVER = linkedMapOf("Popular films" to "movie", "Popular series" to "series", "New films" to "movie", "New series" to "series")
        fun discoverRows(app: String): Collection<String> = if (".stremio" in app) DISCOVER.keys else emptyList()
        /** The catalog in its own order, without what is not out yet. New is what came out in the last half year. */
        fun catalog(app: String, row: String, type: String, json: String, now: Long): List<Pair<Int, Show>> {
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }; val today = day.format(now); val from = if (row.startsWith("New")) day.format(now - 183L * 24 * 3600_000) else ""
            val all = org.json.JSONObject(json).getJSONArray("metas")
            return (0 until all.length()).map { all.getJSONObject(it) }.filter { m -> m.optString("released").take(10).let { it.length == 10 && it <= today && it >= from } && Regex("tt\\d+").matches(m.optString("id")) && m.optString("name").isNotEmpty() }
                .take(MOST).mapIndexed { i, m -> val id = m.getString("id"); (MOST - i) to Show(app, row, m.getString("name"), "", "$STREMIO/poster/small/$id/img", "stremio:///detail/$type/$id", 2 / 3f, "$STREMIO/background/medium/$id/img", "$STREMIO/logo/medium/$id/img") }
        }
        private const val STREMIO = "https://images.metahub.space"
        /** Stremio leaves out the wide picture when an add-on puts something before the film's number, as in "ukxmastt0096657". The number is still in the link or the poster. */
        fun film(link: String, poster: String) = if (link.startsWith("stremio:") || "scheme=stremio;" in link) Regex("tt\\d{7,10}(?!\\d)").let { (it.find(link) ?: it.find(poster))?.value } else null
        /** What the shelf shows of one app: the row the user picked, or everything when there is no such row (any more). */
        fun chosen(all: List<Pair<Int, Show>>, row: String?) = all.filter { it.second.section == row }.ifEmpty { onlyPosters(all) { it.second.shape } }
            .groupBy { it.second.section }.values.flatMap { s -> s.sortedByDescending { it.first }.map { it.second }.distinctBy { it.title + it.about }.take(MOST) }.take(3 * MOST)
        /** Some apps mix real posters with screenshots of episodes and pictures of whole libraries. Then only the posters are kept, unless they are the odd ones out. */
        fun <T> onlyPosters(all: List<T>, shape: (T) -> Float): List<T> { val posters = all.filter { shape(it) < 1.2f }; return if (posters.isNotEmpty() && posters.size * 3 >= all.size) posters else all }
        /** Android's own list of poster shapes, by number. */
        val SHAPES = listOf(16 / 9f, 3 / 2f, 4 / 3f, 1f, 2 / 3f, 1 / 1.441f) }
}

/** The pictures of shows, kept small in memory and on the TV, because some apps take seconds to hand one over. */
class Art(context: Context, private val shows: Shows, private val ready: () -> Unit) {
    private val dir = java.io.File(context.cacheDir, "art"); private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val memory = object : android.util.LruCache<String, Bitmap>(24 shl 20) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    private val busy = java.util.Collections.synchronizedSet(HashSet<String>()); private val failed = java.util.Collections.synchronizedSet(HashSet<String>())

    init { pool.execute { val old = System.currentTimeMillis() - 14L * 24 * 3600 * 1000; dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEachIndexed { i, f -> if (i >= 200 || f.lastModified() < old) f.delete() } } }

    fun get(show: Show): Bitmap? = memory.get(show.picture)
    fun hopeless(show: Show) = show.picture in failed
    /** Another try for pictures that could not be had, such as when the network was not up yet. */
    fun forgive() = failed.clear()
    fun close() { pool.shutdownNow() }

    fun want(list: List<Show>) { for (s in list) if (get(s) == null && !hopeless(s) && busy.add(s.picture)) try { pool.execute { try { if (load(s) == null) failed += s.picture } finally { busy -= s.picture }; ready() } } catch (e: java.util.concurrent.RejectedExecutionException) { } }

    private fun load(show: Show): Bitmap? {
        val name = java.security.MessageDigest.getInstance("SHA-1").digest("$CARD ${show.picture}".toByteArray()).joinToString("") { "%02x".format(it) }; val file = java.io.File(dir, name)
        val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val b = (if (file.exists()) BitmapFactory.decodeFile(file.path, o) else null) ?: shows.picture(show.picture)?.let { full -> shrink(full).also { if (it !== full) full.recycle() } }?.also { save(it, file) } ?: return null
        memory.put(show.picture, b); return b
    }
    /** Big wide artwork can fill the screen; everything else is only ever seen as a card. */
    private fun shrink(b: Bitmap): Bitmap {
        val k = if (isBig(b)) 1280f / b.width else CARD / b.height; if (k >= 1) return b
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }
    private fun save(b: Bitmap, file: java.io.File) = try { dir.mkdirs(); if (dir.usableSpace > 200L shl 20) { val part = java.io.File(file.path + ".part"); part.outputStream().use { b.compress(if (b.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, it) }; part.renameTo(file) }; Unit } catch (e: IOException) { Log.i("shows", "not kept: $e"); Unit }
    companion object { private const val CARD = 620f; fun isBig(b: Bitmap) = b.width >= 1200 && b.width > b.height * 1.5f }
}

/** Without the see-through edges, so it can be lined up. */
fun trimmed(b: Bitmap): Bitmap {
    val w = b.width; val h = b.height; val a = IntArray(w * h); b.getPixels(a, 0, w, 0, 0, w, h); var l = w; var t = h; var r = -1; var u = -1
    for (y in 0 until h) for (x in 0 until w) if (a[y * w + x] ushr 24 > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; u = y }
    return if (r < l) b else Bitmap.createBitmap(b, l, t, r - l + 1, u - t + 1)
}

/** For an app with nothing to show: a soft glow in the colours of its own logo, tiny like the frosted wallpaper. */
fun glow(from: Bitmap?): Bitmap {
    val strength = FloatArray(12); val sums = Array(12) { FloatArray(3) }; val hsv = FloatArray(3)
    if (from != null) for (y in 2 until from.height step 5) for (x in 2 until from.width step 5) {
        val c = from.getPixel(x, y); android.graphics.Color.colorToHSV(c, hsv); val k = hsv[1] * hsv[1] * hsv[2]; if (hsv[1] < .35f || hsv[2] < .3f) continue
        val i = (hsv[0] / 30).toInt() % 12; strength[i] += k; sums[i][0] += (c shr 16 and 255) * k; sums[i][1] += (c shr 8 and 255) * k; sums[i][2] += (c and 255) * k
    }
    val best = strength.indices.maxByOrNull { strength[it] }!!; val plain = floatArrayOf(96f, 108f, 132f)
    // calmer than the logo itself: a whole screen of bright yellow is too much
    fun colour(i: Int): FloatArray { if (strength[i] < 4) return plain; val c = FloatArray(3) { sums[i][it] / strength[i] }; val light = c[0] * .3f + c[1] * .59f + c[2] * .11f; val k = minOf(1f, 105f / light); return FloatArray(3) { (c[it] * .82f + light * .18f) * k } }
    val next = strength.indices.filter { minOf(Math.floorMod(it - best, 12), Math.floorMod(best - it, 12)) >= 2 }.maxByOrNull { strength[it] }!!
    val one = colour(best); val two = if (strength[next] > strength[best] * .2f) colour(next) else one; val w = 96; val h = 54
    fun near(x: Float, y: Float, cx: Float, cy: Float, size: Float) = Math.exp((-((x - cx) * (x - cx) * 3.2f + (y - cy) * (y - cy)) / (size * size)).toDouble()).toFloat()
    return Bitmap.createBitmap(IntArray(w * h) { n ->
        val x = n % w / 95f; val y = n / w / 53f; val a = .16f + .8f * near(x, y, .8f, .2f, .75f); val b = .55f * near(x, y, .3f, .05f, .7f)
        fun level(i: Int) = (one[i] * a + two[i] * b).toInt().coerceIn(0, 255)
        (255 shl 24) or (level(0) shl 16) or (level(1) shl 8) or level(2)
    }, w, h, Bitmap.Config.ARGB_8888)
}
