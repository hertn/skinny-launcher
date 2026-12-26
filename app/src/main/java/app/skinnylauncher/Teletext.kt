package app.skinnylauncher

import android.graphics.Bitmap
import kotlin.math.abs

/** Teletext had only these. Between black and white they go round the colour circle. */
private val COLOURS = intArrayOf(0xFF000000.toInt(), 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF00FFFF.toInt(), 0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), -1)

/** Finds the logo in an app's picture: which dots belong to it and not to the background, and where its main part is. */
class Logo(val px: IntArray, val w: Int, val h: Int) {
    /** How different each dot is from the background; 0 for the background itself and for small things around the logo. */
    val ink = IntArray(w * h)
    var left = 0; var top = 0; var right = w; var bottom = h

    init { findInk(); dropSmallThings(); crop() }

    /** The background is what both sides have in common near each line, because many backgrounds fade downwards. */
    private fun findInk() {
        val reach = h * 2 / 9
        fun middle(y: Int, shift: Int): Int { val v = ArrayList<Int>(); for (k in maxOf(0, y - reach)..minOf(h - 1, y + reach) step 4) { v += px[k * w + 2] shr shift and 255; v += px[k * w + w - 3] shr shift and 255 }; v.sort(); return v[v.size / 2] }
        for (y in 0 until h) {
            val r = middle(y, 16); val g = middle(y, 8); val b = middle(y, 0)
            for (x in 0 until w) { val c = px[y * w + x]; val d = abs((c shr 16 and 255) - r) + abs((c shr 8 and 255) - g) + abs((c and 255) - b); if (d > 90) ink[y * w + x] = d }
        }
    }

    private fun dropSmallThings() {
        val cw = (w + 3) / 4; val ch = (h + 3) / 4; val on = BooleanArray(cw * ch); for (i in ink.indices) if (ink[i] > 0) on[i / w / 4 * cw + i % w / 4] = true
        val part = IntArray(cw * ch); val sizes = arrayListOf(0); val todo = ArrayDeque<Int>()
        for (start in on.indices) {
            if (!on[start] || part[start] > 0) continue
            val id = sizes.size; part[start] = id; todo.add(start); var l = cw; var r = 0; var t = ch; var b = 0
            while (todo.isNotEmpty()) {
                val i = todo.removeLast(); val x = i % cw; val y = i / cw; l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y)
                for (v in maxOf(0, y - 1)..minOf(ch - 1, y + 1)) for (u in maxOf(0, x - 1)..minOf(cw - 1, x + 1)) { val n = v * cw + u; if (on[n] && part[n] == 0) { part[n] = id; todo.add(n) } }
            }
            sizes += (r - l + 1) * (b - t + 1)
        }
        val least = (sizes.maxOrNull() ?: 0) / 20
        for (i in ink.indices) if (sizes[part[i / w / 4 * cw + i % w / 4]] < least) ink[i] = 0
    }

    private fun column(x: Int) = (top until bottom).any { ink[it * w + x] > 0 }
    private fun row(y: Int) = (left until right).any { ink[y * w + it] > 0 }

    private fun crop() {
        while (left < right && !column(left)) left++
        if (left == right) { left = 0; ink.fill(1); return }   // one plain colour
        while (!column(right - 1)) right--
        while (!row(top)) top++
        while (!row(bottom - 1)) bottom--
        // only the symbol when a word follows it: small words are unreadable in blocks
        if (right - left > (bottom - top) * 1.6) right = cut(left, right, (bottom - top) * 12 / 100) { column(it) }
        val under = cut(top, bottom, (bottom - top) * 5 / 100) { row(it) }; if (under - top > (bottom - top) * .7) bottom = under   // small print under the symbol
        while (!row(top)) top++
        while (!row(bottom - 1)) bottom--
    }

    /** The first clear gap, not one of the small ones between letters or inside the symbol. */
    private fun cut(from: Int, to: Int, least: Int, filled: (Int) -> Boolean): Int {
        val gaps = ArrayList<Pair<Int, Int>>(); var at = from
        while (at < to) {
            if (filled(at)) { at++; continue }
            val start = at; while (at < to && !filled(at)) at++
            gaps += start to at - start
        }
        val widest = gaps.maxOfOrNull { it.second } ?: 0
        return if (widest < least) to else gaps.first { it.second >= widest * .6 }.first
    }
}

