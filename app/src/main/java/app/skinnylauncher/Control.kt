package app.skinnylauncher

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.Drawable
import android.media.tv.TvContract
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.roundToInt

/** One button of the control center. [lit]: it is on. [step]: Left and Right change it, where the skin shows a list. */
class Key(val id: String, val name: String, val value: String = "", val lit: Boolean = false, val step: ((Int) -> Unit)? = null, val press: () -> Unit)

private val SLEEP = listOf(0, 15, 30, 45, 60, 90, 120)
/** The next choice of the sleep timer up or down from the minutes that are left, and round again at the ends. */
fun nextSleep(left: Int, d: Int) = if (d > 0) SLEEP.firstOrNull { it > left } ?: 0 else if (left == 0) SLEEP.last() else SLEEP.last { it < left }

/** Where an arrow leads among [n] buttons in [columns], after which the gear (-1) stands above and the notice ([n]) below. */
fun nextKey(at: Int, side: Int, down: Int, columns: Int, n: Int, gear: Boolean, note: Boolean): Int = when {
    n == 0 -> at
    at == -1 -> if (down > 0) minOf(columns, n) - 1 else at
    at == n -> if (down < 0) (n - 1) / columns * columns else at
    side != 0 -> if (columns > 1 && at + side in 0 until n && (at + side) / columns == at / columns) at + side else at
    down < 0 -> if (at >= columns) at - columns else if (gear) -1 else at
    down > 0 -> if (at / columns < (n - 1) / columns) minOf(at + columns, n - 1) else if (note) n else at
    else -> at
}

/** Where an arrow leads among buttons that stand anywhere: the nearest one that way. Sideways only to one at the same height. */
fun nextPiece(at: Int, side: Int, down: Int, places: Map<Int, FloatArray>): Int {
    val a = places[at] ?: return at; val along = if (side != 0) 0 else 1; val across = 1 - along; val way = side + down
    fun gap(b: FloatArray) = if (way > 0) b[along] - a[along + 2] else a[along] - b[along + 2]
    fun beside(b: FloatArray) = maxOf(b[across] - a[across + 2], a[across] - b[across + 2], 0f)
    fun middle(b: FloatArray) = kotlin.math.abs(b[across] + b[across + 2] - a[across] - a[across + 2])
    return places.entries.filter { it.key != at && gap(it.value) > -1 && (side == 0 || beside(it.value) == 0f) }.minByOrNull { gap(it.value) * 4 + beside(it.value) * 4 + middle(it.value) * .1f }?.key ?: at
}

/** Where each button that is [here] starts from the left: in a row of equal ones the rest move up when one is missing. Each place is x, y, width, height. */
fun closed(places: Map<String, FloatArray>, here: Set<String>): Map<String, Float> = places.entries.groupBy { listOf(it.value[1], it.value[2], it.value[3]) }.values
    .flatMap { row -> val xs = row.map { it.value[0] }.sorted(); row.sortedBy { it.value[0] }.filter { it.key in here }.mapIndexed { i, one -> one.key to xs[i] } }.toMap()

/** Opens the control center over whatever is on the screen while Home is held. Android lets only an accessibility service see that button. What it may do: res/xml/control.xml. */
class ControlService : AccessibilityService() {
    companion object { private const val FILM = 0xB4; private var now: ControlService? = null; /** Opens it without Home; false when it is off. */ fun open() = now?.let { it.prepare(); it.open(); true } ?: false
         var on = false; private set; private val SEARCH = listOf("android.search.action.GLOBAL_SEARCH", Intent.ACTION_ASSIST); private val PAIR get() = Intent("com.google.android.intent.action.CONNECT_INPUT") }

