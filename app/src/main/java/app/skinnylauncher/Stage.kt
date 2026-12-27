package app.skinnylauncher

import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Mode { LIST, MOVE, OPTIONS, MENU, PHONE }

/** One line of Settings: a name, its value, and whether Left/Right change it. */
/** [heading] stands above the line, where a new part of the menu begins. [page]: OK opens another page. */
/** How much wider than the tile a whole logo is drawn: most have empty room at the sides. */
private const val LOGO = 1.12f
const val FACE = 100

class Line(val name: String, val value: String = "", val steps: Boolean = false, val heading: String = "", val page: Boolean = false)

/** The first place on screen, so that [at] is in view and, when there is room, one more after it. */
fun firstShown(at: Int, seen: Int, count: Int) = (at - seen + 2).coerceAtMost(at).coerceAtMost(count - seen).coerceAtLeast(0)

/** Where Up or Down leads in a grid of [n] places. No row there: stay. A shorter last row: its last place. */
fun gridRow(from: Int, down: Int, columns: Int, n: Int): Int {
    val row = from / columns + down
    return if (row < 0 || row > (n - 1) / columns) from else (from + down * columns).coerceAtMost(n - 1)
}

/** Where Left or Right leads in a grid of [n] places: never into another row. */
fun gridSide(from: Int, side: Int, columns: Int, n: Int): Int { val to = from + side; return if (to in 0 until n && Math.floorDiv(to, columns) == from / columns) to else from }

/** The noise of a channel with nothing on it. */
val noise: Bitmap by lazy { val rnd = java.util.Random(7); Bitmap.createBitmap(IntArray(256 * 256) { val v = rnd.nextInt(200) + 20; (255 shl 24) or (v shl 16) or (v shl 8) or v }, 256, 256, Bitmap.Config.ARGB_8888) }
fun scanlines(strength: Float): BitmapShader { val b = Bitmap.createBitmap(1, 6, Bitmap.Config.ARGB_8888); for (y in 3..5) b.setPixel(0, y, (255 * strength * .053f).toInt() shl 24); return BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
/** The same few sizes come back in every frame. Only used while drawing. */
private val shines = android.util.LruCache<Triple<Float, Float, Int>, LinearGradient>(32)
/** The line of light round a piece of glass: bright at the top left, almost gone in the middle, back at the bottom right. */
fun shine(c: Canvas, p: Paint, x: Float, y: Float, w: Float, h: Float, corner: Float, color: Int) {
    if (color ushr 24 == 0) return
    fun by(k: Float) = (((color ushr 24) * k).toInt() shl 24) or (color and 0xFFFFFF)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = -1; val key = Triple(w, h, color)
    p.shader = shines.get(key) ?: LinearGradient(0f, 0f, w * .2f, h, intArrayOf(color, by(.2f), by(.65f)), null, Shader.TileMode.CLAMP).also { shines.put(key, it) }
    c.save(); c.translate(x, y); c.drawRoundRect(.75f, .75f, w - .75f, h - .75f, corner - .75f, corner - .75f, p); c.restore(); p.shader = null; p.style = Paint.Style.FILL
}
fun sans(weight: Int): Typeface = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, weight, false) else Typeface.create(if (weight < 400) "sans-serif-light" else "sans-serif", if (weight >= 600) Typeface.BOLD else 0)

/** Tiny and smeared out; blown up again it looks like frosted glass and costs nothing to draw. */
fun frosted(b: Bitmap) = smeared(b, 96, 3, 3)

/** Draws the skin. It only paints what it is told; MainActivity decides what happens. */
class Stage(context: Context) : View(context) {
    var skin: Skin? = null; private set
    private var font: Typeface? = null; private var faces = emptyMap<String, Typeface>(); private var wallpaper: Bitmap? = null
    var apps: List<App> = emptyList()
    var selected = 0; var mode = Mode.LIST
    var lines: List<Line> = emptyList(); var line = 0; var title = ""
    /** The app to go back to from the Settings button. */
    var lastApp = 0
    var code: Array<BooleanArray>? = null; var progress = ""
    /** The words next to the QR code: how many lines down, the text, and whether it is the important one. */
    var beside: List<Triple<Float, String, Boolean>> = emptyList()
    var winding = 0; var clock = ""; var date = ""; var notice = ""
    private var scroll = -1f; private var grow = FloatArray(0); private var squiggleAt = 0L; private var squiggleDir = 1; private var openAt = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val r = RectF(); private val path = Path(); private val src = Rect()
    private var lastDraw = 0L; private val hard = Paint().apply { isFilterBitmap = false }   // hard: no smoothing, for pixel art
    /** The screen is really on show: a scene stands still otherwise. */
    var awake = false; set(v) { field = v; if (v) invalidate() }
    private var scene: ScenePainter? = null; private var extras = emptyMap<String, Bitmap>(); private val small = HashMap<Pair<Bitmap, Int>, Bitmap>()
    /** A small picture of the skin that is looked at in Settings, shown while its line is chosen. */
    var preview: Bitmap? = null
    /** The picture picked from the skin's choices. */
    var picked: String? = null
    /** Pictures shown in a menu instead of its lines, one for each line. */
    var gallery = emptyList<String>()
    /** The place of the picture at the top, far behind the buttons so it never is one of them. */
    val onFace get() = selected == apps.size + FACE
    val faceColumns get() = if (gallery.size > 9) 4 else 3
    /** The preview belongs to this many lines from the top, and is gone on the rest. */
    var previewLines = 0
    /** Which skin out of how many the preview shows. */
    var dots = 0 to 0
    private var frost: Bitmap? = null; private var opened = 0f   // frost: the wallpaper seen through frosted glass; opened: how far a docked grid is up
    private var hopAt = 0L; private var hopFor = 0

    /** The skin's own pictures for apps. */
    var icons = emptyMap<String, Bitmap>(); set(v) { field = v; small.clear(); invalidate() }
    private fun icon(i: Int) = icons[apps.getOrNull(i)?.id ?: "settings"]

    fun dress(skin: Skin, faces: Map<String, Typeface>, wallpaper: Bitmap?, scene: ScenePainter?, extras: Map<String, Bitmap>) {
        this.skin = skin; this.faces = faces; this.font = skin.font?.let { faces[it] }; icons = emptyMap(); bar[0] = -1f; this.wallpaper = wallpaper; this.scene = scene; this.extras = extras; small.clear(); scroll = -1f; opened = 0f; openAt = 0
        poster = null; lastPoster = null; inShelf = false; rowAt = 0; rowScroll = 0f; lift = 0f; glide = -1f; speed = FloatArray(0)
        frost = if (!skin.glass) null else if (wallpaper != null) frosted(wallpaper) else glow(null); invalidate()
    }

