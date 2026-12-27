package app.skinnylauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import java.io.File

class App(val name: String, val component: ComponentName, val tv: Boolean) {
    val id: String get() = component.packageName
    /** The app's own banner, or its icon on a plain tile when it has none. */
    @Volatile var picture: Bitmap? = null
}

/** Installed apps in the user's order. Apps the user hid are kept apart. */
class Library(private val context: Context) {
    private val prefs = context.getSharedPreferences("apps", 0)
    private val pm = context.packageManager
    private val pictures = HashMap<String, Bitmap>()

    var hidden: Set<String>
        get() = prefs.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = prefs.edit().putStringSet("hidden", v).apply()

    fun saveOrder(apps: List<App>) {
        val shown = apps.map { it.id }
        // apps that are away right now (hidden, or being updated) keep a place in the list
        val away = prefs.getString("order", "")!!.split("\n").filter { it.isNotEmpty() && it !in shown }
        prefs.edit().putString("order", (shown + away).joinToString("\n")).apply()
    }

    /** Slow: call off the main thread. */
    fun load(): List<App> {
        fun find(category: String) = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        val tv = find(Intent.CATEGORY_LEANBACK_LAUNCHER)
        // phone apps count only when the user installed them, otherwise the list fills with system parts
        val phone = find(Intent.CATEGORY_LAUNCHER).filter { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
        // the TV's own settings are opened from the launcher's Settings, so they get no tile
        val tvSettings = pm.resolveActivity(Intent(android.provider.Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
        val order = prefs.getString("order", "")!!.split("\n").withIndex().associate { it.value to it.index }
        return (tv.map { it to true } + phone.map { it to false }).filter { it.first.activityInfo.packageName != context.packageName && it.first.activityInfo.packageName != tvSettings }
            .distinctBy { it.first.activityInfo.packageName }
            .map { (r, isTv) -> App(r.loadLabel(pm).toString(), ComponentName(r.activityInfo.packageName, r.activityInfo.name), isTv) }
            .sortedWith(compareBy({ order[it.id] ?: Int.MAX_VALUE }, { it.name.lowercase() }))
    }

    fun picture(app: App): Bitmap {
        val stamp = try { pm.getPackageInfo(app.id, 0).lastUpdateTime } catch (e: PackageManager.NameNotFoundException) { 0L }
        val key = "${app.id} $stamp"
        synchronized(pictures) { pictures[key] }?.let { return it }
        val banner = try { pm.getActivityBanner(app.component) ?: pm.getApplicationBanner(app.id) } catch (e: PackageManager.NameNotFoundException) { null }
        val bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888); val c = Canvas(bitmap)
        fun Drawable.put(l: Int, t: Int, r: Int, b: Int) { setBounds(l, t, r, b); draw(c) }
        if (banner != null) banner.put(0, 0, 640, 360)
        else { c.drawColor(0xFF2B2F38.toInt()); (try { pm.getActivityIcon(app.component) } catch (e: PackageManager.NameNotFoundException) { pm.defaultActivityIcon }).put(220, 80, 420, 280) }
        synchronized(pictures) { pictures.keys.removeAll { it.startsWith("${app.id} ") }; pictures[key] = bitmap }
        return bitmap
    }
}

/** Skins inside the app, plus folders people put in Android/data/app.skinnylauncher/files/skins. */
class SkinShelf(private val context: Context) {
    private val own: File? get() = context.getExternalFilesDir("skins")

    fun ids(): List<String> = context.assets.list("skins")!!.sorted() + (own?.listFiles()?.filter { File(it, "skin.json").exists() }?.map { "my/" + it.name }?.sorted() ?: emptyList())

    fun file(id: String, name: String): File = File(File(own, id.removePrefix("my/")), name)
    fun open(id: String, name: String) = if (id.startsWith("my/")) file(id, name).inputStream() else context.assets.open("skins/$id/$name")
    fun video(id: String, name: String): android.content.res.AssetFileDescriptor {
        val f = if (name.startsWith("own/")) File(ownTapes, name.removePrefix("own/")) else if (id.startsWith("my/")) file(id, name) else null
        return if (f != null) android.content.res.AssetFileDescriptor(android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY), 0, f.length()) else context.assets.openFd("skins/$id/$name")
    }

    // ---- added by the user ----

    private val ownTapes: File? get() = context.getExternalFilesDir("tapes")
    fun mine() = ids().filter { it.startsWith("my/") }
    /** The user's own videos. They can be used in every skin that has a tape. */
    fun tapes(): List<String> = ownTapes?.list()?.filter { it.endsWith(".mp4") }?.sorted()?.map { "own/$it" } ?: emptyList()

    fun cleanName(name: String, empty: String) = name.replace(Regex("[^A-Za-z0-9 _-]"), " ").replace(Regex(" +"), " ").trim().take(40).trim().ifEmpty { empty }

    fun addTape(from: File, name: String): String {
        val dir = ownTapes ?: throw SkinError("The TV's storage is not ready"); var free = name; var n = 2
        while (File(dir, "$free.mp4").exists()) free = "$name ${n++}"
        from.copyTo(File(dir, "$free.mp4")); TapeMaker.still(from).let { if (it.exists()) it.copyTo(File(dir, "$free.jpg"), overwrite = true) }; return "own/$free.mp4"
    }

    /** The same name again is an update: the old folder goes only when the new one is ready to take its place. */
    fun addSkin(from: File, name: String): String {
        val to = File(own ?: throw SkinError("The TV's storage is not ready"), name); val old = File(from.parentFile, "old-skin"); old.deleteRecursively()
        if (to.exists() && !to.renameTo(old)) throw SkinError("The old \"$name\" cannot be replaced")
        if (!from.renameTo(to)) { old.renameTo(to); throw SkinError("The skin cannot be saved") }
        old.deleteRecursively(); return "my/$name"
    }

    fun still(tape: String) = TapeMaker.still(File(ownTapes, tape.removePrefix("own/")))
    /** Room taken on the TV by something the user added. */
    fun size(id: String): Long = if (id.startsWith("own/")) File(ownTapes, id.removePrefix("own/")).length() else if (id.startsWith("my/")) File(own, id.removePrefix("my/")).listFiles()?.sumOf { it.length() } ?: 0 else 0

    /** Only things from the two lists above can be removed. */
    fun remove(id: String): Boolean = when (id) {
        in mine() -> File(own, id.removePrefix("my/")).deleteRecursively()
        in tapes() -> File(ownTapes, id.removePrefix("own/")).delete().also { if (it) still(id).delete() }
        else -> false
    }

    /** Only the name, for looking through the list. A skin too broken to read goes by its folder name. */
    fun name(id: String): String = try { org.json.JSONObject(open(id, "skin.json").use { it.readBytes().decodeToString() }).getString("name") }
        catch (e: java.io.IOException) { id.removePrefix("my/") } catch (e: org.json.JSONException) { id.removePrefix("my/") }

    fun asset(id: String, name: String) = context.assets.openFd("skins/$id/$name")
    fun font(id: String, f: String): Typeface = if (!id.startsWith("my/")) Typeface.createFromAsset(context.assets, "skins/$id/$f") else Typeface.Builder(file(id, f)).build() ?: throw SkinError("The font \"$f\" cannot be read")
    /** A picture from a skin, at most about [widest] across. */
    fun picture(id: String, f: String, widest: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; open(id, f).use { BitmapFactory.decodeStream(it, null, o) }
        o.inSampleSize = 1; while (o.outWidth / o.inSampleSize > widest) o.inSampleSize *= 2
        o.inJustDecodeBounds = false; return open(id, f).use { BitmapFactory.decodeStream(it, null, o) }
    }

    fun load(id: String, dark: Boolean = false): Skin {
        val skin = Skin.parse(open(id, "skin.json").use { it.readBytes().decodeToString() }, dark)
        skin.files.forEach { f -> try { open(id, f).close() } catch (e: java.io.IOException) { throw SkinError("The file \"$f\" is not in the skin folder") } }
        return skin
    }
}