/** The logo in [from] drawn with teletext blocks on black, as big as fits in [columns] x [rows]. A block is [shape] times as wide as it is high. */
fun teletext(from: Bitmap, columns: Int, rows: Int, shape: Float): Bitmap {
    val px = IntArray(from.width * from.height); from.getPixels(px, 0, from.width, 0, 0, from.width, from.height)
    val logo = Logo(px, from.width, from.height); val pw = logo.right - logo.left; val ph = logo.bottom - logo.top
    val k = minOf(columns * shape / pw, rows.toFloat() / ph); val w = Math.round(pw * k / shape).coerceIn(1, columns); val h = Math.round(ph * k).coerceIn(1, rows)
    var dark = 0; var all = 0
    for (y in logo.top until logo.bottom) for (x in logo.left until logo.right) if (logo.ink[y * logo.w + x] > 0) { all++; val c = px[y * logo.w + x]; if (maxOf(c shr 16 and 255, c shr 8 and 255, c and 255) < 64) dark++ }
    val black = if (dark * 2 > all) 7 else 0   // a black logo would vanish, so it turns white
    val out = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val x0 = logo.left + x * pw / w; val x1 = maxOf(x0 + 1, logo.left + (x + 1) * pw / w); val y0 = logo.top + y * ph / h; val y1 = maxOf(y0 + 1, logo.top + (y + 1) * ph / h)
        var filled = 0; var most = 0
        for (v in y0 until y1) for (u in x0 until x1) { val d = logo.ink[v * logo.w + u]; if (d > 0) filled++; most = maxOf(most, d) }
        if (filled < (x1 - x0) * (y1 - y0) * .45f) continue
        var red = 0; var green = 0; var blue = 0; var n = 0   // without the soft edge, which is half background
        for (v in y0 until y1) for (u in x0 until x1) if (logo.ink[v * logo.w + u] >= most * .6f) { val c = px[v * logo.w + u]; red += c shr 16 and 255; green += c shr 8 and 255; blue += c and 255; n++ }
        out[y * w + x] = teletextColour(red / n, green / n, blue / n).let { if (it == 0) black else it }
    }
    // specks in a colour that is hardly used take the colour around them
    val used = IntArray(8); out.forEach { used[it]++ }; val total = w * h - used[0]
    fun rare(c: Int) = c > 0 && used[c] < total * .03f
    repeat(3) { val old = out.copyOf(); for (y in 0 until h) for (x in 0 until w) if (rare(old[y * w + x])) {
        val near = IntArray(8); for (v in maxOf(0, y - 1)..minOf(h - 1, y + 1)) for (u in maxOf(0, x - 1)..minOf(w - 1, x + 1)) { val c = old[v * w + u]; if (c > 0 && !rare(c)) near[c]++ }
        val best = near.indices.maxByOrNull { near[it] }!!; if (near[best] > 0) out[y * w + x] = best
    } }
    return Bitmap.createBitmap(IntArray(w * h) { COLOURS[out[it]] }, w, h, Bitmap.Config.ARGB_8888)
}

/** The one of the eight that a person would call this colour. */
fun teletextColour(r: Int, g: Int, b: Int): Int {
    val most = maxOf(r, g, b); val d = most - minOf(r, g, b)
    if (most < 64) return 0
    if (d < most * .3f) return if (most > 102) 7 else 0
    val hue = 60 * ((if (most == r) (g - b).toFloat() / d + 6 else if (most == g) (b - r).toFloat() / d + 2 else (r - g).toFloat() / d + 4) % 6)
    return when { hue < 20 || hue >= 335 -> 1; hue < 75 -> 2; hue < 160 -> 3; hue < 215 -> 4; hue < 250 -> 5; else -> 6 }
}