    /** This skin as a small picture. Works away from the screen and on any thread. */
    fun snapshot(w: Int, h: Int): Bitmap { away = true; layout(0, 0, w, h); return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF000000.toInt()); onDraw(Canvas(it)) } }
    private var away = false

    // ---- the shelf: what the chosen app has to show ----

    private var poster: Poster? = null; private var lastPoster: Poster? = null; private var posterAt = 0L
    /** The arrows move through the shows, and the apps are out of the way. */
    var inShelf = false; private var lift = 0f; private var glide = -1f; private var speed = FloatArray(0); private var enteredAt = 0L; private var lastMode = Mode.LIST
    /** Tells which app is chosen, each time that changes. */
    var onChosen: (() -> Unit)? = null; private var told = ""
    /** The page number being typed on the remote. */
    var typed = ""
    fun show(p: Poster?, now: Boolean = false) { if (p?.key == poster?.key && p?.row === poster?.row) return; posterFrom = if (selected == posterFor) p?.index?.compareTo(poster?.index ?: 0) ?: 1 else selected - posterFor; posterFor = selected; lastPoster = poster; poster = p; posterAt = if (now) -5000 else SystemClock.uptimeMillis(); invalidate() }
    val shown get() = poster; private var posterFrom = 1; private var posterFor = 0

    private fun fade() = ((SystemClock.uptimeMillis() - posterAt) / skin!!.animations.backgroundMs).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    /** Both pictures while one turns into the other, with how solid each is. */
    private fun posters(): List<Pair<Poster, Float>> { val f = fade(); return listOfNotNull(lastPoster?.takeIf { f < 1 }?.let { it to if (poster == null) 1 - f else 1f }, poster?.let { it to f }) }

    private fun shelf(c: Canvas, s: Skin, sw: Float): Boolean {
        val words = s.shelf ?: return false
        val style = s.animations.background; val f = fade(); val moves = style == "slide" || style == "static"
        for ((q, a0) in posters()) {
            val new = q === poster; if (style == "static" && f < 1 && new == f < .5f && lastPoster != null) continue
            val a = if (f < 1 && (style == "slide" || style == "static") && poster != null) 1f else a0
            c.save(); if (style == "slide" && f < 1 && poster != null) c.translate((if (new) 1 - f else -f) * if (posterFrom < 0) -sw else sw, 0f)
            val see = (a * 255).toInt() shl 24 or 0xFFFFFF; p.shader = null; p.style = Paint.Style.FILL; p.color = see
            val b = q.picture; val wide = wide(b)
            r.set(0f, 0f, sw, 1080f); if (!wide) c.drawBitmap(q.frost, null, r, p)
            if (b != null && wide) {   // settles gently into its place
                r.set(cover(b, sw, settling(q))); c.drawBitmap(b, null, r, p)
            } else if (b != null) {
                val h = 600f; val w = h * b.width / b.height; val x = sw - w - 150; r.set(x, 160f, x + w, 160 + h)
                c.save(); path.rewind(); path.addRoundRect(r, 24f, 24f, Path.Direction.CW); c.clipPath(path); c.drawBitmap(b, null, r, p); c.restore()
            }
            if (moves) shades(c, s, sw, a)
            c.restore()
        }
        // once over both looks the same as once over each, and is half the work
        if (!moves) posters().maxOfOrNull { it.second }?.let { shades(c, s, sw, it) }
        if (style == "static" && f < 1) { static(c, sw, (sin(f * Math.PI) * 235).toInt()) }
        return fade() < 1f || (poster?.picture != null && SystemClock.uptimeMillis() - posterAt < 1400)
    }

    private fun wide(b: Bitmap?) = b != null && b.width > b.height * 1.3f
    /** A new picture settles gently into its place. */
    private fun settling(q: Poster) = 1.06f - .06f * if (q === poster) ((SystemClock.uptimeMillis() - posterAt) / 1400f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) } else 1f
    private var shadeOf = 0f to 0f; private var dark: Bitmap? = null
    /** Darker towards the bottom and the left. A small picture blown up: one layer for the graphics chip, two gradients were two. */
    private fun shades(c: Canvas, s: Skin, sw: Float, a: Float) {
        val k = (s.shelf?.shade ?: 1f); if (k <= 0) return
        if (shadeOf != k to sw || dark == null) { shadeOf = k to sw; dark = Bitmap.createBitmap(IntArray(240 * 135) { i ->
            val low = k * 0xD0 / 255 * (((i / 240 + .5f) * 8 - 380) / 700).coerceIn(0f, 1f); val left = k * 0x90 / 255 * (1 - (i % 240 + .5f) / 240 / .62f).coerceIn(0f, 1f)
            ((1 - (1 - low) * (1 - left)) * 255).roundToInt() shl 24
        }, 240, 135, Bitmap.Config.ARGB_8888) }
        p.shader = null; p.style = Paint.Style.FILL; p.color = (a * 255).toInt() shl 24 or 0xFFFFFF; r.set(0f, 0f, sw, 1080f); c.drawBitmap(dark!!, null, r, p)
    }

    private fun static(c: Canvas, sw: Float, solid: Int) { src.set(0, 0, 160, 90); src.offset((Math.random() * 96).toInt(), (Math.random() * 166).toInt()); r.set(0f, 0f, sw, 1080f); hard.alpha = solid; c.drawBitmap(noise, src, r, hard); hard.alpha = 255 }

    /** Gives the picture of a show once it is loaded. */
    var art: (Show) -> Bitmap? = { null }
    var rowAt = 0; private var rowScroll = 0f; private var cardGrow = FloatArray(0)

    /** The shows side by side, like posters on a shelf. True while something moves. */
    private fun posterRow(c: Canvas, s: Skin, sw: Float, q: Poster, see: Float, dt: Float): Boolean {
        val m = s.shelf?.posters ?: return false; val pick = m.selected ?: s.apps.selected; val bigger = (m.selected?.grow ?: 1.07f) - 1; var moving = false; val now = q === poster; val list = q.row
        fun shape(show: Show) = art(show)?.let { it.width.toFloat() / it.height } ?: show.shape
        fun high(show: Show) = if (shape(show) < 1.2f) m.height else m.height * .7f   // wide ones are lower, or only three would fit
        val left = FloatArray(list.size + 1); left[0] = m.x; for (i in list.indices) left[i + 1] = left[i] + high(list[i]) * shape(list[i]) + m.gap
        if (now) {
            val at = rowAt.coerceIn(0, list.size - 1); val a = left[at]; val b = left[at + 1] - m.gap; var to = rowGoal
            if (a - to < m.x) to = a - m.x; if (b - to > sw - m.x) to = b - sw + m.x; rowGoal = to
            if (abs(rowScroll - to) > .5f) { rowScroll += (to - rowScroll) * (1 - Math.exp(-dt * 14.0).toFloat()); moving = true } else rowScroll = to
            if (cardGrow.size != list.size) cardGrow = FloatArray(list.size)
            for (i in list.indices) { val g = if (inShelf && i == at) 1f else 0f; if (abs(cardGrow[i] - g) > .004f) { cardGrow[i] += (g - cardGrow[i]) * (1 - Math.exp(-dt * 16.0).toFloat()); moving = true } else cardGrow[i] = g }
        }
        val scroll = if (now) rowScroll else 0f; val solid = (see * 255).toInt()
        for (i in list.indices) if (i == 0 || list[i].section != list[i - 1].section) {
            var end = i; while (end < list.size && list[end].section == list[i].section) end++
            val top = m.bottom - (i until end).maxOf { high(list[it]) }; val x = maxOf(left[i] - scroll, minOf(m.x, left[end] - m.gap - scroll - 200))   // the name stays in view as long as its row does
            if (x < sw && left[end] - scroll > 0) text(c, list[i].section, x, top - m.headingSize * 2.1f, m.headingSize, alpha(m.color, see), 700, face = m.font, max = maxOf(200f, left[end] - m.gap - scroll - x))
        }
        val order = list.indices.sortedBy { if (now) cardGrow.getOrElse(it) { 0f } else 0f }
        for (i in order) {
            val show = list[i]; val g = if (now) cardGrow.getOrElse(i) { 0f } else 0f; val h0 = high(show); val w0 = h0 * shape(show); val x0 = left[i] - scroll; if (x0 > sw + 20 || x0 + w0 < -20) continue
            val k = 1 + bigger * g; val w = w0 * k; val h = h0 * k; val x = x0 - (w - w0) / 2; val y = m.bottom - h0 - (h - h0) / 2; val b = art(show); val round = m.corner * k
            if (g > .02f) { r.set(x - w * .3f, y - h * 30 / 56 + 18, x + w * 1.3f, y + h * 86 / 56 + 18); p.shader = null; p.color = (pick.shadow * g * see * 255).toInt() shl 24; c.drawBitmap(shadow, null, r, p) }
            if (b == null) { box(c, x, y, w, h, round, alpha(0x24FFFFFF, see)); text(c, show.title, x + w / 2, y + h / 2 - 14, 24f, alpha(m.color, see * .8f), center = true, face = m.font, max = w - 24) }
            else { c.save(); path.rewind(); r.set(x, y, x + w, y + h); path.addRoundRect(r, round, round, Path.Direction.CW); c.clipPath(path); p.shader = null; p.color = solid shl 24 or 0xFFFFFF; c.drawBitmap(b, null, r, p); c.restore() }
            if (g > .5f) {
                val away = pick.borderGap; box(c, x - away, y - away, w + 2 * away, h + 2 * away, round + away, 0, alpha(pick.border, see), pick.borderWidth)
                wear(m.font, 600); p.textSize = 28f; val half = minOf(p.measureText(show(show.title)), 700f) / 2 + 10; text(c, show.title, (x + w / 2).coerceIn(m.x + half, sw - m.x - half), y + h + away + 14, 28f, alpha(m.color, see), 600, center = true, face = m.font, max = 700f)
            }
        }
        return moving
    }
    private var rowGoal = 0f
    fun firstPoster() { rowAt = 0; rowGoal = 0f; rowScroll = 0f; cardGrow = FloatArray(0) }

    private fun shelfWords(c: Canvas, s: Skin, sw: Float, dt: Float): Boolean {
        val w = s.shelf ?: return false; var moving = false; val down = lift * 170
        for ((q, _) in posters()) {
            val see = (if (q === poster) fade() * 2 - 1 else 1 - fade() * 2).coerceAtLeast(0f);   // one after the other, or the words run together
            if (q.row.isNotEmpty()) { if (see > 0) moving = posterRow(c, s, sw, q, see, dt) || moving; continue }
            val about = w.about; val lines = if (about == null) emptyList() else wrap(q.about, about, w.width); val low = down + if (about == null) 0f else (2 - lines.size) * about.size * 1.3f
            val t = w.logo
            if (q.bare && t != null && q.picture != null) {
                val b = q.logo
                if (b == null) text(c, q.title, t.x, t.bottom + down - w.title.size * 1.2f, w.title.size, alpha(w.title.color, see), w.title.weight, face = w.title.font, max = w.width)
                else { val z = minOf(t.width / b.width, t.height / b.height); r.set(t.x, t.bottom + down - b.height * z, t.x + b.width * z, t.bottom + down); p.shader = null; p.color = (see * 255).toInt() shl 24 or 0xFFFFFF; c.drawBitmap(b, null, r, p) }
            }
            // other wide artwork has the title in it already
            else if (q.picture == null || q.picture.width <= q.picture.height * 1.3f) text(c, q.title, w.title.x, w.title.y + low, w.title.size, alpha(w.title.color, see), w.title.weight, face = w.title.font, max = w.width)
            if (about != null) lines.forEachIndexed { i, l -> text(c, l, about.x, about.y + low + i * about.size * 1.3f, about.size, alpha(about.color, see), about.weight, face = about.font) }
        }
        val q = poster ?: return moving; if (q.count < 2) return moving
        val x = sw / 2 - (q.count - 1) * 13f; p.shader = null; p.style = Paint.Style.FILL
        val under = if (w.dots > 0) w.dots - down else w.about?.let { it.y + it.size * 2.6f + 34 } ?: (w.title.y + w.title.size * 1.2f + 30)
        for (i in 0 until q.count) { p.color = alpha(if (i == q.index) -1 else 0x66FFFFFF, if (w.dots > 0) lift else 1f); c.drawCircle(x + i * 26, under + down, if (i == q.index) 7f else 5f, p) }
        return moving
    }

    /** At most two lines. */
    private fun wrap(t: String, w: Words, room: Float): List<String> {
        if (t.isBlank()) return emptyList()
        p.textSize = w.size; wear(w.font, w.weight); val lines = arrayListOf("")
        for (word in t.split(Regex("\\s+"))) { val longer = (lines.last() + " " + word).trim(); if (p.measureText(show(longer)) <= room || lines.last().isEmpty()) lines[lines.size - 1] = longer else if (lines.size < 2) lines += word else { lines[1] = lines[1].trimEnd('.', ',') + "…"; break } }
        return lines
    }

    /** What is behind the glass: the wallpaper, or the shelf's picture when there is one. */
    private fun shelfPane(c: Canvas, x: Float, y: Float, w: Float, h: Float, corner: Float, sw: Float, strength: Float = 1f) {
        glassPane(c, x, y, w, h, corner, sw, strength); val mine = frost ?: return
        for ((q, a) in posters()) { frost = q.frost; glassPane(c, x, y, w, h, corner, sw, strength * a) }
        frost = mine
    }
    private fun glassPane(c: Canvas, x: Float, y: Float, w: Float, h: Float, corner: Float, sw: Float, strength: Float = 1f) {
        val f = frost ?: return; c.save(); if (corner > 0) { path.rewind(); r.set(x, y, x + w, y + h); path.addRoundRect(r, corner, corner, Path.Direction.CW); c.clipPath(path) } else c.clipRect(x, y, x + w, y + h)
        r.set(0f, 0f, sw, 1080f); p.shader = null; p.color = ((strength * 255).toInt() shl 24) or 0xFFFFFF; c.drawBitmap(f, null, r, p); c.restore()
    }
    private val glass = Glass(); private var panes: Panes? = null
    /** Some part of this skin is clear glass. */
    val clear get() = skin?.let { s -> s.apps.dock?.clear == true || s.decorations.any { it.glass } } == true
    /** The control center is open and has a clock of its own. */
    var quiet = false; set(v) { if (field != v) { field = v; invalidate() } }
    private fun cover(b: Bitmap, sw: Float, z: Float = 1f): RectF { val k = maxOf(sw / b.width, 1080f / b.height) * z; return RectF((sw - b.width * k) / 2, (1080 - b.height * k) / 2, (sw + b.width * k) / 2, (1080 + b.height * k) / 2) }
    /** Everything behind a piece of clear glass, the lowest first. */
    private fun behind(sw: Float, settled: Boolean = false): List<Behind> {
        val all = ArrayList<Behind>(); (wallpaper?.takeIf { clear } ?: frost)?.let { all += Behind(it, cover(it, sw)) }
        for ((q, a) in posters()) { val b = q.picture?.takeIf { wide(it) }; all += if (b != null) Behind(b, cover(b, sw, if (settled) 1f else settling(q)), a) else Behind(q.frost, RectF(0f, 0f, sw, 1080f), a) }
        if (opened > 0) (poster?.frost ?: frost)?.let { all += Behind(it, RectF(0f, 0f, sw, 1080f), opened) }
        return all.drop(maxOf(0, all.indexOfLast { it.solid >= 1 }))   // what is covered is not drawn
    }
    private fun clearPane(c: Canvas, s: Skin, sw: Float, x: Float, y: Float, w: Float, h: Float, corner: Float, bend: Float, push: Float, background: Int, line: Int) {
        // drawn once for each picture and then only faded: bending both pictures anew in every frame was too much for slower TVs
        if (Build.VERSION.SDK_INT >= 29 && c.isHardwareAccelerated && opened == 0f) {
            val under = wallpaper ?: frost; val kept = panes ?: Panes().also { panes = it }
            for (b in behind(sw, true)) { val shaded = b.picture !== under
                kept.draw(c, listOf(b.picture, shaded, s, x, y, w, h), b.solid, width / 1920f, x, y, w, h) { n ->
                    glass.draw(n, listOf(Behind(b.picture, b.place, 1f, b.picture)), x, y, w, h, corner, bend, push) { if (shaded) shades(n, s, sw, 1f); p.shader = null; p.style = Paint.Style.FILL; p.color = background; n.drawRect(x, y, x + w, y + h, p) }
                    shine(n, p, x, y, w, h, corner, line)
                }
            }
            return
        }
        glass.draw(c, behind(sw).map { Behind(it.picture, it.place, it.solid, it.picture) }, x, y, w, h, corner, bend, push) { if (poster != null && opened < 1) shades(c, s, sw, 1 - opened); p.shader = null; p.style = Paint.Style.FILL; p.color = background; c.drawRect(x, y, x + w, y + h, p) }
        shine(c, p, x, y, w, h, corner, line)
    }

    private var homeAt = 0L; private val fadeHint = Runnable { invalidate() }
    /** The home screen has just come up. */
    fun arrived() { homeAt = SystemClock.uptimeMillis(); invalidate() }
    /** The words that say Up shows the picture alone. */
    private fun hint(c: Canvas, s: Skin) {
        val h = s.shelf?.hint ?: return; val q = poster ?: return; val b = q.picture ?: return; if (b.width <= b.height * 1.3f || mode != Mode.LIST || selected >= minOf(apps.size, s.apps.columns)) return
        val left = if (h.seconds == 0L || away) 1 else homeAt + h.seconds - SystemClock.uptimeMillis(); val there = (1 + left / 700f).coerceIn(0f, 1f); if (there <= 0) return
        if (h.seconds > 0 && !away) { removeCallbacks(fadeHint); if (left > 0) postDelayed(fadeHint, left) else invalidate() }
        val color = alpha(h.color, fade() * (1 - lift) * there); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = h.size * .2f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = color
        path.rewind(); path.moveTo(h.x - h.size * 1.1f, h.y - h.size * .5f); path.lineTo(h.x, h.y - h.size * .95f); path.lineTo(h.x + h.size * 1.1f, h.y - h.size * .5f); c.drawPath(path, p); p.style = Paint.Style.FILL
        text(c, h.text, h.x, h.y, h.size, color, h.weight, center = true, face = h.font)
    }
    private val shadow by lazy { Bitmap.createBitmap(160, 116, Bitmap.Config.ARGB_8888).also { Canvas(it).drawRoundRect(30f, 30f, 130f, 86f, 8f, 8f, Paint().apply { maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL) }) } }
    private fun faded(c: Canvas, sw: Float, draw: () -> Unit) { if (opened > .99f) return; val fade = opened > .01f; if (fade) c.saveLayerAlpha(0f, 0f, sw, 1080f, ((1 - opened) * 255).toInt()); draw(); if (fade) c.restore() }
    fun squiggle(dir: Int) { squiggleAt = SystemClock.uptimeMillis(); squiggleDir = dir; invalidate() }
    fun zoomOpen() { openAt = SystemClock.uptimeMillis(); invalidate() }
    fun zoomDone() { openAt = 0; invalidate() }

    private fun show(s: String) = if (skin!!.uppercase) s.uppercase() else s
    private fun alpha(color: Int, by: Float) = (((color ushr 24) * by).toInt() shl 24) or (color and 0xFFFFFF)

    /** The font for one part of the skin: its own, or the one of the whole skin. */
    private fun wear(face: String?, weight: Int) {
        p.typeface = (if (face == null) font else faces[face]) ?: sans(weight)
    }

    /** Text with y = top of the line. Long text ends in … instead of running out of its box. */
    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, weight: Int = 400, right: Boolean = false, center: Boolean = false, max: Float = 0f, plain: Boolean = false, face: String? = null) {
        if (s.isEmpty()) return
        p.style = Paint.Style.FILL; p.shader = null; p.textSize = size
        wear(face, weight)
        var t = show(s)
        if (max > 0 && p.measureText(t) > max) { while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1); t = t.trimEnd() + "…" }
        val w = p.measureText(t); val left = if (right) x - w else if (center) x - w / 2 else x; val base = y - p.ascent()
        val f = skin!!.fringe
        if (f > 0 && !plain) {
            p.color = 0xCC000000.toInt(); c.drawText(t, left + f * 2, base + f * 2, p)
            p.color = 0x66FF00FF; c.drawText(t, left - f, base, p); p.color = 0x6600FFFF; c.drawText(t, left + f, base, p)
        }
        p.color = color; c.drawText(t, left, base, p)
    }
    private fun words(c: Canvas, w: Words?, s: String) {
        if (w == null) return
        if (w.shadow ushr 24 != 0) { val d = (w.size / 24).coerceAtLeast(4f); text(c, s, w.x + d, w.y + d, w.size, w.shadow, w.weight, w.right, plain = true, face = w.font) }
        text(c, s, w.x, w.y, w.size, w.color, w.weight, w.right, face = w.font)
    }
    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, corner: Float, color: Int, border: Int = 0, borderWidth: Float = 0f) {
        r.set(x, y, x + w, y + h); p.shader = null
        if (color ushr 24 != 0) { p.style = Paint.Style.FILL; p.color = color; c.drawRoundRect(r, corner, corner, p) }
        if (borderWidth > 0) { p.style = Paint.Style.STROKE; p.strokeWidth = borderWidth; p.color = border; r.inset(-borderWidth / 2, -borderWidth / 2); c.drawRoundRect(r, corner + borderWidth / 2, corner + borderWidth / 2, p); p.style = Paint.Style.FILL }
    }

    /** A tile in big blocks: made once for each size, then kept. */
    private fun blocks(c: Canvas, b: Bitmap, x: Float, y: Float, w: Float, h: Float, size: Int) {
        val key = b to w.toInt()
        val t = small[key] ?: chunky(b, (w / size).roundToInt(), (h / size).roundToInt()).also { if (small.size > 300) small.clear(); small[key] = it }
        r.set(x, y, x + w, y + h); c.drawBitmap(t, null, r, hard)
    }
    private fun over(c: Canvas, o: Overlay?, x: Float, y: Float, pixels: Int) {
        val b = extras[(o ?: return).image] ?: return; val k = maxOf(1, pixels)
        r.set(x - o.x, y - o.y, x - o.x + b.width * k, y - o.y + b.height * k); c.drawBitmap(b, null, r, if (pixels > 0) hard else p.also { it.color = -1; it.shader = null })
    }

    private val edges = java.util.WeakHashMap<Bitmap, Pair<Int, Int>>()
    /** The colours at the top and at the bottom of a logo, to fill the tile around it. */
    private fun edges(b: Bitmap) = edges.getOrPut(b) {
        val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val (top, low) = listOf(b.height / 50, b.height - 1 - b.height / 50).map { y -> soft.getPixel(b.width / 2, y) or 0xFF000000.toInt() }
        top to low
    }

    private fun picture(c: Canvas, i: Int, x: Float, y: Float, w: Float, h: Float, corner: Float, lines: Float = 0f) {
        val own = icon(i); val b = own ?: apps.getOrNull(i)?.picture
        c.save(); path.rewind(); r.set(x, y, x + w, y + h); path.addRoundRect(r, corner, corner, Path.Direction.CW); c.clipPath(path)
        p.style = Paint.Style.FILL; p.shader = null; p.color = 0xFF2B2F38.toInt(); if (own == null) c.drawRect(x, y, x + w, y + h, p)
        if (i >= apps.size && own == null) gear(c, x + w / 2, y + h / 2, h * .3f, 0xFFC9CED8.toInt())
        else if (b != null) {
            p.color = -1
            if (lines <= 0f) {   // fills the tile; what does not fit its shape is cut off evenly
                if (own == null && w / h < 1.3f && b.width.toFloat() / b.height > w / h * 1.3f) {   // a wide logo in a square tile stays whole, on its own colours
                    val (top, low) = edges(b); p.color = top; c.drawRect(x, y, x + w, y + h / 2, p); p.color = low; c.drawRect(x, y + h / 2, x + w, y + h, p); p.color = -1; val bh = w * LOGO * b.height / b.width; val bw = w * LOGO; r.set(x + (w - bw) / 2, y + (h - bh) / 2, x + (w + bw) / 2, y + (h + bh) / 2); c.drawBitmap(b, null, r, p); c.restore(); return
                }
                val k = maxOf(w / b.width, h / b.height); val sw = (w / k).roundToInt(); val sh = (h / k).roundToInt(); src.set((b.width - sw) / 2, (b.height - sh) / 2, (b.width + sw) / 2, (b.height + sh) / 2); c.drawBitmap(b, src, r, p)
            }
            else {  // the picture is pulled apart line by line, like a tape being wound
                val n = 60; val t = SystemClock.uptimeMillis() / 25f
                for (k in 0 until n) {
                    src.set(0, k * b.height / n, b.width, (k + 1) * b.height / n)
                    val dx = sin(k / 4f + t) * w * .2f * lines * squiggleDir
                    r.set(x + dx, y + k * h / n, x + w + dx, y + (k + 1) * h / n); c.drawBitmap(b, src, r, p)
                }
            }
        }
        c.restore()
    }

    /** One shape with a real hole, so it works on any background. Drawn once into a picture: as a path, the graphics chip sometimes left it out. */
    private val gearShape by lazy {
        val s = 64f; val g = Path().apply { addCircle(s, s, s * .68f, Path.Direction.CW) }; val tooth = Path(); val turn = Matrix(); val o = RectF()
        for (k in 0 until 4) { tooth.rewind(); o.set(s * .8f, 0f, s * 1.2f, s * 2); tooth.addRoundRect(o, s * .08f, s * .08f, Path.Direction.CW); turn.setRotate(k * 45f, s, s); tooth.transform(turn); g.op(tooth, Path.Op.UNION) }
        tooth.rewind(); tooth.addCircle(s, s, s * .32f, Path.Direction.CW); g.op(tooth, Path.Op.DIFFERENCE)
        Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { Canvas(it).drawPath(g, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }) }
    }
    private val gearPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private fun gear(c: Canvas, x: Float, y: Float, s: Float, color: Int) { gearPaint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN); r.set(x - s, y - s, x + s, y + s); c.drawBitmap(gearShape, null, r, gearPaint) }

    /** What this TV does not have, so its button is left out. */
    var without = emptySet<String>(); set(v) { field = v; invalidate() }
    /** The row of buttons, chosen as the places after the last app. Empty when Settings stands alone. */
    val buttons get() = skin?.settingsButton?.buttons.orEmpty().filter { it.does !in without }
    private fun appName(i: Int) = if (i < apps.size) apps[i].name else if (i == apps.size + FACE) "Icon" else when (buttons.getOrNull(i - apps.size)?.does) {
        "inputs" -> "Inputs"; "store" -> "App store"; "skins" -> "Skins"; "light" -> if (skin!!.isDark) "Light mode" else "Dark mode"; else -> skin!!.settingsName
    }

    /** A picture on a button: painted in one colour, or as it is and cut to the button's shape. */
    private fun badge(c: Canvas, icon: Bitmap, mx: Float, my: Float, z: Float, corner: Float, color: Int, own: Boolean) {
        r.set(mx - z / 2, my - z / 2, mx + z / 2, my + z / 2)
        if (!own) { tint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN); c.drawBitmap(icon, null, r, tint); return }
        val k = z / minOf(icon.width, icon.height); c.save(); path.rewind(); path.addRoundRect(r, corner, corner, Path.Direction.CW); c.clipPath(path)
        r.set(mx - icon.width * k / 2, my - icon.height * k / 2, mx + icon.width * k / 2, my + icon.height * k / 2); p.shader = null; p.color = -1; c.drawBitmap(icon, null, r, p); c.restore()
    }

    private fun buttonRow(c: Canvas, b: Button, count: Int) {
        val row = buttons; val step = b.size + b.gap; val from = b.x + (b.buttons.size - row.size) * step / 2   // stays in the middle when one is left out
        row.forEachIndexed { i, one ->
            val on = selected == count + i; val z = b.size * if (on) b.selected.grow else 1f; val mx = from + i * step + b.size / 2; val my = b.y + b.size / 2
            box(c, mx - z / 2, my - z / 2, z, z, b.corner * z / b.size, if (on && b.selected.background != 0) b.selected.background else b.background)
            val d = b.selected.borderGap; if (on) box(c, mx - z / 2 - d, my - z / 2 - d, z + 2 * d, z + 2 * d, b.corner * z / b.size + d, 0, b.selected.border, b.selected.borderWidth)
            val icon = one.image?.let { extras[it] }
            if (icon != null) badge(c, icon, mx, my, z, b.corner * z / b.size, one.color, one.ownColors) else gear(c, mx, my, z * .22f, one.color)
            if (on && b.nameSize > 0) text(c, appName(count + i), mx, my + z / 2 + d + b.selected.borderWidth + 10, b.nameSize, b.nameColor, 500, center = true, face = b.font)
        }
    }

    override fun onDraw(c: Canvas) {
        val s = skin ?: return
        val now = SystemClock.uptimeMillis(); val dt = minOf(.05f, (now - lastDraw) / 1000f); lastDraw = now
        var moving = false
        c.scale(width / 1920f, height / 1080f)
        val sw = if (s.wide) 1920f else 1440f
        c.save(); c.translate((1920 - sw) / 2, 0f); c.clipRect(0f, 0f, sw, 1080f)
        val button = s.settingsButton; val count = if (button == null) apps.size + 1 else apps.size
        val at = if (selected < count) selected else lastApp.coerceIn(0, maxOf(count - 1, 0))   // with Settings chosen beside them, the apps stay where they were
        val covered = s.shelf != null && poster != null && (fade() >= 1 || (lastPoster != null && s.animations.background !in setOf("slide", "static"))) && mode != Mode.MENU && mode != Mode.PHONE   // the show hides the wallpaper
        moving = !covered && background(c, s, sw, dt, at, count)
        if (grow.size != count) grow = FloatArray(count) { if (it == selected) 1f else 0f }
        val an = s.animations; tick = now - tickedAt >= 65 / an.moveSpeed; if (tick) tickedAt = now
        val style = an.move.ifEmpty { if (s.smooth) "bouncy" else if (s.apps.pixels > 0) "instant" else "smooth" }; if (speed.size != count) speed = FloatArray(count)
        for (i in 0 until count) moving = towards(grow, speed, i, if (i == selected && !inShelf) 1f else 0f, 1f, style, dt * an.moveSpeed, if (an.move.isEmpty()) 30 else 17) || moving

        val menu = mode == Mode.MENU || mode == Mode.PHONE
        if (!menu) { moving = shelf(c, s, sw) || moving; decorations(c, s, false, false, now) }
        val up = if (inShelf && poster?.row?.isEmpty() == true) 1f else 0f; if (abs(lift - up) > .003f) { lift += (up - lift) * (1 - Math.exp(-dt * 9.0).toFloat()); moving = true } else lift = up
        if (menu != (lastMode == Mode.MENU || lastMode == Mode.PHONE)) { enteredAt = now; glide = -1f }; lastMode = mode
        val key = "${apps.getOrNull(at)?.id} $menu ${at < s.apps.columns}"; if (key != told) { told = key; onChosen?.let { post(it) } }
        if (frost != null && opened > 0 && mode != Mode.MENU && mode != Mode.PHONE) { shelfPane(c, 0f, 0f, sw, 1080f, 0f, sw, opened); p.color = (opened * 90).toInt() shl 24; p.style = Paint.Style.FILL; c.drawRect(0f, 0f, sw, 1080f, p) }
        // no glass: the grid that opens stands on the darkened picture
        if (frost == null && s.apps.dock != null && opened > 0 && !menu) { p.shader = null; p.style = Paint.Style.FILL; p.color = (opened * 165).toInt() shl 24 ; c.drawRect(0f, 0f, sw, 1080f, p) }
        if (!quiet) faded(c, sw) { words(c, s.clock.takeIf { (mode != Mode.MENU && mode != Mode.PHONE) || s.menu.background ushr 24 == 0 }, if (s.clock?.blink == true && now / 500 % 2 == 1L) clock.replace(':', ' ') else clock) }
        if (mode != Mode.MENU && mode != Mode.PHONE) {
            faded(c, sw) { if (!quiet) words(c, s.date, date); moving = shelfWords(c, s, sw, dt) || moving; hint(c, s) }
            words(c, s.page, if (typed.isNotEmpty()) "P" + typed.padEnd(3, '-') else if (selected < apps.size) "P${s.apps.pages + selected}" else "P100")
            words(c, s.status, if (mode == Mode.MOVE) "● Move" else when (winding) { 1 -> s.status?.forward; -1 -> s.status?.back; else -> s.status?.idle } ?: "")
            val a = s.apps
            val target = when (a.layout) {
                "row" -> { val step = a.width + a.gap; val seen = ((sw - 2 * a.x + a.gap) / step).toInt().coerceAtLeast(1); keep(at, seen, count, step) }
                "grid" -> if (a.dock != null) { val step = a.width / a.shape + a.rowGap; val row = at / a.columns
                    if (row == 0) 0f else a.y - a.dock.open + keep(row, ((1080 - a.dock.open) / step).toInt().coerceAtLeast(1), (count + a.columns - 1) / a.columns, step) }
                    else { val step = a.width / a.shape + a.rowGap; val seen = ((1080 - a.y) / step).toInt().coerceAtLeast(1); keep(at / a.columns, seen, (count + a.columns - 1) / a.columns, step) }
                else -> { val seen = ((1080 - a.y - 30) / a.rowHeight).toInt().coerceAtLeast(1); keep(at, seen, count, a.rowHeight) }
            }
            if (scroll < 0 || a.layout == "list") scroll = target else {
                rolled[0] = scroll; moving = towards(rolled, rolling, 0, target, a.width, an.move.ifEmpty { "smooth" }.let { if (it == "bouncy") "smooth" else it }, dt * an.moveSpeed * 1.4f, 30) || moving; scroll = rolled[0]
            }
            opened = a.dock?.let { (scroll / (a.y - it.open)).coerceIn(0f, 1f) } ?: 0f
            if (a.layout == "list") moving = list(c, s, count, dt) || moving else { c.save(); c.translate(0f, lift * 320); if (lift < .99f) moving = tiles(c, s, sw, count) || moving; c.restore() }
            if (quiet) { } else if (button != null && button.buttons.isNotEmpty()) faded(c, sw) { buttonRow(c, button, count) }
            else if (button != null) faded(c, sw) {
                val on = selected == count; val k = if (on) button.selected.grow else 1f; val z = button.size * k; val mx = button.x + button.size / 2; val my = button.y + button.size / 2
                val back = if (on) button.selected.background else button.background; val color = if (on) button.selected.color else button.color
                val label = if (button.textSize > 0) { wear(button.font, 400); p.textSize = button.textSize; p.measureText(show(s.settingsName)) + button.size * .25f } else 0f
                box(c, mx - z / 2, my - z / 2, z + label, z, button.corner * k, back, button.selected.border, if (on) button.selected.borderWidth else 0f)
                val icon = (picked?.takeIf { it in button.choices } ?: button.image)?.let { extras[it] }
                if (icon != null) badge(c, icon, mx, my, z, button.corner * k, color, button.ownColors) else gear(c, mx, my, z * .29f * if (label > 0) 1.2f else 1f, color)
                if (label > 0) text(c, s.settingsName, button.x + button.size, button.y + (button.size - button.textSize) / 2 - button.textSize * .02f, button.textSize, color, plain = on, face = button.font)
            }
            moving = bigPicture(c, s, now) || moving
            faded(c, sw) { decorations(c, s, true, false, now) }
            if (mode == Mode.OPTIONS) {
                val o = s.options; val h = lines.size * s.menu.rowHeight + 40
                shelfPane(c, o.x, o.y, o.width, h, o.corner, sw); box(c, o.x, o.y, o.width, h, o.corner, o.background, o.border, o.borderWidth)
                rows(c, s.menu, o.x + 20, o.y + 20, o.width - 40)
            }
        } else {
            shelfPane(c, 0f, 0f, sw, 1080f, 0f, sw)
            if (s.menu.background ushr 24 != 0) { p.shader = null; p.style = Paint.Style.FILL; p.color = s.menu.background; c.drawRect(0f, 0f, sw, 1080f, p) }
            decorations(c, s, false, true, now)
            val e = if (s.smooth) ((now - enteredAt) / 380f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) } else 1f
            if (e < 1) { c.saveLayerAlpha(0f, 0f, sw, 1080f, (e * 255).toInt()); c.translate(0f, (1 - e) * 50); moving = true }
            if (s.smooth) { if (glide < 0) glide = line.toFloat(); if (abs(glide - line) > .004f) { glide += (line - glide) * (1 - Math.exp(-dt * 20.0).toFloat()); moving = true } else glide = line.toFloat() }
            val portraits = gallery.isNotEmpty() && s.settingsButton?.choices.orEmpty().isNotEmpty(); 
            if (portraits) portraits(c, s, sw) else words(c, s.menu.title, title); if (portraits) { } else if (mode == Mode.PHONE) phone(c, s.menu, sw) else if (gallery.isNotEmpty()) faceGrid(c, s.menu, sw) else rows(c, s.menu, s.menu.x, s.menu.y, s.menu.width)
            preview?.takeIf { mode == Mode.MENU && line < previewLines }?.let { b ->
                val f = s.menu.preview; val w = f?.width ?: 640f; val h = w * 9 / 16; val x = f?.x ?: (sw - w - 72); val y = f?.y ?: (1080 - h - 60)
                path.rewind(); r.set(x, y, x + w, y + h); path.addRoundRect(r, f?.corner ?: 0f, f?.corner ?: 0f, Path.Direction.CW)
                c.save(); c.clipPath(path); p.shader = null; p.color = -1; c.drawBitmap(b, null, r, p); c.restore()
                box(c, x, y, w, h, f?.corner ?: 0f, 0, f?.border ?: s.menu.selected.background, f?.borderWidth ?: 6f)
                // more than ten dots cannot be counted at a glance, and the line says the number anyway
                val (now1, all) = dots; if (f != null && all in 2..10) for (i in 0 until all) { p.shader = null; p.style = Paint.Style.FILL; p.color = if (i == now1) s.menu.color else alpha(s.menu.color, .35f); c.drawCircle(x + w / 2 + (i - (all - 1) / 2f) * 28, y + h + 36, 7f, p) }
            }
            if (e < 1) c.restore()
            decorations(c, s, true, true, now)
        }
        if (!menu) moving = opening(c, s, sw, now) || moving
        if (notice.isNotEmpty()) { box(c, 0f, 970f, sw, 110f, 0f, 0xF0A01818.toInt()); text(c, notice, 40f, 1000f, 36f, -1, max = sw - 80, plain = true) }
        glass(c, s, sw)
        if (mode == Mode.PHONE) square(c, s.menu)   // over the glass: a phone has to read it
        c.restore()
        // a scene that only snows moves in steps, about 20 a second, like the old games: that leaves the TV idle most of the time
        val lively = awake && ((!menu && mode == Mode.LIST && !inShelf && an.selected in ALIVE) || s.decorations.any { it.moves && it.shownIn(menu) })
        // "steps" is jumpy, which suits old games and is half the work
        val wait = if (moving || !awake) 0L else if (lively) (if (an.move == "steps") 66L else 33L) else if (scene != null) 42L else if (s.clock?.blink == true) 500 - now % 500 else 0L
        removeCallbacks(again)   // only ever one waiting: each key press would add another, and the TV would never rest
        if (moving) postInvalidateOnAnimation() else if (wait > 0) postDelayed(again, wait)
    }

    private val again = Runnable { invalidate() }
    private var tick = false; private var tickedAt = 0L; private val rolled = FloatArray(1); private val rolling = FloatArray(1); private val bar = floatArrayOf(-1f); private val barSpeed = FloatArray(1)
    /** One frame of [v] at [i] on its way to [goal]; [unit] is about how far it usually goes. True until it is there. */
    private fun towards(v: FloatArray, speed: FloatArray, i: Int, goal: Float, unit: Float, style: String, dt: Float, damping: Int): Boolean {
        val d = goal - v[i]
        when (style) {
            "instant" -> v[i] = goal
            "steps" -> if (tick) { val by = maxOf(.34f * unit, abs(d) * .34f); v[i] = if (abs(d) <= by) goal else v[i] + if (d > 0) by else -by }
            "bouncy" -> if (abs(d) < .002f * unit && abs(speed[i]) < .02f * unit) { v[i] = goal; speed[i] = 0f } else repeat(4) { speed[i] += ((goal - v[i]) * 300 - speed[i] * damping) * dt / 4; v[i] += speed[i] * dt / 4 }
            else -> v[i] = if (abs(d) < .003f * unit) goal else v[i] + d * (1 - Math.exp(-dt * 16.0).toFloat())
        }
        return v[i] != goal
    }

    /** Pictures and words the skin puts anywhere. */
    private fun faceGrid(c: Canvas, m: Rows, sw: Float) {
        val z = 220f; val step = 270f; val n = faceColumns; val left = (sw - step * n + step - z) / 2
        gallery.forEachIndexed { i, f ->
            val b = extras[f] ?: return@forEachIndexed; val x = left + i % n * step; val y = 210 + i / n * step
            r.set(x, y, x + z, y + z); p.shader = null; p.color = -1; c.drawBitmap(b, null, r, p)
            // a picture with see-through corners gets a round ring
            if (i == line) box(c, x - 14, y - 14, z + 28, z + 28, if (round(b)) z / 2 + 14 else m.corner + 14, 0, if (m.selected.borderWidth > 0) m.selected.border else m.color, 8f)
        }
    }
    private var swell = FloatArray(0)
    /** The pictures for a Settings button, in its shape. The chosen one is bigger and has its name under it. */
    private fun portraits(c: Canvas, s: Skin, sw: Float) {
        val m = s.menu; val b = s.settingsButton!!; val z = 200f; val step = 280f; val n = faceColumns; val left = (sw - step * n + step - z) / 2; val top = 90f + (990 - step * ((gallery.size + n - 1) / n)) / 2 + 20
        text(c, title, sw / 2, 80f, m.title?.size?.times(.8f) ?: 54f, m.color, 600, center = true, face = m.title?.font ?: m.font)
        if (swell.size != gallery.size) swell = FloatArray(gallery.size) { if (it == line) 1f else 0f }
        gallery.forEachIndexed { i, f ->
            val goal = if (i == line) 1f else 0f; swell[i] = if (!s.smooth || abs(goal - swell[i]) < .01f) goal else swell[i] + (goal - swell[i]) * .25f; if (swell[i] != goal) postInvalidateOnAnimation()
            val q = extras[f] ?: return@forEachIndexed; val big = z * (1 + .16f * swell[i]); val x = left + i % n * step + (z - big) / 2; val y = top + i / n * step + (z - big) / 2; val round = big * minOf(b.corner / b.size, .5f)
            r.set(x, y, x + big, y + big); c.save(); path.rewind(); path.addRoundRect(r, round, round, Path.Direction.CW); c.clipPath(path); p.shader = null; p.style = Paint.Style.FILL; p.color = -1; c.drawBitmap(q, null, r, p); c.restore()
            if (i != line) return@forEachIndexed
            box(c, x - 5, y - 5, big + 10, big + 10, round + 5, 0, if (m.selected.borderWidth > 0) m.selected.border else m.color, 5f)
            text(c, lines[i].name, x + big / 2, y + big + 14, 26f, m.color, 500, center = true, max = step, face = m.font)
        }
    }
    private fun round(b: Bitmap) = b.config != Bitmap.Config.HARDWARE && b.getPixel(0, 0) ushr 24 == 0

    private fun decorations(c: Canvas, s: Skin, front: Boolean, settings: Boolean, now: Long) {
        for (d in s.decorations) {
            if (d.front != front || !d.shownIn(settings) || (quiet && !settings)) continue
            val t = now / 1000.0; if (d.blink > 0 && t % d.blink > d.blink / 2) continue
            val y = d.y + if (d.wave > 0) (sin(t * 2 * Math.PI / d.waveSeconds) * d.wave).toFloat() else 0f
            if (d.glass) {
                var x = d.x; val k = s.clock; if (d.hug > 0 && k != null) { wear(k.font, k.weight); p.textSize = k.size; x = (if (k.right) k.x - p.measureText(show(clock)) else k.x) - d.hug }
                clearPane(c, s, if (s.wide) 1920f else 1440f, x, y, d.x + d.width - x, d.height, d.corner, d.bend, d.push, d.background, d.shine); continue
            }
            val b = (picked?.takeIf { it in d.choices } ?: d.image)?.let { extras[it] }
            if (b == null) {
                val words = d.text.replace("{time}", clock).replace("{date}", date).replace("{app}", if (selected >= apps.size && !onFace && (s.settingsButton?.nameSize ?: 0f) > 0) "" else appName(selected))
                text(c, words, d.x, y, d.size, alpha(d.color, d.solid), d.weight, d.align == "right", d.align == "center", d.room, face = d.font); continue
            }
            val h = b.height / d.frames; val f = Math.floorMod((t * d.fps).toLong(), d.frames.toLong()).toInt() * h
            val w2 = if (d.width > 0) d.width else if (d.height > 0) d.height * b.width / h else b.width.toFloat(); val h2 = if (d.height > 0) d.height else w2 * h / b.width
            src.set(0, f, b.width, f + h); r.set(d.x, y, d.x + w2, y + h2); if (d.align != "left") r.offset(if (d.align == "right") -w2 else -w2 / 2, 0f)
            val q = if (d.sharp) hard else p; q.shader = null; q.color = ((d.solid * 255).toInt() shl 24) or 0xFFFFFF; c.drawBitmap(b, src, r, q); q.color = -1
            if (onFace && d.choices.isNotEmpty() && !settings) s.settingsButton?.selected?.let { v -> val g = v.borderGap + v.borderWidth / 2; box(c, r.left - g, r.top - g, r.width() + 2 * g, r.height() + 2 * g, if (round(b)) r.width() / 2 + g else s.apps.corner + g, 0, v.border, v.borderWidth) }
        }
    }

    /** What happens over the whole screen while an app opens. True while it goes on. */
    private fun opening(c: Canvas, s: Skin, sw: Float, now: Long): Boolean {
        if (openAt == 0L) return false
        val z = ((now - openAt) / s.animations.openMs.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f); p.shader = null; p.style = Paint.Style.FILL
        when (s.animations.open) {
            "static" -> { static(c, sw, (z * 4 * 255).toInt().coerceAtMost(255)); return true }   // like changing the channel, until the app is there
            "fade" -> { p.color = (z * 255).toInt() shl 24; c.drawRect(0f, 0f, sw, 1080f, p) }
            "off" -> {   // an old TV going off: down to a line, then to a dot
                val a = (z / .6f).coerceAtMost(1f).let { it * it }; val b = ((z - .6f) / .4f).coerceIn(0f, 1f); val half = 540 * (1 - a) + 3; val side = sw / 2 * b * b
                p.color = 0xFF000000.toInt(); c.drawRect(0f, 0f, sw, 540 - half, p); c.drawRect(0f, 540 + half, sw, 1080f, p); c.drawRect(0f, 0f, side, 1080f, p); c.drawRect(sw - side, 0f, sw, 1080f, p)
                p.color = ((a * 255 * if (b < 1) 1f else 0f).toInt() shl 24) or 0xFFFFFF; c.drawRect(side, 540 - half, sw - side, 540 + half, p)
            }
            "zoom" -> if (s.picture == null && s.apps.layout != "list" && selected < apps.size) {
                val e = 1 - (1 - z) * (1 - z) * (1 - z); val t = chosenTile; val x = t.left * (1 - e); val y = t.top * (1 - e); val w = t.width() + (sw - t.width()) * e; val h = t.height() + (1080 - t.height()) * e
                val tiny = if (s.apps.pixels > 0) (icon(selected) ?: apps[selected].picture)?.let { small[it to t.width().toInt()] } else null
                if (tiny != null) { r.set(x, y, x + w, y + h); c.drawBitmap(tiny, null, r, hard) } else picture(c, selected, x, y, w, h, s.apps.corner * (1 - e))
            }
        }
        return z < 1
    }
    private val chosenTile = RectF()

    /** How far to scroll so the chosen place is in view, with one more after it when there is one. */
    private fun keep(at: Int, seen: Int, count: Int, step: Float) = firstShown(at, seen, count) * step

    private val tint = Paint()
    private fun wall(c: Canvas, s: Skin, sw: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = s.backColor; c.drawRect(0f, 0f, sw, 1080f, p)
        wallpaper?.let { b ->
            val k = maxOf(sw / b.width, 1080f / b.height); val w = b.width * k; val h = b.height * k
            r.set((sw - w) / 2, (1080 - h) / 2, (sw + w) / 2, (1080 + h) / 2); p.color = -1; c.drawBitmap(b, null, r, p)
        }
        if (wallpaper == null && s.shelf != null) frost?.let { r.set(0f, 0f, sw, 1080f); p.color = -1; c.drawBitmap(it, null, r, p) }
    }
    /** True while the scene is still scrolling. */
    private fun background(c: Canvas, s: Skin, sw: Float, dt: Float, at: Int, count: Int): Boolean {
        if (s.videos.isNotEmpty() && !away) return false   // the tape is a separate layer under this one
        wall(c, s, sw)
        val scrolling = scene?.let { val going = it.draw(if (awake) dt else 0f, if (s.apps.layout == "grid") at % s.apps.columns else at); r.set(0f, 0f, sw, 1080f); c.drawBitmap(it.out, null, r, hard); going } ?: false
        if (s.shade > 0) { p.shader = LinearGradient(0f, 486f, 0f, 1080f, 0, alpha(0xFF000000.toInt(), s.shade), Shader.TileMode.CLAMP); p.color = -1; c.drawRect(0f, 486f, sw, 1080f, p); p.shader = null }
        return scrolling
    }

    /** True while something in it moves by itself. */
    private fun tiles(c: Canvas, s: Skin, sw: Float, count: Int): Boolean {
        val a = s.apps; val row = a.layout == "row"; val px = a.pixels
        fun snap(v: Float) = if (px > 0) (v / px).roundToInt() * px.toFloat() else v   // everything stands on the same big pixels
        val h = snap(a.width / a.shape); val extra = snap(a.width * a.selected.grow) - a.width; val spread = row && a.spread
        if (selected != hopFor) { hopFor = selected; hopAt = SystemClock.uptimeMillis() }; val since = SystemClock.uptimeMillis() - hopAt
        val hop = if (px == 0) 0 else if (since < 60) 3 * px else if (since < 120) px else 0; if (hop > 0) postInvalidateOnAnimation()
        c.save()
        // grid rows that scrolled away must not cover the clock; the chosen tile may still grow over the edge
        if (!row && a.dock == null) c.clipRect(0f, a.y - h * (a.selected.grow - 1) / 2 - a.selected.borderWidth - a.selected.borderGap - 4, sw, 1080f)
        a.dock?.let { d -> val y = d.y - scroll; if (y + d.height > 0) { if (d.clear) clearPane(c, s, sw, d.x, y, d.width, d.height, d.corner, d.bend, d.push, d.background, d.shine) else { shelfPane(c, d.x, y, d.width, d.height, d.corner, sw); box(c, d.x, y, d.width, d.height, d.corner, d.background); shine(c, p, d.x, y, d.width, d.height, d.corner, d.shine) } } }
        for (i in (0 until count).sortedBy { grow[it] }) {
            val made = if (spread) extra * (0 until i).sumOf { grow[it].toDouble() }.toFloat() else 0f   // the others make room for the chosen one
            val x = snap(a.x + (if (row) i else i % a.columns) * (a.width + a.gap) + made - if (row) scroll else 0f)
            val y = a.y + (if (row) 0 else i / a.columns) * (h + a.rowGap) - if (row) 0f else scroll
            if (x > sw || x + a.width + extra < 0 || y > 1080 || y + h < 0) continue
            val g = 1 + (a.selected.grow - 1) * grow[i]; val w2 = snap(a.width * g); val h2 = snap(h * g); val x2 = if (spread) x else snap(x - (w2 - a.width) / 2); val y2 = if (spread) y - (h2 - h) - if (i == selected) hop else 0 else snap(y - (h2 - h) / 2)
            val swing = i == selected && mode == Mode.MOVE && s.smooth; if (swing) { c.save(); c.rotate(sin(SystemClock.uptimeMillis() / 70f) * 1.3f, x2 + w2 / 2, y2 + h2 / 2) }
            val t = (SystemClock.uptimeMillis() - hopAt) / 1000f * s.animations.selectedSpeed; val alive = if (i == selected && mode == Mode.LIST && !inShelf) s.animations.selected else "none"
            if (i == selected) chosenTile.set(x2, y2, x2 + w2, y2 + h2)
            if (alive != "none") { c.save(); when (alive) {
                "pulse" -> { val k = 1 + .03f * (1 - cos(t * 4.5f)) / 2; c.scale(k, k, x2 + w2 / 2, y2 + h2 / 2) }
                "float" -> c.translate(0f, -9 * sin(t * 2.6f))
                "shake" -> if (t < .5f) { c.rotate(sin(t * 50) * 3.5f * (1 - t * 2), x2 + w2 / 2, y2 + h2 / 2); postInvalidateOnAnimation() }
                "glow" -> { r.set(x2 - w2 * .45f, y2 - h2 * .75f, x2 + w2 * 1.45f, y2 + h2 * 1.75f); tint.colorFilter = PorterDuffColorFilter((a.selected.border.takeIf { it ushr 24 != 0 } ?: a.selected.color) or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN); tint.alpha = (150 + 105 * sin(t * 3)).toInt(); repeat(2) { c.drawBitmap(shadow, null, r, tint) }; tint.alpha = 255 }
            } }
            if (a.selected.shadow > 0 && grow[i] > .02f) { r.set(x2 - w2 * .3f, y2 - h2 * 30 / 56 + 18, x2 + w2 * 1.3f, y2 + h2 * 86 / 56 + 18); p.shader = null; p.color = (a.selected.shadow * grow[i].coerceAtMost(1f) * 255).toInt() shl 24; c.drawBitmap(shadow, null, r, p) }
            val b = icon(i) ?: apps.getOrNull(i)?.picture; if (px > 0 && b != null) blocks(c, b, x2, y2, w2, h2, px) else picture(c, i, x2, y2, w2, h2, a.corner * g)
            shine(c, p, x2, y2, w2, h2, a.corner * g, a.shine)
            val rest = a.dock?.takeIf { i >= a.columns && it.restOverlay != null }; val plain = rest?.restOverlay ?: a.overlay
            over(c, if (i == selected) (if (rest != null) rest.restSelectedOverlay else a.selectedOverlay) ?: plain else plain, x2, y2, px)
            if (i == selected && !inShelf) {
                val away = a.selected.borderGap; box(c, x2 - away, y2 - away, w2 + 2 * away, h2 + 2 * away, a.corner * g + away, 0, a.selected.border, a.selected.borderWidth)
                if (a.nameSize > 0 && (mode == Mode.MOVE || a.dock == null || a.dock.names || i >= a.columns)) text(c, if (mode == Mode.MOVE) "◄  ${appName(i)}  ►" else appName(i), x2 + w2 / 2, y2 + h2 + 16 + px * 2 + away, a.nameSize, a.nameColor, 600, center = true, face = a.nameFont ?: a.font)
            }
            if (alive != "none") c.restore()
            if (swing) c.restore()
        }
        c.restore(); return mode == Mode.MOVE && s.smooth
    }

    /** True while the bar is on its way. */
    private fun list(c: Canvas, s: Skin, count: Int, dt: Float): Boolean {
        val a = s.apps; val first = (scroll / a.rowHeight).roundToInt(); val last = minOf(count, first + ((1080 - a.y - 30) / a.rowHeight).toInt())
        val an = s.animations; val slides = an.move.isNotEmpty() && selected < count; if (bar[0] < 0 || !slides) bar[0] = selected.toFloat()
        val moving = slides && towards(bar, barSpeed, 0, selected.toFloat(), 1f, an.move, dt * an.moveSpeed, 17)
        val t = (SystemClock.uptimeMillis() - (if (selected != hopFor) { hopFor = selected; hopAt = SystemClock.uptimeMillis(); hopAt } else hopAt)) / 1000f * an.selectedSpeed; val alive = if (mode == Mode.LIST) an.selected else "none"
        val aside = when (alive) { "float" -> 8 * sin(t * 2.6f); "shake" -> if (t < .5f) { postInvalidateOnAnimation(); sin(t * 50) * 14 * (1 - t * 2) } else 0f; else -> 0f }
        val lit = if (alive == "pulse" || alive == "glow") .8f + .2f * cos(t * 4.5f) else 1f
        fun bar(y: Float, x: Float) = box(c, x, y, a.width, a.rowHeight, a.corner, alpha(a.selected.background, lit), alpha(a.selected.border, lit), a.selected.borderWidth)
        if (slides) bar(a.y + (bar[0] - first).coerceIn(0f, maxOf(0, last - first - 1).toFloat()) * a.rowHeight, a.x + aside + if (mode == Mode.MOVE) 32 else 0)
        for (i in first until last) {
            val y = a.y + (i - first) * a.rowHeight; val on = i == selected; val x = a.x + (if (on) aside else 0f) + if (on && mode == Mode.MOVE) 32 else 0
            if (on && !slides) bar(y, x)
            val color = if (on) a.selected.color else if (mode == Mode.LIST) a.color else alpha(a.color, .45f)
            val number = if (a.pages > 0) { if (i < apps.size) "${a.pages + i}" else "" } else if (!a.numbers || i >= apps.size || i > 9) "" else "${(i + 1) % 10}"
            val nameX = x + 18 + if (a.pages > 0) a.size * 2.4f else if (a.numbers) a.size * 1.2f else 0f; val top = y + (a.rowHeight - a.size) / 2 - a.size * .02f
            text(c, number, x + 18, top, a.size, if (on || a.numberColor == 0) color else a.numberColor, plain = on, face = a.font)
            text(c, appName(i), nameX, top, a.size, color, max = x + a.width - nameX - 10, plain = on, face = a.font)
        }
        return moving
    }

    private fun bigPicture(c: Canvas, s: Skin, now: Long): Boolean {
        val f = s.picture ?: return false; if (f.teletext) { logo(c, f, s); return false }
        val app = if (s.settingsButton != null && selected >= apps.size) lastApp else selected
        if (app >= apps.size || mode == Mode.OPTIONS) return false
        val z = if (openAt > 0 && s.animations.open == "zoom") minOf(1f, (now - openAt) / s.animations.openMs.coerceAtLeast(1).toFloat()) else 0f; val e = z * z * (3 - 2 * z)
        val sw = if (s.wide) 1920f else 1440f; val h0 = f.width * 9 / 16
        val x = f.x * (1 - e); val y = f.y * (1 - e); val w = f.width + (sw - f.width) * e; val h = h0 + (1080 - h0) * e
        val q = if (s.squiggle) maxOf(0f, 1 - (now - squiggleAt) / 320f) else 0f
        if (z == 0f) box(c, x + 10, y + 10, w, h, f.corner, 0x88000000.toInt())
        picture(c, app, x, y, w, h, f.corner, q)
        if (z < 1f) box(c, x, y, w, h, f.corner, 0, f.border, f.borderWidth)
        return q > 0f || (z > 0f && z < 1f)
    }

    /** The chosen app's own logo, drawn the way teletext pages drew pictures. */
    private fun logo(c: Canvas, f: Frame, s: Skin) {
        if (mode == Mode.OPTIONS) return
        val columns = (f.width / 18).toInt(); val rows = (f.height / 14.4f).toInt()   // a page is 80 x 75 blocks
        val b = if (selected < apps.size) { val from = icon(selected) ?: apps[selected].picture ?: return; small[from to columns] ?: teletext(from, columns, rows, 18 / 14.4f).also { small[from to columns] = it } } else f.settings?.let { extras[it] } ?: return
        val x = f.x + (columns - b.width) / 2 * 18; val y = f.y + (rows - b.height) / 2 * 14.4f
        r.set(x, y, x + b.width * 18, y + b.height * 14.4f); c.drawBitmap(b, null, r, hard)
    }

    private fun rows(c: Canvas, m: Rows, x: Float, y: Float, w: Float) {
        // where every line begins, with room for the headings
        val head = m.rowHeight * .7f; val tops = FloatArray(lines.size); var end = 0f
        for (i in lines.indices) { if (lines[i].heading.isNotEmpty()) end += head; tops[i] = end; end += m.rowHeight }
        fun from(i: Int) = tops[i] - if (lines[i].heading.isNotEmpty()) head else 0f
        val room = 1080 - y - 20; var first = 0; while (first < line && tops[line] + m.rowHeight - from(first) > room) first++
        val up = y - from(first); val shown = (first until lines.size).takeWhile { it == first || tops[it] + m.rowHeight - from(first) <= room }
        val small = minOf(m.size * .75f, head * .8f)   // headings, however tight the lines are
        val high = m.rowHeight - if (m.corner > 0) 8 else 0
        for (i in shown) {
            val l = lines[i]; val on = i == line; val top = up + tops[i]; val pad = if (m.corner > 0) 32f else 18f; val ty = top + (m.rowHeight - m.size * 1.17f) / 2
            if (l.heading.isNotEmpty()) text(c, l.heading, x + pad, top - small * 1.2f - (head - small * 1.2f) * .3f, small, if (m.corner > 0) alpha(m.color, .7f) else if (m.selected.background ushr 24 == 0) m.color else m.selected.background or 0xFF000000.toInt(), 600, face = m.font)
            if (!on && mode == Mode.MENU && !skin!!.smooth) box(c, x, top, w, high, m.corner, m.rowBackground)
            val slides = skin!!.smooth && mode == Mode.MENU
            if (slides && i == first) {
                val g = glide.coerceIn(0f, lines.size - 1f); val k = g.toInt(); val next = minOf(k + 1, lines.size - 1)
                for (n in shown) box(c, x, up + tops[n], w, high, m.corner, m.rowBackground)
                box(c, x, up + tops[k] + (tops[next] - tops[k]) * (g - k), w, high, m.corner, m.selected.background, m.selected.border, m.selected.borderWidth)
            }
            if (on && !slides) box(c, x, top, w, high, m.corner, m.selected.background, m.selected.border, m.selected.borderWidth)
            val color = if (on) m.selected.color else m.color; val tyy = if (m.corner > 0) ty - 4 else ty + m.size * .06f
            text(c, l.name, x + pad, tyy, m.size, color, if (on) 600 else 400, max = if (l.value.isEmpty()) w - 2 * pad else w * .46f, plain = on, face = m.font)
            text(c, if (m.corner > 0) (if (l.steps) "‹   ${l.value}   ›" else if (l.page) "${l.value}   ›" else l.value) else if (l.steps) "◄ ${l.value} ►" else l.value, x + w - pad, tyy, m.size, color, right = true, max = w * .52f, plain = on, face = m.font)
        }
    }

    private fun phone(c: Canvas, m: Rows, sw: Float) {
        val size = minOf(m.size, 64f); val gap = size * 1.25f; val x = minOf(m.x + 18, m.title.x)
        if (code == null) return text(c, "This TV is not on a home network", x, 250f, size, m.color, face = m.font)
        val tx = x + 540; val room = sw - tx - 60
        for ((at, words, strong) in beside) text(c, words, tx, 250f + gap * at, if (strong) size else size * .8f, if (strong) m.color else alpha(m.color, .75f), if (strong) 600 else 400, face = m.font, max = room)
        text(c, progress, x, 800f, size, m.color, 600, face = m.font, max = sw - 2 * x); text(c, "Press Back when you are done", x, 900f, size * .8f, alpha(m.color, .75f), face = m.font, max = sw - 2 * x)
    }
    private fun square(c: Canvas, m: Rows) {
        val q = code ?: return; val cell = 480f / (q.size + 8); val x = minOf(m.x + 18, m.title.x)
        p.shader = null; p.style = Paint.Style.FILL; p.color = -1; c.drawRect(x, 250f, x + 480, 730f, p); p.color = 0xFF000000.toInt(); p.isAntiAlias = false
        for (row in q.indices) for (k in q.indices) if (q[row][k]) c.drawRect(x + (k + 4) * cell, 250 + (row + 4) * cell, x + (k + 5) * cell, 250 + (row + 5) * cell, p)
        p.isAntiAlias = true
    }

    private var linesShader: BitmapShader? = null; private var linesFor = -1f
    /** The TV glass: scan lines and rounded corners, over everything. */
    private fun glass(c: Canvas, s: Skin, sw: Float) {
        p.style = Paint.Style.FILL
        if (s.scanlines > 0) {
            if (linesFor != s.scanlines) {
                linesShader = scanlines(s.scanlines); linesFor = s.scanlines
            }
            p.color = -1; p.shader = linesShader; c.drawRect(0f, 0f, sw, 1080f, p); p.shader = null
        }
        if (s.round > 0) { path.rewind(); path.fillType = Path.FillType.EVEN_ODD; path.addRect(0f, 0f, sw, 1080f, Path.Direction.CW); r.set(0f, 0f, sw, 1080f); path.addRoundRect(r, s.round, s.round, Path.Direction.CW); p.color = 0xFF000000.toInt(); c.drawPath(path, p); path.fillType = Path.FillType.WINDING }
    }

    private companion object { val ALIVE = setOf("pulse", "glow", "float") }
}