    private val main = Handler(Looper.getMainLooper()); private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("settings", 0) }; private val shelf by lazy { SkinShelf(this) }; private val sounds by lazy { Sounds(shelf, prefs) }
    private val windows get() = getSystemService(WINDOW_SERVICE) as WindowManager
    private var view: ControlView? = null; private var look: ControlLook? = null; private var held = false; private var downKey = 0; private var page = ""

    override fun onServiceConnected() { on = true; now = this; prepare(); registerReceiver(asleep, IntentFilter(Intent.ACTION_SCREEN_OFF)) }
    override fun onDestroy() { if (on) unregisterReceiver(asleep); on = false; now = null; main.removeCallbacksAndMessages(null); gone(); a2dp?.let { bluetooth?.closeProfileProxy(BluetoothProfile.A2DP, it) }; sounds.release(); worker.shutdown(); super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Turned off some other way: the timer must not turn it off again later. */
    private val asleep = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { setSleep(0); gone() } }

    // ---- the remote ----

    private val hold = Runnable { held = true; if (view?.closing == false) close() else open() }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        if (e.keyCode == KeyEvent.KEYCODE_HOME) {
            if (down) { if (e.repeatCount == 0) { held = false; prepare(); main.postDelayed(hold, 500) } }
            else {
                main.removeCallbacks(hold)
                // a busy TV can hand over both ends of a long press at once, so the clock decides
                if (!held && e.eventTime - e.downTime >= 500) hold.run() else if (!held) { if (view?.closing == false) close(); performGlobalAction(GLOBAL_ACTION_HOME) }
            }
            return true
        }
        // letting go of a button goes to whoever saw it pressed
        if (!down) { val mine = downKey == e.keyCode; downKey = 0; if (mine) released(e.keyCode); return mine }
        if (view?.closing != false) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> arrow(e.keyCode)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> if (downKey != e.keyCode) sounds.play("open")
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MENU -> if (downKey != e.keyCode) sounds.play("close")
            else -> return false   // volume, power and playing go on as always
        }
        downKey = e.keyCode; return true
    }

    private fun arrow(key: Int) {
        val v = view ?: return; val side = when (key) { KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_DPAD_LEFT -> -1; else -> 0 }; val down = when (key) { KeyEvent.KEYCODE_DPAD_DOWN -> 1; KeyEvent.KEYCODE_DPAD_UP -> -1; else -> 0 }
        val keys = v.look.control.keys; val step = v.chosen?.step
        if (side != 0 && keys.columns == 1 && step != null) { step(side); sounds.play(if (side > 0) "forward" else "back"); return refresh() }
        val to = if (v.loose) nextPiece(v.at, side, down, v.places()) else nextKey(v.at, side, down, keys.columns, v.keys.size, v.gear != null, v.note != null); if (to == v.at) return
        v.at = to; sounds.play(if (side + down > 0) "forward" else "back"); v.invalidate()
    }

    private fun released(key: Int) {
        val v = view ?: return; if (v.closing) return
        when (key) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MENU -> { if (page.isNotEmpty()) { val was = page; show(""); v.at = maxOf(0, v.keys.indexOfFirst { it.id == was }) } else close() }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> v.chosen?.press?.invoke()
        }
    }

    // ---- opening and closing ----

    /** Reads the skin as soon as Home goes down, so it is there half a second later. Nothing is read again while the skin stays the same. */
    private fun prepare() {
        val id = prefs.getString("skin", "standard")!!; val dark = prefs.getBoolean("$id/dark", false)
        worker.execute {
            val face = prefs.getString("$id/face", null); val stamp = "$id $dark $face " + if (id.startsWith("my/")) shelf.file(id, "skin.json").lastModified() else 0
            if (look?.stamp == stamp) return@execute
            val new = try { ControlLook(this, shelf, id, dark, stamp, face) } catch (e: Exception) { Log.w("control", "cannot use $id", e); ControlLook(this, shelf, "standard", false, stamp) }
            main.post { look = new; sounds.load(new.id, new.skin) }
        }
    }

    private fun open() = worker.execute { main.post { show() } }.let { }   // after the skin has been read
    private fun show() {
        val l = look ?: return; if (!on) return
        gone(); page = ""; SkinUpdates.look(shelf); listen()
        val v = ControlView(this, l) { gone() }; view = v; refresh()
        val p = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
        val add = Runnable {
            if (view !== v || v.parent != null) return@Runnable
            try { windows.addView(v, p) } catch (e: WindowManager.BadTokenException) { Log.w("control", "cannot be shown", e); view = null; return@Runnable }
            behind(v, l); sounds.play("open"); main.postDelayed(again, 1500)
        }
        val live = l.control.blur && Build.VERSION.SDK_INT >= 31 && windows.isCrossWindowBlurEnabled
        if (!l.control.hasGlass || MainActivity.front != null) return add.run()
        // the TV smears it by itself, and it keeps moving
        if (live) { p.flags = p.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND; p.blurBehindRadius = resources.displayMetrics.heightPixels / 22; v.solid = 0; return add.run() }
        // a film keeps playing: a picture of it would stand still, or be black
        if ((getSystemService(AUDIO_SERVICE) as android.media.AudioManager).isMusicActive) { v.solid = FILM; return add.run() }
        if (Build.VERSION.SDK_INT >= 30) { main.postDelayed(add, 300); picture(v, add) } else add.run()
    }
    /** One picture of the screen, taken just before the control center covers it. Smeared at once and never kept or sent. */
    @TargetApi(30) private fun picture(v: ControlView, then: Runnable) = takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
        override fun onSuccess(shot: ScreenshotResult) {
            val soft = shot.hardwareBuffer.use { b -> Bitmap.wrapHardwareBuffer(b, shot.colorSpace)?.let { it.copy(Bitmap.Config.ARGB_8888, false) } }?.let { clear -> panes(clear, v.look.control.blur) }?.takeIf { !black(it.first) }   // protected films come out black
            main.post { v.behind(soft); if (soft == null) v.solid = FILM; then.run() }
        }
        override fun onFailure(code: Int) { Log.w("control", "no picture of the screen: $code"); main.post(then) }
    })
    /** The frosted middle of the glass and its clearer edge. */
    private fun panes(b: Bitmap, all: Boolean) = smeared(b, 240, if (all) 4 else 2, 3) to smeared(b, 480, 1, 2)
    private fun black(b: Bitmap): Boolean { val a = IntArray(b.width * b.height); b.getPixels(a, 0, b.width, 0, 0, b.width, b.height); return a.count { (it and 0xFFFFFF) != 0 && ((it shr 16 and 255) > 9 || (it shr 8 and 255) > 9 || (it and 255) > 9) } < a.size / 50 }
    /** What the launcher shows right now, smeared. */
    private fun behind(v: ControlView, l: ControlLook) {
        val home = MainActivity.front ?: return
        MainActivity.covered?.invoke(true, l.control.hidesClock)
        if (!l.control.hasGlass) return
        if (l.skin.videos.isNotEmpty()) { v.solid = FILM; return }   // the tape is not in the picture of the window
        val b = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        // two frames later, when the home screen has drawn itself without its clock and button
        val d = home.decorView; d.postOnAnimation { d.postOnAnimation {
            try { PixelCopy.request(home, b, { if (it == PixelCopy.SUCCESS) worker.execute { val soft = panes(b, l.control.blur); main.post { v.behind(soft) } } }, main) } catch (e: IllegalArgumentException) { Log.w("control", "the home screen is not drawn yet", e) }
        } }
    }
    private fun close() { view?.close() }
    private fun gone() { MainActivity.covered?.invoke(false, false); main.removeCallbacks(again); view?.let { if (it.parent != null) windows.removeView(it) }; view = null }
    private val again: Runnable = object : Runnable { override fun run() { refresh(); main.postDelayed(this, 1500) } }

    // ---- the buttons ----

    private fun refresh() {
        val v = view ?: return
        v.clock = clockText(this); v.date = dateText(this)
        v.paged = page.isNotEmpty()
        if (v.paged) return v.set(when (page) { "inputs" -> inputKeys(); "sound" -> soundKeys(); else -> bluetoothKeys() }.take(8), null, null)
        val left = sleepLeft(); val sleep = { d: Int -> setSleep(nextSleep(sleepLeft(), d)) }; val off = Build.VERSION.SDK_INT >= 28
        val more = v.look.control.extra
        val gear = Key("settings", if (look?.control?.title == null) "Settings" else v.look.skin.settingsName) { go(Intent(Settings.ACTION_SETTINGS)) }
        val keys = listOfNotNull(
            wifi().let { Key("wifi", "Wi-Fi", it, it != "Off") { go(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS)) } },
            // no switch to turn it off: most remotes are Bluetooth, and nothing would be left to turn it on with
            if (bluetooth == null) null else Key("bluetooth", "Bluetooth", if (bluetooth!!.isEnabled) "On" else "Off", bluetooth!!.isEnabled) { if (allowed()) { if (bluetooth!!.isEnabled) show("bluetooth") else go(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } },
            if (off) Key("sleep", "Sleep timer", if (left == 0) "Off" else "$left min", left > 0, sleep) { sleep(1); refresh() } else null,
            Key("sound", "Sound output", headphones().firstOrNull { state(it) == BluetoothProfile.STATE_CONNECTED }?.let { nameOf(it) } ?: "TV") { if (allowed()) show("sound") },
            if (inputs().isEmpty()) null else Key("inputs", "Inputs") { show("inputs") },
            Key("accessibility", "Accessibility") { go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
            if ("search" in more && SEARCH.any { packageManager.resolveActivity(Intent(it), 0) != null }) Key("search", "Search") { go(*SEARCH.map(::Intent).toTypedArray()) } else null,
            if ("controller" in more) Key("controller", "Controllers") { go(PAIR, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) } else null,
            if (v.look.control.settings == null) gear else null,
            if ("launcher" in more) Key("launcher", v.look.skin.settingsName) { home("settings") } else null,
            if (v.look.face != null) Key("profile", "Profile picture") { home("icon") } else null,
            if (off) Key("off", "Turn off") { close(); main.postDelayed({ performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }, 450) } else null)
        v.set(keys, gear.takeIf { v.look.control.settings != null }, update())
    }

    private fun update(): Key? {
        val found = SkinUpdates.found; val text = SkinUpdates.text; if (found.isEmpty() && text.isEmpty()) return null
        val one = found.values.singleOrNull(); val name = if (one != null) one.optString("name") + " " + one.optString("version") else if (found.isEmpty()) "Skin update" else "${found.size} skins have updates"
        return Key("note", name, text.ifEmpty { "OK to update" }, true) { SkinUpdates.install(applicationContext, shelf); refresh() }
    }

    private fun wifi(): String {
        val net = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        if (net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) return "Connected"
        return if (Settings.Global.getInt(contentResolver, Settings.Global.WIFI_ON, 0) != 0) "On" else "Off"
    }

    /** Another set of buttons in the same panel; Back leads out of it. */
    private fun show(name: String) { page = name; view?.at = 0; refresh() }
    private fun inputKeys() = inputs().map { i -> Key("inputs", (i.loadCustomLabel(this) ?: i.loadLabel(this) ?: i.id).toString()) { go(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(i.id))) } }

    // ---- Bluetooth and where the sound goes ----

    private val bluetooth by lazy { (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter }
    private var a2dp: BluetoothProfile? = null; private var asked = false
    private val mayUse get() = Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    /** A service cannot ask for a permission itself, so the launcher does. */
    private fun allowed(): Boolean { if (!mayUse) go(Intent(this, MainActivity::class.java).putExtra(MainActivity.ASK, true)); return mayUse }
    private fun listen() {
        if (asked || !mayUse) return
        asked = bluetooth?.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) { a2dp = proxy; refresh() }
            override fun onServiceDisconnected(profile: Int) { a2dp = null; asked = false }
        }, BluetoothProfile.A2DP) == true
    }

    private fun paired(): List<BluetoothDevice> = if (!mayUse) emptyList() else try { bluetooth?.bondedDevices.orEmpty().sortedBy { nameOf(it) } } catch (e: SecurityException) { emptyList() }
    private fun plays(d: BluetoothDevice) = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
    private fun headphones() = paired().filter { plays(it) }
    private fun nameOf(d: BluetoothDevice) = (if (Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name ?: d.address
    private fun state(d: BluetoothDevice) = a2dp?.getConnectionState(d) ?: BluetoothProfile.STATE_DISCONNECTED

    /** Android has these for every app but does not write about them, so a TV may not have them. */
    private fun tell(what: String, d: BluetoothDevice) = try { a2dp?.let { it.javaClass.getMethod(what, BluetoothDevice::class.java).invoke(it, d) } == true }
        catch (e: ReflectiveOperationException) { Log.w("control", "this TV does not allow $what", e.cause ?: e); false }
    /** The TV's own settings when it cannot be done from here. */
    private fun connect(d: BluetoothDevice) { val here = state(d) == BluetoothProfile.STATE_CONNECTED; if (!tell(if (here) "setActiveDevice" else "connect", d) && !here && state(d) == BluetoothProfile.STATE_DISCONNECTED) go(Intent(Settings.ACTION_SOUND_SETTINGS), Intent(Settings.ACTION_SETTINGS)) else refresh() }
    private fun disconnect(d: BluetoothDevice) { tell("disconnect", d); refresh() }

    private fun word(d: BluetoothDevice) = when (state(d)) { BluetoothProfile.STATE_CONNECTED -> "Connected"; BluetoothProfile.STATE_CONNECTING -> "Connecting"; BluetoothProfile.STATE_DISCONNECTING -> "Stopping"; else -> "Paired" }
    private fun soundKeys(): List<Key> {
        val all = headphones(); val on = all.filter { state(it) == BluetoothProfile.STATE_CONNECTED }
        return listOf(Key("sound", "TV", if (on.isEmpty()) "Playing" else "", on.isEmpty()) { on.forEach { disconnect(it) } }) + all.map { d -> Key("bluetooth", nameOf(d), if (on.size == 1 && d in on) "Playing" else word(d), d in on) { connect(d) } }
    }
    private fun bluetoothKeys() = headphones().map { d -> (state(d) == BluetoothProfile.STATE_CONNECTED).let { on -> Key("sound", nameOf(d), word(d), on) { if (on) disconnect(d) else connect(d) } } } +
        paired().filter { !plays(it) }.map { Key("bluetooth", nameOf(it), "Paired") { } } + Key("bluetooth", "Add new") { go(PAIR, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }

    /** A page of the launcher itself. */
    private fun home(page: String) = go(Intent(this, MainActivity::class.java).putExtra(MainActivity.PAGE, page))
    /** Opens the first one this TV has. */
    private fun go(vararg ways: Intent) {
        close()
        for (i in ways) try { return startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { } catch (e: SecurityException) { Log.w("control", "not allowed", e) }
    }

    // ---- the sleep timer ----

    private var sleepAt = 0L
    private val sleepNow = Runnable { sleepAt = 0; performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }
    private fun sleepLeft() = if (sleepAt == 0L) 0 else ((sleepAt - SystemClock.uptimeMillis() + 59_999) / 60_000).toInt().coerceAtLeast(0)
    private fun setSleep(minutes: Int) { main.removeCallbacks(sleepNow); sleepAt = if (minutes == 0) 0 else SystemClock.uptimeMillis() + minutes * 60_000L; if (minutes > 0) main.postAtTime(sleepNow, sleepAt) }
}

/** The part of a skin the control center needs, read from its files. Slow. */
class ControlLook(context: Context, shelf: SkinShelf, val id: String, dark: Boolean, val stamp: String, picked: String? = null) {
    val skin = shelf.load(id, dark); val control = skin.control
    val font = skin.font?.let { shelf.font(id, it) }; val faces = control.fonts.associateWith { shelf.font(id, it) }
    val pictures = control.files.associateWith { shelf.picture(id, it, 1920) ?: throw SkinError("The picture \"$it\" cannot be read") }
    /** The picture the owner picked, for the "profile" button. */
    val face = if ("profile" in control.extra) (picked?.takeIf { it in skin.choices } ?: skin.firstChoice)?.let { shelf.picture(id, it, 320) } else null
    val icons: Map<String, Drawable> = mapOf("wifi" to R.drawable.cc_wifi, "bluetooth" to R.drawable.cc_bluetooth, "sleep" to R.drawable.cc_sleep, "sound" to R.drawable.cc_sound, "inputs" to R.drawable.cc_inputs,
        "accessibility" to R.drawable.cc_accessibility, "off" to R.drawable.cc_off, "settings" to R.drawable.cc_settings, "note" to R.drawable.cc_note, "search" to R.drawable.cc_search, "controller" to R.drawable.cc_controller, "launcher" to R.drawable.cc_settings).mapValues { context.getDrawable(it.value)!!.mutate() }
}

/** Draws the control center the way the skin wants it, on a screen 1920 (or 1440) wide and 1080 high. */
class ControlView(context: Context, val look: ControlLook, private val done: () -> Unit) : View(context) {
    var keys = emptyList<Key>(); private set; var gear: Key? = null; private set; var note: Key? = null; private set
    /** The buttons are devices or inputs with names of their own. */
    var paged = false
    /** What is behind the control center, smeared, or null when there is no picture of it. */
    private var frost: Bitmap? = null; private var edge: Bitmap? = null
    fun behind(panes: Pair<Bitmap, Bitmap>?) { frost = panes?.first; edge = panes?.second; invalidate() }
    /** Without that picture: how solid glass buttons are at least. */
    var solid = 0xEE
    var at = 0; var clock = ""; var date = ""; var closing = false; private set
    val chosen get() = when (at) { -1 -> gear; keys.size -> note; else -> keys.getOrNull(at) }
    private val skin = look.skin; private val k = look.control; private val sw = if (skin.wide) 1920f else 1440f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val hard = Paint().apply { isFilterBitmap = false }; private val r = RectF(); private val wide = RectF((sw - 1920) / 2, 0f, (sw + 1920) / 2, 1080f); private val glass = Glass(); private val src = Rect(); private val path = Path()
    private var since = 0L; private var last = 0L; private val grown = HashMap<Int, Float>()

    fun set(keys: List<Key>, gear: Key?, note: Key?) {
        val first = this.keys.isEmpty(); val onNote = this.keys.isNotEmpty() && at == this.keys.size
        this.keys = keys; this.gear = gear; this.note = note; at = if (onNote && note != null) keys.size else at.coerceIn(if (gear != null) -1 else 0, maxOf(keys.size - 1, 0))
        if (first) at = if (k.start == "settings" && gear != null) -1 else maxOf(0, keys.indexOfFirst { it.id == k.start })
        if (loose) spots = closed(k.pieces.mapValues { floatArrayOf(it.value.x, it.value.y, it.value.width, it.value.height) }, keys.mapTo(HashSet()) { it.id }); invalidate()
    }
    /** The buttons stand where the skin puts them, each on its own. */
    val loose get() = !paged && k.pieces.isNotEmpty()
    private var spots = emptyMap<String, Float>()
    private fun look(i: Int) = if (loose) k.pieces.getValue(keys[i].id) else k.keys
    private fun left(i: Int) = if (loose) spots.getValue(keys[i].id) else k.keys.x + i % k.keys.columns * (k.keys.width + k.keys.gap)
    private fun top(i: Int) = if (loose) look(i).y else k.keys.y + i / k.keys.columns * (k.keys.height + k.keys.rowGap)
    private fun under() = if (keys.isEmpty()) k.keys.y else keys.indices.maxOf { top(it) + look(it).height }
    private fun noteY() = if (k.note.y >= 0) k.note.y else under() + k.note.rowGap
    /** Left, top, right and bottom of everything that can be chosen. */
    fun places(): Map<Int, FloatArray> {
        fun at(l: Keys, x: Float, y: Float) = floatArrayOf(x, y, x + l.width, y + l.height)
        val all = keys.indices.associateWith { at(look(it), left(it), top(it)) }.toMutableMap()
        if (gear != null) k.settings?.let { all[-1] = at(it, it.x, it.y) }; if (note != null) all[keys.size] = at(k.note, k.note.x, noteY()); return all
    }
    fun close() { if (closing) return; closing = true; since = 0; invalidate() }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); if (since == 0L) since = now; val dt = ((now - last) / 1000f).coerceAtMost(.05f); last = now
        val t = ((now - since) / k.time(closing)).coerceIn(0f, 1f); val here = if (closing) 1 - t else t   // here: how much of it has arrived
        val z = height / 1080f; c.save(); c.translate((width - sw * z) / 2, 0f); c.scale(z, z)
        p.shader = null; p.style = Paint.Style.FILL; if (k.blur) frost?.let { p.color = (here * 255).toInt() shl 24 or 0xFFFFFF; c.drawBitmap(it, null, wide, p) }; p.color = (k.dim * 255 * here).toInt() shl 24; val side = (width / z - sw) / 2 + 2; c.drawRect(-side, 0f, sw + side, 1080f, p)
        // where everything stands: the notice under the last row, and the panel as high as what is in it
        val under = under(); val noteY = noteY()
        val high = if (k.height > 0) k.height else (if (note != null) noteY + k.note.height else under) + k.pad - k.y
        val layer = move(c, t, high)
        panel(c, high)
        if (k.title != null) words(c, k.title, k.titleText)
        words(c, k.clock, clock); words(c, k.date, date)
        var moving = false
        fun place(i: Int, look: Keys, x: Float, y: Float, w: Float, key: Key, bare: Boolean = false) {
            val goal = if (i == at) look.selected.grow else 1f; val old = grown[i] ?: goal
            val g = if (!skin.smooth || kotlin.math.abs(goal - old) < .002f) goal else old + (goal - old) * (1 - Math.exp(-dt * 18.0).toFloat()); grown[i] = g; if (g != goal) moving = true
            c.save(); c.scale(g, g, x + w / 2, y + look.height / 2); key(c, look, x, y, w, key, i == at, bare); c.restore()
        }
        // the chosen one last, so it lies over the ones next to it
        for (i in keys.indices.sortedBy { it == at }) look(i).let { place(i, it, left(i), top(i), it.width, keys[i], bare = it.style == "icon" && !paged) }
        gear?.let { place(-1, k.settings!!, k.settings.x, k.settings.y, k.settings.width, it, bare = true) }
        note?.let { place(keys.size, k.note, k.note.x, noteY, k.note.width, it) }
        if (skin.scanlines > 0) { p.color = -1; p.shader = lines; c.drawRect(k.x, k.y, k.x + k.width, k.y + high, p); p.shader = null }
        c.restoreToCount(layer); if (k.open == "static") tube(c, t)
        c.restore()
        if (t < 1 || moving) postInvalidateOnAnimation() else if (closing) post(done)
    }

    private val lines by lazy { scanlines(skin.scanlines) }

    // ---- coming and going ----

    /** Puts the panel where it is at this moment of its way in or out. Returns what to restore to. */
    private fun move(c: Canvas, t: Float, high: Float): Int {
        val before = c.save()
        when (k.open) {
            "slide" -> { val e = if (closing) t * t else (1 - t) * (1 - t) * (1 - t); val z = 1 - .05f * e; c.translate((sw + 60 - k.x) * e, 0f); c.scale(z, z, k.x + k.width, k.y + high / 2) }
            "drop" -> {   // falls, bounces twice on its ropes; dips a little before it is pulled up
                val e = if (closing) { val u = t; 2.4f * u * u * u - 1.4f * u * u } else 1 - bounce(t); val dot = maxOf(1, k.pixels)
                c.translate(0f, (-(k.y + high + 60) * e / dot).roundToInt() * dot.toFloat())
            }
            "fade" -> { val see = if (closing) 1 - t else t; if (see < 1) c.saveLayerAlpha(k.x - 200, 0f, k.x + k.width + 200, 1080f, (see * 255).toInt()) }
            "static" -> if (closing) {   // an old TV going off: down to a line, then to a dot
                val a = (t / .55f).coerceAtMost(1f); val b = ((t - .55f) / .45f).coerceIn(0f, 1f); c.scale(1 - b * b, maxOf(.006f, (1 - a) * (1 - a)), sw / 2, 540f)
            } else if (t < .45f) c.clipRect(0f, 0f, 0f, 0f) else { val u = 1 - (t - .45f) / .55f; c.translate(0f, (cos(u * 9f) * u * u * 90)) }   // the picture catches hold
        }
        return before
    }
    private fun bounce(t: Float): Float { val n = 7.5625f; return if (t < .3636f) n * t * t else if (t < .7273f) { val u = t - .5455f; n * u * u + .75f } else if (t < .9091f) { val u = t - .8182f; n * u * u + .9375f } else { val u = t - .9545f; n * u * u + .984375f } }

    /** The noise of an empty channel before the picture, and the bright line after it. */
    private fun tube(c: Canvas, t: Float) {
        if (closing) { val a = (t * 1.8f).coerceAtMost(1f) * if (t < 1) 1 else 0; p.color = ((a * a * 230).toInt() shl 24) or 0xFFFFFF; val b = ((t - .55f) / .45f).coerceIn(0f, 1f); val w = sw / 2 * (1 - b * b); val h = maxOf(3f, 540 * (1 - (t / .55f).coerceAtMost(1f)).let { it * it }); if (t > .3f) c.drawRect(sw / 2 - w, 540 - h, sw / 2 + w, 540 + h, p); return }
        val solid = if (t < .45f) 1f else 1 - (t - .45f) / .55f; if (solid <= 0) return
        src.set(0, 0, 160, 90); src.offset((Math.random() * 96).toInt(), (Math.random() * 166).toInt()); r.set(0f, 0f, sw, 1080f); hard.alpha = (solid * 255).toInt()
        c.save(); path.rewind(); path.addRoundRect(r, k.corner, k.corner, Path.Direction.CW); c.clipPath(path); c.drawBitmap(noise, src, r, hard); c.restore(); hard.alpha = 255
    }

    // ---- drawing ----

    private fun panel(c: Canvas, high: Float) {
        r.set(k.x, k.y, k.x + k.width, k.y + high); p.style = Paint.Style.FILL
        if (k.background ushr 24 != 0) { p.color = -1; p.shader = LinearGradient(k.x, k.y, k.x + k.width * .4f, k.y + high, k.background, k.backgroundEnd, Shader.TileMode.CLAMP); c.drawRoundRect(r, k.corner, k.corner, p); p.shader = null }
        if (k.borderWidth > 0) { p.style = Paint.Style.STROKE; p.strokeWidth = k.borderWidth; p.color = k.border; c.drawRoundRect(r, k.corner, k.corner, p); p.style = Paint.Style.FILL }
        val o = k.picture ?: return; val b = look.pictures[o.image]!!; val dot = maxOf(1, k.pixels); val x = k.x - o.x; val y = k.y - o.y
        // a picture made for the highest panel: a lower one leaves out some of its middle and keeps the foot
        val foot = minOf((k.foot / dot).toInt(), b.height); val top = ((k.y + high - y) / dot).toInt().coerceIn(foot, b.height) - foot
        src.set(0, 0, b.width, top); r.set(x, y, x + b.width * dot, y + top * dot); c.drawBitmap(b, src, r, if (k.pixels > 0) hard else p.also { it.color = -1 })
        src.set(0, b.height - foot, b.width, b.height); r.set(x, y + top * dot, x + b.width * dot, y + (top + foot) * dot); c.drawBitmap(b, src, r, if (k.pixels > 0) hard else p)
    }

    private fun solid(color: Int, like: Int) = (((color ushr 24) * (like ushr 24) / 255) shl 24) or (color and 0xFFFFFF)

    private fun key(c: Canvas, l: Keys, x: Float, y: Float, w: Float, key: Key, on: Boolean, bare: Boolean) {
        val s = l.selected; r.set(x, y, x + w, y + l.height); p.style = Paint.Style.FILL; p.shader = null
        if (on && s.shadow > 0) for (n in 1..6) { p.color = (s.shadow * 22).toInt() shl 24; val d = n * 5f; c.drawRoundRect(x - d, y - d + 12, x + w + d, y + l.height + d + 12, l.corner + d, l.corner + d, p) }
        val back = if (on && s.background ushr 24 != 0) s.background else l.background
        val f = frost; if (l.glass && f != null && !on) glass.draw(c, listOf(Behind(f, wide, edge = edge)), x, y, w, l.height, l.corner, l.bend, l.push) { p.color = if (light(l.color) > .5f) readable(back, f.brightness(r, wide)) else back; c.drawRect(r, p) }
        else if (back ushr 24 != 0) { p.color = if (l.glass && f == null && !on) (maxOf(back ushr 24, solid) shl 24) or (back and 0xFFFFFF) else back; c.drawRoundRect(r, l.corner, l.corner, p) }
        if (!on) shine(c, p, x, y, w, l.height, l.corner, l.shine)
        (if (on) l.selectedOverlay ?: l.overlay else l.overlay)?.let { o -> val b = look.pictures[o.image]!!; val dot = maxOf(1, k.pixels); r.set(x - o.x, y - o.y, x - o.x + b.width * dot, y - o.y + b.height * dot); c.drawBitmap(b, null, r, if (k.pixels > 0) hard else p.also { it.color = -1 }) }
        if (on && s.borderWidth > 0) { val g = s.borderGap + s.borderWidth / 2; p.style = Paint.Style.STROKE; p.strokeWidth = s.borderWidth; p.color = s.border; c.drawRoundRect(x - g, y - g, x + w + g, y + l.height + g, l.corner + g, l.corner + g, p); p.style = Paint.Style.FILL }
        val color = if (on) s.color else l.color
        if (l.iconSize > 0) {
            val stacked = l.style == "stacked"; val round = l.iconBackground ushr 24 != 0 && !bare; val ring = if (round) l.iconSize * 1.9f else l.iconSize
            val cx = if (bare || stacked) x + w / 2 else x + l.iconX + ring / 2; val cy = if (l.textY > 0 && !bare) y + l.iconY + l.iconSize / 2 else y + l.height / 2
            if (round) { p.color = if (on || key.lit) l.iconOn else l.iconBackground; c.drawCircle(cx, cy, ring / 2, p) }
            icon(c, key.id, cx, cy, l.iconSize, if (round) l.iconColor else if (on) s.color else if (key.lit && l.iconLit ushr 24 != 0) l.iconLit else l.iconColor, l.ownColors)
        }
        if (bare) return
        val name = k.names[key.id]?.takeIf { !paged } ?: if (key.id == "note" && l.columns == 1) (if (l.iconSize > 0) "" else "! ") + "${key.name}: ${key.value}" else key.name
        val value = if (l.hideOff && !key.lit && key.value == "Off") "" else key.value
        if (l.columns == 1) {
            val pad = l.textX; val end = if (l.iconSize > 0) l.iconX else pad; val ty = y + (l.height - l.size * 1.17f) / 2 + l.size * .06f; val v = if (key.id == "note") "" else if (on && key.step != null) "◄ ${key.value} ►" else key.value
            text(c, name, x + pad, ty, l.size, color, 400, max = if (v.isEmpty()) w - pad - end else w * .55f, plain = on, face = l.font, shadow = if (on) 0 else l.shadow)
            text(c, v, x + w - end, ty, l.size, if (on) color else l.valueColor, 400, right = true, max = w * .42f, plain = on, face = l.font, shadow = if (on) 0 else l.shadow); return
        }
        if (l.style == "stacked") return text(c, name, x + w / 2, y + l.textY, l.size, color, l.weight, max = w - 16, face = l.font, shadow = if (on) 0 else l.shadow, center = true)
        val tx = x + l.textX; val room = w - l.textX - 8; val words = name.split('\n').let { if (l.hideOff && value.isNotEmpty()) it.take(1) else it }; val pitch = l.size * 1.24f; val under = if (value.isEmpty()) 0f else l.valueSize * 1.25f
        var ty = if (l.textY > 0) y + l.textY + if (words.size == 1 && under == 0f) pitch / 2 else 0f else y + (l.height - words.size * pitch - under) / 2
        for (one in words) { text(c, one, tx, ty, l.size, color, l.weight, max = room, face = l.font, shadow = if (on) 0 else l.shadow); ty += pitch }
        text(c, value, tx, ty, l.valueSize, if (on) solid(s.color, l.valueColor) else l.valueColor, 400, max = room, face = l.font, shadow = if (on) 0 else l.shadow)
    }

    private fun icon(c: Canvas, id: String, cx: Float, cy: Float, size: Float, color: Int, asIs: Boolean) {
        if (id == "profile") { val b = look.face ?: return; c.save(); path.rewind(); path.addCircle(cx, cy, size / 2, Path.Direction.CW); c.clipPath(path); p.color = -1; r.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2); c.drawBitmap(b, null, r, p); c.restore(); return }
        val own = k.icons[id]?.let { look.pictures[it] }; val h = size / 2
        if (own != null) { val q = if (k.pixels > 0) hard else p; q.colorFilter = if (asIs) null else PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN); q.alpha = 255; r.set(dots(cx - h), dots(cy - h), dots(cx - h) + size, dots(cy - h) + size); c.drawBitmap(own, null, r, q); q.colorFilter = null; return }
        val d = look.icons[id] ?: return; d.setTint(color); d.setBounds((cx - h).roundToInt(), (cy - h).roundToInt(), (cx + h).roundToInt(), (cy + h).roundToInt()); d.draw(c)
    }
    /** On the skin's own big pixels. */
    private fun dots(v: Float) = if (k.pixels > 0) (v / k.pixels).roundToInt() * k.pixels.toFloat() else v

    private fun words(c: Canvas, w: Words?, s: String) { if (w != null) text(c, s, w.x, w.y, w.size, w.color, w.weight, w.right, face = w.font, shadow = w.shadow) }
    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, weight: Int, right: Boolean = false, max: Float = 0f, plain: Boolean = false, face: String? = null, shadow: Int = 0, center: Boolean = false) {
        if (s.isEmpty()) return
        p.style = Paint.Style.FILL; p.shader = null; p.textSize = size; p.typeface = (if (face == null) look.font else look.faces[face]) ?: sans(weight)
        var t = if (skin.uppercase) s.uppercase() else s
        if (max > 0 && p.measureText(t) > max) { while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1); t = t.trimEnd() + "…" }
        val left = dots(if (right) x - p.measureText(t) else if (center) x - p.measureText(t) / 2 else x); val base = dots(y - p.ascent()); val f = skin.fringe
        if (shadow ushr 24 != 0) { val d = maxOf(size / 24, k.pixels.toFloat(), 2f); p.color = shadow; c.drawText(t, left + d, base + d, p) }
        if (f > 0 && !plain) { p.color = 0x66FF00FF; c.drawText(t, left - f, base, p); p.color = 0x6600FFFF; c.drawText(t, left + f, base, p) }
        p.color = color; c.drawText(t, left, base, p)
    }
}
