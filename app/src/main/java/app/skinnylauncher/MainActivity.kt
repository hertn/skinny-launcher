package app.skinnylauncher

import android.app.Activity
import android.app.role.RoleManager
import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread

fun clockText(c: Context): String = DateFormat.getTimeFormat(c).format(Date())
fun dateText(c: Context) = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Date()).toString().replace(",", "")
/** HDMI and the like, without what is plugged into them. */
fun Context.inputs() = try { (getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager)?.tvInputList.orEmpty().filter { it.isPassthroughInput && it.parentId == null && !it.isHidden(this) } }
    catch (e: RuntimeException) { Log.w("inputs", "the TV does not tell", e); emptyList() }

class MainActivity : Activity() {
    companion object {
        const val ASK = "ask for Bluetooth"
        /** The page to open: "settings" or "icon". */
        const val PAGE = "page"
        /** The window of the home screen while it is the one in front, for the glass of the control center. */
        var front: android.view.Window? = null; private set
        /** Tells the home screen that the control center is open over it, and whether that has a clock of its own. */
        var covered: ((open: Boolean, hidesClock: Boolean) -> Unit)? = null; private set
    }
    private lateinit var stage: Stage; private lateinit var tape: TapeView; private lateinit var root: FrameLayout
    private lateinit var library: Library; private lateinit var shelf: SkinShelf; private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper()); private val worker = Executors.newSingleThreadExecutor()
    private var all: List<App> = emptyList(); private var skinId = "standard"; private var skinNames = emptyMap<String, String>()
    private val sounds by lazy { Sounds(shelf, prefs) }
    private var actions: List<() -> Unit> = emptyList(); private var steps: List<((Int) -> Unit)?> = emptyList()
    private var held = false; private var heldArrow = 0; private var heldSteps = 0; private var cameFrom = 0; private var choosing: String? = null; private var resumed = false; private var page = ""; private var onlySkins = false; private var iconFromHome = false; private var lastButton = 0
    private var tried = "standard"; private var appsChanged = false

    private val packages = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = loadApps() }
    private val minute = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = time() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("settings", 0); library = Library(this); shelf = SkinShelf(this)
        root = FrameLayout(this); stage = Stage(this).apply { isFocusable = true }; tape = TapeView(this)
        root.addView(tape); root.addView(stage); setContentView(root); stage.requestFocus()
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) root.post { placeTape() } }
        tape.onWinding = { stage.winding = it; stage.invalidate() }
        tape.onFailed = { notice("This tape cannot be played on this TV") }
        registerReceiver(packages, IntentFilter().apply { addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package") })
        // apps on a USB drive appear only after the drive is ready, and that broadcast carries no "package" address
        registerReceiver(packages, IntentFilter(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE).apply { addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE) })
        // A skin that took the launcher down last time is not tried again
        val trying = prefs.getString("trying", null)
        wear(if (trying != null) "standard" else prefs.getString("skin", "standard")!!)
        if (trying != null) notice("The skin \"$trying\" stopped the launcher, so this is the standard one")
        worker.execute { shelf.ids() }   // makes the skins folder, so people can copy a skin in before ever opening Settings
        stage.onChosen = { main.removeCallbacks(turn); main.postDelayed(turn, 160) }; stage.art = { art.get(it) }
        loadApps(); if (state == null) { ask(intent); openPage(intent) }
    }

    override fun onStart() { super.onStart(); registerReceiver(minute, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) }); time() }
    override fun onStop() { unregisterReceiver(minute); savePosition(); super.onStop() }
    override fun onResume() { super.onResume(); resumed = true; front = window; covered = { open, hides -> stage.quiet = open && hides; still = open; if (!open && missed) { missed = false; turn.run() } }; stage.without = missing(); stage.awake = true; stage.arrived(); stage.zoomDone(); if (stage.mode == Mode.MENU && page == "control center") controlPage(); loadShows(); if (tape.visibility == View.VISIBLE) tape.onResume() }
    override fun onPause() { resumed = false; front = null; covered = null; stage.quiet = false; still = false; missed = false; stage.awake = false; main.removeCallbacks(turn); releaseArrow(); closePhone(); if (tape.visibility == View.VISIBLE) tape.onPause(); super.onPause() }
    override fun onDestroy() { SkinUpdates.changed = {}; SkinUpdates.replaced = {}; unregisterReceiver(packages); sounds.release(); worker.shutdown(); artist.shutdown(); web.shutdown(); art.close(); super.onDestroy() }
    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); stage.arrived(); repeat(4) { back() }; ask(intent); openPage(intent) }
    /** For the control center: which headphones are paired is something Android asks the owner about. */
    private fun openPage(intent: Intent?) { when (intent?.getStringExtra(PAGE)) { "settings" -> settings(); "icon" -> if (stage.skin!!.choices.isNotEmpty()) facePage(home = true) } }
    private fun ask(intent: Intent?) { if (Build.VERSION.SDK_INT >= 31 && intent?.getBooleanExtra(ASK, false) == true) requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 3) }

    private fun time() {
        stage.clock = clockText(this)
        stage.date = dateText(this); stage.invalidate()
    }

    private fun loadApps() = worker.execute {
        val found = library.load(); main.post { if (stage.mode == Mode.MOVE) appsChanged = true else { all = found; showApps(); loadIcons() } }   // a new list would undo the move
        val gone = library.hidden
        for (a in found.sortedBy { it.id in gone }) { a.picture = library.picture(a); main.post { stage.invalidate() } }
    }.let { }

    private fun showApps(keep: String? = stage.apps.getOrNull(stage.selected)?.id) {
        val gone = library.hidden; val button = if (stage.apps.isEmpty()) -1 else stage.selected - stage.apps.size
        stage.apps = all.filter { it.id !in gone }
        val at = stage.apps.indexOfFirst { it.id == keep }
        stage.selected = if (button >= 0) stage.apps.size + button else if (at >= 0) at else stage.selected.coerceAtMost(stage.apps.size)
        stage.invalidate()
    }

    private val hideNotice = Runnable { stage.notice = ""; stage.invalidate() }
    private fun notice(text: String) { stage.notice = text; stage.invalidate(); main.removeCallbacks(hideNotice); main.postDelayed(hideNotice, 12_000) }

    // ---- skins ----

    // ---- the shelf ----

    private val shows by lazy { Shows(this) }; private val artist = Executors.newSingleThreadExecutor()
    private val art by lazy { Art(this, shows) { main.post { pictureCame() } } }
    private var everything: Map<String, List<Pair<Int, Show>>> = emptyMap(); private var offered: Map<String, List<Show>> = emptyMap(); private var showAt = 0; private var showOf = ""
    private val posters = android.util.LruCache<String, Poster>(2); private val glows = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private fun chosenApp() = stage.apps.getOrNull(if (stage.selected < stage.apps.size) stage.selected else stage.lastApp)
    /** With a skin that has a place for the title, apps that supply wide pictures too fill the screen with them. A show without one keeps its poster. */
    private fun offers(): List<Show> {
        val all = chosenApp()?.let { offered[it.id] } ?: return emptyList(); if (stage.skin?.shelf?.logo == null) return all
        val first = all.mapNotNull { it.full }.take(3); if (first.none { s -> art.get(s)?.let { Art.isBig(it) } ?: !art.hopeless(s) }) return all
        return all.map { s -> s.full?.takeIf { !art.hopeless(it) } ?: s }
    }

    private fun loadShows() {
        if (stage.skin?.shelf == null) return
        if (!shows.allowed() && !prefs.getBoolean("askedShows", false)) { prefs.edit().putBoolean("askedShows", true).apply(); requestPermissions(arrayOf(Shows.PERMISSION), 2) }
        artist.execute { val all = shows.load(); main.post { everything = all; art.forgive(); offer() } }
        // the network may take its time: on a thread of its own, so nothing waits for it
        val picks = prefs.all.filter { (k, v) -> k.startsWith("shelf/") && v in Shows.discoverRows(k.drop(6)) && stage.apps.let { l -> l.isEmpty() || l.any { it.id == k.drop(6) } } }.map { it.key.drop(6) to it.value as String }.filter { !shows.fresh(it.first, it.second) }
        if (picks.isNotEmpty()) web.execute { for ((app, row) in picks) shows.discover(app, row); main.post { if (!isDestroyed) offer() } }
    }
    private val web = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** What each app shows on the shelf, from its own rows or the one the user picked. */
    private fun offer() {
        val picked = prefs.all.filterKeys { it.startsWith("shelf/") }.mapKeys { it.key.drop(6) }
        val more = picked.filter { (app, row) -> row in Shows.discoverRows(app) && shows.fresh(app, row as String) }.mapValues { (app, row) -> Shows.chosen(shows.discover(app, row as String), row) }.filterValues { it.isNotEmpty() }
        offered = everything.mapValues { (app, l) -> Shows.chosen(l, picked[app] as? String) } + more; if (!stage.inShelf) turnTo(showAt)
        // the first row's pictures are fetched ahead, so they are there when the arrows arrive
        fun ahead(l: List<Show>) = if (stage.skin?.shelf?.logo != null && l.any { it.full != null }) l.take(2).flatMap { listOfNotNull(it.full ?: it, it.full?.lettering) } else l.take(7)
        chosenApp()?.let { a -> offered[a.id]?.let { art.want(ahead(it)) } }; stage.apps.take(stage.skin?.apps?.columns ?: 0).forEach { a -> offered[a.id]?.let { art.want(ahead(it)) } }
    }

    /** Waits until the arrows rest on an app. Artwork that fills the screen goes on to the next every few seconds. */
    /** The shows stand still under the control center: its glass is a picture of them. */
    private var still = false; private var missed = false
    private val turn: Runnable = Runnable { if (still) missed = true else turnTo(if (chosenApp()?.id == showOf && stage.shown != null && stage.shown!!.row.isEmpty()) showAt + 1 else 0) }

    /** True: artwork made to fill the screen, one after the other. False: posters side by side. Null: no picture has come yet. */
    private fun fills(list: List<Show>): Boolean? {
        if (stage.skin?.shelf?.posters == null || list.any { it.isFull }) return true
        if ((list.firstOrNull() ?: return true).shape < 1.2f) return false   // upright posters never fill the screen, no need to wait for one
        for (s in list.take(3)) { art.get(s)?.let { return Art.isBig(it) }; if (!art.hopeless(s)) return null }
        return false
    }

    /** A picture arrived: draw it, and if it was the one that decides how this app is shown, show it now. */
    private fun pictureCame() { stage.invalidate(); if (chosenApp()?.id == showOf && offers().isNotEmpty() && (awaited || stage.shown?.let { it.row.isEmpty() && it.picture == null } == true)) turnTo(showAt) }
    /** The next picture is not there yet; the one before it stays. */
    private var awaited = false; private var turned = -1 to ""; private var turnedAt = 0L; private val late = Runnable { if (awaited && resumed) turnTo(showAt) }

    private fun turnTo(n: Int) {
        main.removeCallbacks(turn); awaited = false
        val skin = stage.skin ?: return; val app = chosenApp() ?: return
        if (skin.shelf == null || !resumed || stage.mode == Mode.MENU || stage.mode == Mode.PHONE) return
        if (skin.apps.dock != null && stage.selected < stage.apps.size && stage.selected >= skin.apps.columns) return   // further down the grid covers it
        val list = offers(); val fills = fills(list); if (showOf != app.id) stage.firstPoster()
        val i = if (list.isEmpty()) 0 else if (fills == false) n.coerceIn(0, list.size - 1) else Math.floorMod(n, list.size); showOf = app.id; showAt = i
        val picture = if (fills == true) list.getOrNull(i)?.let { art.get(it) } else null; val show = list.getOrNull(i)
        val row = fills == false && list.isNotEmpty()
        if (row) { stage.rowAt = i; art.want(list.subList(maxOf(0, i - 1), minOf(list.size, i + 8))) } else if (show != null) listOf(show, list[(i + 1) % list.size]).let { two -> art.want(two + two.mapNotNull { it.lettering }) }
        val letters = if (row) null else show?.lettering; val logo = letters?.let { art.get(it) }
        // the picture is on its way: the last one stays until then, or the glow when this app has just been chosen
        val noLogo = letters != null && logo == null && !art.hopeless(letters)
        if (turned != i to app.id) { turned = i to app.id; turnedAt = SystemClock.uptimeMillis() }; val patient = noLogo && SystemClock.uptimeMillis() - turnedAt < 1200   // then the title is written until its lettering comes
        val waits = show != null && !row && ((picture == null && !art.hopeless(show)) || patient); awaited = waits || noLogo; main.removeCallbacks(late); if (patient) main.postDelayed(late, 1250); if (waits && stage.shown?.key?.startsWith(app.id + " ") == true) return
        val key = app.id + " " + if (row) "row " + list.size else if (waits) "wait" else if (show == null) "" else "$i/${list.size} ${logo != null} ${show.title} ${show.picture}"   // the same film can be there twice
        val done = { p: Poster -> if (chosenApp()?.id == app.id && showAt == i && stage.skin === skin) { stage.show(p); main.removeCallbacks(turn); if (picture != null && !waits && list.size > 1 && resumed) main.postDelayed(turn, skin.shelf.seconds) } }
        posters.get(key)?.let { if (it.row === list || !row) return done(it) }
        artist.execute {
            if (showOf != app.id || showAt != i) return@execute   // already somewhere else
            val behind = if (picture != null) frosted(picture) else glows[app.id] ?: glow(app.picture).also { if (app.picture != null) glows[app.id] = it }
            val p = Poster(key, picture.takeIf { !waits }, behind, if (row) "" else if (waits || show == null) app.name else show.title, if (row || waits) "" else show?.about ?: "", i, if (row || waits) 0 else list.size, if (row) list else emptyList(), logo?.takeIf { !waits }?.let { trimmed(it) }, show?.isFull == true)
            main.post { if (!waits && app.picture != null) posters.put(key, p); done(p) }
        }
    }

    // ---- page numbers ----

    private val untype = Runnable { stage.typed = ""; stage.invalidate() }
    /** Three digits open a page, as on teletext. 100 is Settings. */
    private fun type(digit: Int) {
        if (stage.typed.isEmpty() && digit == 0) return
        stage.typed += digit; main.removeCallbacks(untype); main.postDelayed(untype, 2500); stage.invalidate()
        if (stage.typed.length < 3) return
        val n = stage.typed.toInt() - stage.skin!!.apps.pages
        if (stage.typed == "100") { untype.run(); sound("open"); onlySkins = false; settings() } else if (n in stage.apps.indices) { untype.run(); stage.selected = n; launch() } else { main.removeCallbacks(untype); main.postDelayed(untype, 900) }
    }

    private val survived = Runnable { prefs.edit().remove("trying").apply() }
    private fun wear(id: String) {
        tried = id; main.removeCallbacks(survived)   // the last skin's timer must not clear this one's mark
        prefs.edit().putString("trying", id).commit()
        try { dress(id); prefs.edit().putString("skin", id).apply(); hideNotice.run() }
        catch (e: Exception) {
            Log.w("skin", "cannot use $id", e)
            if (id == "standard") throw e
            dress("standard")
            if (id.startsWith("my/") && Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
                // right after the TV starts the skin folder may not be there yet: keep the choice and try again
                survived.run(); main.postDelayed({ if (tried == id && !isDestroyed) wear(id) }, 2000); return
            }
            prefs.edit().putString("skin", "standard").apply()
            notice("${id.removePrefix("my/")}: " + ((e as? SkinError)?.message ?: "this skin cannot be read"))
        }
        main.postDelayed(survived, 3000)
    }

    private class Outfit(val skin: Skin, val faces: Map<String, Typeface>, val image: Bitmap?, val scene: ScenePainter?, val extras: Map<String, Bitmap>) { fun on(s: Stage) = s.dress(skin, faces, image, scene, extras) }

    /** Everything a skin is made of, read from its files. A still picture next to tapes is only for the preview. */
    private fun outfit(id: String, preview: Boolean = false): Outfit {
        val skin = shelf.load(id, prefs.getBoolean("$id/dark", false))
        val faces = skin.fonts.associateWith { shelf.font(id, it) }
        val image = skin.image?.takeIf { preview || skin.videos.isEmpty() }?.let { f ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            shelf.open(id, f).use { BitmapFactory.decodeStream(it, null, o) }
            o.inSampleSize = 1; while (o.outWidth / (o.inSampleSize * 2) >= 1920 && o.outHeight / (o.inSampleSize * 2) >= 1080) o.inSampleSize *= 2
            o.inJustDecodeBounds = false
            shelf.open(id, f).use { BitmapFactory.decodeStream(it, null, o) } ?: throw SkinError("The picture \"$f\" cannot be read")
        }
        fun small(f: String) = shelf.picture(id, f, 1920) ?: throw SkinError("The picture \"$f\" cannot be read")
        val scene = skin.scene?.let { sc -> ScenePainter(sc, sc.things.map { small(it.image) }) }
        val extras = listOfNotNull(skin.settingsButton?.image, *skin.settingsButton?.buttons.orEmpty().map { it.image }.toTypedArray(), skin.apps.overlay?.image, skin.apps.selectedOverlay?.image, skin.apps.dock?.restOverlay?.image, skin.apps.dock?.restSelectedOverlay?.image, skin.picture?.settings).plus(skin.decorations.mapNotNull { it.image }).distinct().associateWith { small(it) } + skin.choices.associateWith { shelf.picture(id, it, 512) ?: throw SkinError("The picture \"$it\" cannot be read") }
        return Outfit(skin, faces, image, scene, extras)
    }

    /** The skin's own pictures, only for apps that are here: a skin can bring hundreds. Slow. */
    private fun icons(id: String, skin: Skin, apps: List<App>): Map<String, Bitmap> {
        val here = apps.mapTo(hashSetOf("settings")) { it.id }
        return skin.icons.filterKeys { it in here }.mapNotNull { (app, f) -> try { shelf.picture(id, f, 960)?.let { app to it } } catch (e: java.io.IOException) { Log.w("skin", "no picture $f", e); null } }.toMap()
    }
    private fun loadIcons() {
        val id = skinId; val skin = stage.skin ?: return; if (skin.icons.isEmpty()) return; val apps = all
        worker.execute { val found = icons(id, skin, apps); main.post { if (stage.skin === skin) stage.icons = found } }
    }

    private fun dress(id: String) {
        val new = outfit(id); val skin = new.skin
        savePosition(); skinId = id; looked = null; new.on(stage); stage.picked = face(id); stage.without = missing(); stage.winding = 0
        sounds.load(id, skin); insertTape(); placeTape(); loadIcons(); if (resumed) loadShows()
    }

    private var looked: Pair<String, Bitmap>? = null; @Volatile private var looking = ""
    /** Draws the skin small, with the real apps in it, away from the screen. */
    private fun look(id: String) {
        looking = id; looked?.let { stage.preview = it.second; if (it.first == id) return }   // the last one stays until the new one is there
        val apps = stage.apps; val clock = stage.clock; val date = stage.date
        worker.execute {
            if (looking != id) return@execute   // already looking at another one
            val b = drawn(id, apps, clock, date)
            main.post { if (looking == id) { looked = b?.let { id to it }; if (stage.previewLines > 0 && stage.mode == Mode.MENU) { stage.preview = b; stage.invalidate() } } }
        }
    }

    /** Slow, and only on the worker. */
    private fun drawn(id: String, apps: List<App>, clock: String, date: String): Bitmap? = try {
        Stage(this).let { s -> outfit(id, true).let { it.on(s); s.icons = icons(id, it.skin, apps) }; s.apps = apps; s.picked = face(id); s.without = missing(s.skin); s.clock = clock; s.date = date; if (s.skin!!.shelf != null) apps.firstOrNull()?.let { a -> s.show(Poster("", null, glow(a.picture), a.name), now = true) }; s.snapshot(800, 450) }
    } catch (e: Exception) { Log.w("skin", "no preview of $id", e); null }

    private fun setting(name: String) = "$skinId/$name"
    private fun tapes(skin: Skin) = skin.videos + shelf.tapes()
    private fun tapeName(skin: Skin) = prefs.getString(setting("tapeName"), null)?.takeIf { it in tapes(skin) } ?: skin.videos[0]
    private fun staticLevel(skin: Skin) = prefs.getInt(setting("static"), skin.static)
    private fun savePosition() { val s = stage.skin ?: return; if (s.videos.isNotEmpty()) prefs.edit().putFloat(setting("at " + tapeName(s)), tape.position.toFloat()).apply() }

    private fun insertTape() {
        val skin = stage.skin!!; val show = skin.videos.isNotEmpty(); val was = tape.visibility == View.VISIBLE
        if (show) {
            val name = tapeName(skin); val id = skinId
            tape.static = staticLevel(skin); tape.shadeLeft = skin.shadeLeft; tape.position = prefs.getFloat(setting("at $name"), 14f).toDouble()
            tape.play { shelf.video(id, name) }
            tape.visibility = View.VISIBLE; if (!was && resumed) tape.onResume()
        } else { if (was && resumed) tape.onPause(); tape.visibility = View.GONE }
    }

    private fun placeTape() { val w = root.width; val h = root.height; if (w > 0) tape.layoutParams = FrameLayout.LayoutParams(if (stage.skin!!.wide) w else h * 4 / 3, h, Gravity.CENTER) }

    private fun sound(name: String) = sounds.play(name)

    private fun wind(dir: Int) { if (stage.skin!!.videos.isNotEmpty()) tape.push(dir); stage.squiggle(dir); sound(if (dir > 0) "forward" else "back") }

    // ---- menus ----

    private class Item(val line: Line, val step: ((Int) -> Unit)? = null, val ok: () -> Unit)

    private fun menu(mode: Mode, title: String, items: List<Item>, at: Int = 0) {
        stage.preview = null; stage.previewLines = 0; stage.gallery = emptyList(); stage.mode = mode; stage.title = title; stage.lines = items.map { it.line }; stage.line = at.coerceIn(0, items.size - 1)
        actions = items.map { it.ok }; steps = items.map { it.step }; stage.invalidate()
    }

    /** Settings has the line about newer skins right now. */
    private var updateLine = false
    private fun lookForUpdates() {
        SkinUpdates.changed = { if (stage.mode == Mode.MENU && page == "") { val had = updateLine; val has = SkinUpdates.found.isNotEmpty() || SkinUpdates.text.isNotEmpty(); settings(stage.line + if (stage.line == 0 || had == has) 0 else if (has) 1 else -1) } }
        SkinUpdates.replaced = { id -> looked = null; if (id == skinId) wear(id) }
        SkinUpdates.look(shelf)
    }

    private fun settings(at: Int = 0) {
        lookForUpdates()
        page = ""
        val skin = stage.skin!!; val list = ArrayList<Item>(); var heading = "Appearance"
        fun add(name: String, value: String = "", step: ((Int) -> Unit)? = null, page: Boolean = false, ok: () -> Unit) { list += Item(Line(name, value, step != null, heading, page), step, ok); heading = "" }
        fun choice(name: String, value: String, step: (Int) -> Unit) { val n = list.size; val go = { d: Int -> step(d); settings(n) }; add(name, value, go) { go(1) } }
        val ids = shelf.ids()
        // Left and Right only look through the skins. OK puts the skin on.
        val pick = choosing?.takeIf { it in ids } ?: skinId; val here = ids.indexOf(pick)
        add(if (pick == skinId) "Skin ${here + 1} of ${ids.size}" else "Press OK to use", shelf.name(pick), { d -> choosing = ids[Math.floorMod(here + d, ids.size)]; settings() }) {
            if (pick != skinId) { wear(pick); choosing = if (skinId == pick) null else pick }
            settings()
        }
        updateLine = SkinUpdates.found.isNotEmpty() || SkinUpdates.text.isNotEmpty()
        if (updateLine) add("Update available", SkinUpdates.text.ifEmpty { SkinUpdates.found.keys.let { if (it.size == 1) shelf.name(it.first()) else "${it.size} skins" } }) { SkinUpdates.install(applicationContext, shelf) }
        if (skin.hasDark) choice("Colours", if (skin.isDark) "Dark" else "Light") { switchLight() }
        if (skin.choices.isNotEmpty()) add("Icon", faceName(stage.picked?.takeIf { it in skin.choices } ?: skin.firstChoice!!), page = true) { facePage() }
        if (skin.videos.isNotEmpty() && tapes(skin).size > 1) choice("Tape", tapeName(skin).removePrefix("own/").substringBeforeLast('.').replaceFirstChar { it.uppercase() }) { d ->
            val all = tapes(skin); useTape(all[Math.floorMod(all.indexOf(tapeName(skin)) + d, all.size)]); wind(d)
        }
        if (skin.videos.isNotEmpty()) choice("Static", "${staticLevel(skin)}") { d -> prefs.edit().putInt(setting("static"), (staticLevel(skin) + d).coerceIn(0, 16)).apply(); tape.static = staticLevel(skin) }
        if (sounds.any) choice("Sound", if (sounds.volume == 0) "Off" else "${sounds.volume}") { d -> prefs.edit().putInt("volume", (sounds.volume + d).coerceIn(0, 10)).apply(); sounds.fresh(); sound("forward") }
        add("Add skins and videos", page = true) { phone() }
        add("Get more skins", page = true) { libraryPage() }
        add("Skin credits", page = true) { skinCredits() }
        if (!onlySkins) {
        heading = "Home screen"
        if (skin.shelf != null && !shows.allowed()) add("Shows from your apps", "Allow") { if (shouldShowRequestPermissionRationale(Shows.PERMISSION)) requestPermissions(arrayOf(Shows.PERMISSION), 2) else open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        add("Hidden apps", "${all.count { it.id in library.hidden }}", page = true) { hiddenApps() }
        if (!isHome()) add("Use as home screen") { askHome() }
        heading = "System"
        add("Control center", if (ControlService.on) "On" else "Off", page = true) { controlPage() }
        add("TV settings", page = true) { open(Intent(Settings.ACTION_SETTINGS)) }
        add("About Skinny Launcher", page = true) { Updates.check(this); about() }
        }
        add("Back") { back() }
        menu(Mode.MENU, if (onlySkins) "Skins" else skin.settingsName, list, at); stage.dots = here to ids.size
        // without a place of its own the picture covers some lines, so there it comes only while looking at another skin
        stage.previewLines = if (skin.menu.preview != null || pick != skinId) 1 else 0; look(pick)
    }

    /** The picture picked from the choices a skin gives. */
    private fun face(id: String) = prefs.getString("$id/face", null)
    private fun faceName(f: String) = f.substringBeforeLast('.').replace('-', ' ').replaceFirstChar { it.uppercase() }
    private fun facePage(home: Boolean = false) {
        iconFromHome = home
        page = "icon"; val all = stage.skin!!.choices
        menu(Mode.MENU, if (stage.skin!!.settingsButton?.choices.orEmpty().isEmpty()) "Icon" else "Choose a picture", all.map { f -> Item(Line(faceName(f))) { prefs.edit().putString(setting("face"), f).apply(); stage.picked = f; looked = null; if (home) back() else settings(cameFrom) } }, all.indexOf(stage.picked?.takeIf { it in all } ?: stage.skin!!.firstChoice))
        stage.gallery = all
    }

    /** Android wants the owner of the TV to turn this on, in a list of its own. */
    private fun controlPage() {
        page = "control center"; val on = ControlService.on
        menu(Mode.MENU, "Control center", listOf(
            Item(Line("Now", if (on) "On" else "Off")) { },
            Item(Line("To open it", "Hold Home")) { },
            Item(Line(if (on) "Turn off" else "Turn on", "In Accessibility", page = true)) { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            Item(Line("Back")) { back() }), 2)
    }

    private fun skinCredits() {
        page = "skin credits"; val skin = stage.skin!!; val list = if ("Creator" in skin.credits) skin.credits else mapOf("Creator" to "Not named") + skin.credits
        menu(Mode.MENU, "${skin.name} credits", list.map { (what, who) -> Item(Line(what, who)) { } } + (if (skin.version.isEmpty()) emptyList() else listOf(Item(Line("Version", skin.version)) { })) + Item(Line("Back")) { back() }, list.size + if (skin.version.isEmpty()) 0 else 1)
    }

    private fun useTape(name: String) { savePosition(); prefs.edit().putString(setting("tapeName"), name).apply(); insertTape() }

    // ---- skins and videos from a computer or phone ----

    private var link: PhoneLink? = null
    private fun phone() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val apps = stage.apps; val clock = stage.clock; val date = stage.date
        val l = PhoneLink(this, shelf, all, { skinId }, { id -> worker.submit(java.util.concurrent.Callable { drawn(id, apps, clock, date) }).get() }, { main.post { showProgress() } }, { what, id -> main.post { arrived(what, id) } }); link = l
        stage.title = "Add skins and videos"; stage.beside = listOf(Triple(0f, "On a computer, open", false), Triple(.9f, l.address?.removePrefix("http://") ?: "", true), Triple(2.6f, "On a phone, scan the code", false), Triple(3.5f, "Same home network, please", false), Triple(5.1f, "Videos are optional: they play behind", false), Triple(5.9f, "the menu in skins like VCR", false)); stage.code = l.address?.let { qr(it) }; stage.progress = ""; stage.mode = Mode.PHONE; stage.invalidate()
    }
    private fun closePhone() { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (link == null) return; link?.close(); if (stage.mode == Mode.PHONE) settings(cameFrom); link = null }
    private fun showProgress() { val l = link ?: return; stage.progress = l.status; stage.invalidate() }
    private fun arrived(what: String, id: String) {
        looked = null
        val skin = stage.skin ?: return; val inUse = id == skinId || (skin.videos.isNotEmpty() && prefs.getString(setting("tapeName"), null) == id)
        when {
            what == "tape" && skin.videos.isNotEmpty() -> useTape(id)       // a new video goes straight in
            what == "gone" && inUse -> if (id == skinId) wear("standard") else insertTape()
            what == "skin" && inUse -> wear(id)                             // an update of the skin that is on now
        }
        if (link == null && what != "gone") notice(if (what == "skin") "The new skin is ready in ${skin.settingsName}" else "The new tape is ready")
    }

    // ---- about ----

    private fun about(at: Int = 1) {
        page = "about"; Updates.changed = { if (page == "about" && stage.mode == Mode.MENU) about(stage.line) }
        menu(Mode.MENU, "About Skinny Launcher", listOf(
            Item(Line("Version", Updates.version(this))) { },
            Item(Line("Updates", Updates.text)) { Updates.press(this) },
            Item(Line("Made by", "hertn")) { },
            Item(Line("GitHub", "skinny-launcher", page = true)) { projectPage() },
            Item(Line("Back")) { back() }), at)
    }
    /** A TV rarely has a browser, so a phone opens the page. */
    private fun projectPage() {
        stage.title = "GitHub"; stage.code = qr(PROJECT); stage.progress = ""; stage.mode = Mode.PHONE; stage.invalidate()
        stage.beside = listOf(Triple(0f, "Scan with your phone, or open", false), Triple(.9f, "github.com/hertn", true), Triple(1.9f, "/skinny-launcher", true))
    }
    // ---- the row of buttons ----

    private fun press(what: String?) = when (what) {
        "inputs" -> inputPage(); "store" -> store()?.let { open(it) } ?: notice("There is no app store on this TV")
        "light" -> switchLight(); else -> { onlySkins = what == "skins"; settings() }
    }
    private fun switchLight() { prefs.edit().putBoolean("$skinId/dark", !stage.skin!!.isDark).apply(); wear(skinId) }
    private fun store() = "com.android.vending".let { packageManager.getLeanbackLaunchIntentForPackage(it) ?: packageManager.getLaunchIntentForPackage(it) }
    private fun missing(skin: Skin? = stage.skin) = setOfNotNull("inputs".takeIf { inputs().isEmpty() }, "store".takeIf { store() == null }, "light".takeIf { skin?.hasDark != true })
    private fun inputPage() {
        page = "inputs"
        menu(Mode.MENU, "Inputs", inputs().map { i -> Item(Line((i.loadCustomLabel(this) ?: i.loadLabel(this) ?: i.id).toString())) { open(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(i.id))) } } + Item(Line("Back")) { back() })
    }

    private fun libraryPage() {
        stage.title = "Get more skins"; stage.code = qr(LIBRARY); stage.progress = ""; stage.mode = Mode.PHONE; stage.invalidate()
        stage.beside = listOf(Triple(0f, "Scan with your phone, or open", false), Triple(.9f, "hertn.github.io", true), Triple(1.9f, "/skinny-launcher-skins", true),
            Triple(3.6f, "Download a skin there, then send it", false), Triple(4.4f, "with Add skins and videos", false), Triple(6f, "It also shows how to make your own", false))
    }
    private fun hiddenApps() {
        page = "hidden"
        val items = all.filter { it.id in library.hidden }.map { a -> Item(Line(a.name, "Show")) { library.hidden = library.hidden - a.id; showApps(); hiddenApps() } }
        menu(Mode.MENU, "Hidden apps", items + Item(Line("Back")) { back() })
    }

    /** Which of the app's rows the shelf shows. */
    private fun rowsOf(app: App) = if (stage.skin?.shelf == null) emptyList() else (everything[app.id].orEmpty().map { it.second.section }.filter { it.isNotEmpty() } + Shows.discoverRows(app.id)).distinct().takeIf { it.size > 1 }.orEmpty()
    private fun shelfPage(app: App) {
        val rows = listOf<String?>(null) + rowsOf(app); val now = prefs.getString("shelf/${app.id}", null)
        menu(Mode.OPTIONS, "Top shelf", rows.map { row -> Item(Line(row ?: "Everything")) {
            prefs.edit().putString("shelf/${app.id}", row).apply(); stage.mode = Mode.LIST; stage.firstPoster()
            showAt = 0; if (row in Shows.discoverRows(app.id)) loadShows() else offer()
        } } + Item(Line("Back")) { back() }, maxOf(0, rows.indexOf(now)))
    }

    private fun options(app: App) = menu(Mode.OPTIONS, app.name, listOfNotNull(
        Item(Line("Open")) { stage.mode = Mode.LIST; launch() },
        Item(Line("Move")) { stage.mode = Mode.MOVE; stage.invalidate() },
        if (rowsOf(app).isEmpty()) null else Item(Line("Top shelf")) { shelfPage(app) },
        Item(Line("Hide")) { library.hidden = library.hidden + app.id; stage.mode = Mode.LIST; showApps(null) },
        Item(Line("App info")) { stage.mode = Mode.LIST; open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.id}"))) },
        Item(Line("Uninstall")) { stage.mode = Mode.LIST; open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.id}"))) },
        Item(Line("Back")) { back() }))

    private fun isHome() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName

    private fun askHome() {
        val role = if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_HOME) }?.createRequestRoleIntent(RoleManager.ROLE_HOME) else null
        // the result matters only for refreshing the menu
        try { if (role != null) startActivityForResult(role, 1) else startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        catch (e: ActivityNotFoundException) { notice("This TV has no screen for choosing the home app") }
    }
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { if (code == 1 && stage.mode == Mode.MENU) settings(stage.line) }

    private fun open(intent: Intent) {
        try { startActivity(intent) } catch (e: ActivityNotFoundException) { stage.zoomDone(); notice("The TV cannot open that") } catch (e: SecurityException) { stage.zoomDone(); notice("The TV does not allow opening that") }
        stage.invalidate()
    }

    /** [heard]: its sound came when the button went down. */
    private fun launch(heard: Boolean = false) {
        if (!heard) sound("open")
        if (stage.inShelf) { val intent = offers().getOrNull(stage.shown?.takeIf { it.count > 0 }?.index ?: showAt)?.let { shows.open(it) }; if (intent != null) go(intent) else notice("That cannot be opened"); return }
        if (stage.onFace) { return facePage(home = true) }
        if (stage.selected >= stage.apps.size) { return press(stage.buttons.getOrNull(stage.selected - stage.apps.size)?.does) }
        val app = stage.apps[stage.selected]
        val intent = Intent(Intent.ACTION_MAIN).addCategory(if (app.tv) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER).setComponent(app.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        go(intent)
    }

    /** Opens it after the skin's own animation. A poster has no tile to grow. */
    private fun go(intent: Intent) {
        val how = stage.skin!!.animations; if (how.openMs == 0L || (how.open == "zoom" && stage.inShelf)) return open(intent)
        stage.zoomOpen(); main.postDelayed({ if (resumed) open(intent) }, how.openMs)
    }

    // ---- remote ----

    private fun back() {
        when (stage.mode) {
            Mode.MENU -> if (page == "icon" && iconFromHome) { page = ""; stage.mode = Mode.LIST } else if (page.isNotEmpty() && page != "inputs") settings(cameFrom) else { choosing = null; onlySkins = false; stage.mode = Mode.LIST; stage.selected = 0; stage.lastApp = 0 }
            Mode.MOVE -> {
                library.saveOrder(stage.apps); stage.mode = Mode.LIST
                val shown = stage.apps.map { it.id }; all = stage.apps + all.filter { it.id !in shown }
                if (appsChanged) { appsChanged = false; loadApps() }
            }
            Mode.OPTIONS -> stage.mode = Mode.LIST
            Mode.PHONE -> if (link != null) closePhone() else if (page == "about") about(3) else settings(cameFrom)
            Mode.LIST -> stage.inShelf = false   // this is the home screen: there is nothing behind it
        }
        stage.invalidate()
    }

    private fun move(d: Int, rows: Boolean = false) {
        val n = if (stage.mode == Mode.MOVE || stage.skin!!.settingsButton != null) stage.apps.size else stage.apps.size + 1
        if (stage.selected >= n) return   // on the Settings button: only the way back leaves it
        val from = stage.selected; val list = stage.skin!!.apps.layout == "list"
        val to = if (rows) gridRow(from, d, stage.skin!!.apps.columns, n) else if (list && heldSteps == 0) Math.floorMod(from + d, n)   // a held key stops at the end instead of going round
             else if (stage.skin!!.apps.layout == "grid" && stage.mode != Mode.MOVE) gridSide(from, d, stage.skin!!.apps.columns, n)   // an app that is being moved can go round the corner
             else (from + d).coerceIn(0, n - 1)
        if (to == from) return
        if (stage.mode == Mode.MOVE) { stage.apps = stage.apps.toMutableList().apply { add(to, removeAt(from)) } }
        stage.selected = to; wind(if (d > 0) 1 else -1); stage.invalidate()
    }

    /** The way to the Settings button leads into the control center, if the skin wants that and it is on. */
    private fun opensControl() = stage.skin!!.settingsButton!!.control && ControlService.open()
    private fun toButtons() { stage.lastApp = stage.selected; stage.selected = stage.apps.size + lastButton.coerceIn(0, maxOf(stage.buttons.size - 1, 0)) }

    private fun arrow(key: Int) {
        val down = when (key) { KeyEvent.KEYCODE_DPAD_DOWN -> 1; KeyEvent.KEYCODE_DPAD_UP -> -1; else -> 0 }
        val side = when (key) { KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_DPAD_LEFT -> -1; else -> 0 }
        if (stage.mode == Mode.PHONE) return
        if (stage.mode == Mode.MENU || stage.mode == Mode.OPTIONS) {
            if (stage.gallery.isNotEmpty()) { val to = stage.line + side + down * stage.faceColumns; if (to in stage.gallery.indices) { stage.line = to; wind(side + down); stage.invalidate() }; return }
            if (down != 0) { stage.line = Math.floorMod(stage.line + down, stage.lines.size); stage.invalidate() } else steps[stage.line]?.invoke(side)
            return
        }
        if (stage.inShelf) {
            if (side != 0 && (showAt + side in offers().indices || stage.shown?.row?.isEmpty() == true)) turnTo(showAt + side)
            if (down != 0 && heldSteps == 0) { val up = down < 0 && stage.skin!!.settingsButton != null && !stage.skin!!.settingsBelow; if (up && opensControl()) return; stage.inShelf = false; if (up) toButtons() }
            stage.invalidate(); return
        }
        if (down < 0 && heldSteps == 0 && stage.mode == Mode.LIST && stage.skin!!.shelf != null && stage.selected < minOf(stage.apps.size, stage.skin!!.apps.columns) && offers().isNotEmpty() && stage.shown != null) { stage.inShelf = true; stage.invalidate(); return }
        if (stage.skin!!.settingsButton != null && stage.mode == Mode.LIST && heldSteps == 0) {
            // beside a list it is reached with Right, from tiles with Up or Down, whichever way it is; the opposite key goes back
            val settings = stage.apps.size; val list = stage.skin!!.apps.layout == "list"; val way = if (stage.skin!!.settingsBelow) 1 else -1; val there = if (list) side > 0 else down == way; val home = if (list) side < 0 else down == -way
            val columns = stage.skin!!.apps.columns; val edge = stage.skin!!.apps.layout != "grid" || if (way < 0) stage.selected < columns else stage.selected / columns == (settings - 1) / columns
            if (stage.onFace) { if (down > 0 && settings > 0) { stage.selected = stage.lastApp.coerceIn(0, settings - 1); wind(1); stage.invalidate() }; return }
            if (down < 0 && stage.skin!!.faceAbove && stage.selected < (if (stage.skin!!.apps.layout == "grid") minOf(columns, settings) else settings)) { stage.lastApp = stage.selected; stage.selected = settings + FACE; wind(-1); stage.invalidate(); return }
            if (stage.selected >= settings) { if (!list && side != 0) { val to = (stage.selected + side).coerceIn(settings, settings + maxOf(stage.buttons.size - 1, 0)); if (to != stage.selected) { stage.selected = to; lastButton = to - settings; wind(side); stage.invalidate() } }; if (home && settings > 0) { stage.selected = stage.lastApp.coerceIn(0, settings - 1); wind(-1); stage.invalidate() }; return }
            if (there && edge) { if (opensControl()) return; toButtons(); wind(1); stage.invalidate(); return }
        }
        when (stage.skin!!.apps.layout) {
            "row" -> if (side != 0) move(side)
            "grid" -> if (side != 0) move(side) else move(down, rows = true)
            else -> if (down != 0) move(down)
        }
    }

    /** A held arrow keeps going and speeds up. Timed here, because remotes repeat a held key at very different speeds. */
    private val race = object : Runnable {
        override fun run() {
            heldSteps++; arrow(heldArrow)
            val tiles = stage.mode == Mode.LIST && stage.skin!!.apps.layout != "list"
            main.postDelayed(this, if (stage.mode == Mode.MENU || stage.mode == Mode.OPTIONS) 130L else maxOf(if (tiles) 55L else 75L, 120L - heldSteps * 10))
        }
    }
    private fun releaseArrow() { main.removeCallbacks(race); heldArrow = 0; heldSteps = 0; racing = false }
    private var racing = false
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (!has) releaseArrow() }   // the key-up goes to the other window

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!down) releaseArrow() else if (e.repeatCount == 0) { releaseArrow(); arrow(e.keyCode); heldArrow = e.keyCode }
                // only a button that is still down counts as held: some remotes report letting go up to a third of a second late
                else if (heldArrow == e.keyCode && heldSteps == 0 && !racing && e.eventTime - e.downTime > 480) { racing = true; race.run() }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                val app = stage.apps.getOrNull(stage.selected)
                if (down && e.repeatCount == 0) { held = true; if (stage.mode == Mode.LIST) sound("open") }
                else if (down && held && stage.mode == Mode.LIST && !stage.inShelf && app != null && (e.isLongPress || e.eventTime - e.downTime > 500)) { held = false; options(app) }
                else if (!down && held) {
                    held = false
                    when (stage.mode) { Mode.LIST -> launch(true); Mode.MOVE -> back(); Mode.PHONE -> { }; else -> { if (stage.mode == Mode.MENU && page == "") cameFrom = stage.line; actions[stage.line]() } }
                }
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> if (!down) back() else if (e.repeatCount == 0 && (stage.mode != Mode.LIST || stage.inShelf)) sound("close")
            KeyEvent.KEYCODE_MENU -> if (!down && stage.mode == Mode.LIST && !stage.inShelf) stage.apps.getOrNull(stage.selected)?.let { options(it) }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (stage.skin!!.apps.pages > 0) { if (!down && stage.mode == Mode.LIST) type(e.keyCode - KeyEvent.KEYCODE_0) } else if (!down && stage.mode == Mode.LIST && stage.skin!!.apps.numbers) {
                val n = Math.floorMod(e.keyCode - KeyEvent.KEYCODE_0 - 1, 10); if (n < stage.apps.size) { stage.selected = n; launch() }
            }
            else -> return super.dispatchKeyEvent(e)
        }
        return true
    }
}
