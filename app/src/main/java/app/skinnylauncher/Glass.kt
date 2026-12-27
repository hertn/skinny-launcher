package app.skinnylauncher

import android.graphics.*
import android.annotation.TargetApi
import android.os.Build
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.cos
import kotlin.math.sin

/** One picture behind a piece of glass: where it lies on the screen and how solid it is. With [edge], a clearer copy, the glass is frosted in the middle, clears towards its bent edge and deepens the colours. */
class Behind(val picture: Bitmap, val place: RectF, val solid: Float = 1f, val edge: Bitmap? = null)

/** How far from the rim the picture is taken that shows [d] inside it. The rim itself shows what lies [push] outside; at [bend] deep the glass is flat. */
fun lens(d: Float, bend: Float, push: Float): Float { if (d >= bend) return d; val k = 1 - d / bend; return d - push * k * k }

/** How solid a dark [color] on glass must be so that white words can be read on it, from how [bright] (0-1) it is behind. */
fun readable(color: Int, bright: Float) = (maxOf(color ushr 24, (bright * 165).toInt()) shl 24) or (color and 0xFFFFFF)
/** How bright this part of the picture is, from 16 dots of it. */
fun Bitmap.brightness(part: RectF, place: RectF): Float {
    var sum = 0f
    for (i in 0 until 16) { val c = getPixel((((part.left + part.width() * (i % 4 + .5f) / 4 - place.left) / place.width()) * width).toInt().coerceIn(0, width - 1), (((part.top + part.height() * (i / 4 + .5f) / 4 - place.top) / place.height()) * height).toInt().coerceIn(0, height - 1)); sum += (.21f * (c shr 16 and 255) + .72f * (c shr 8 and 255) + .07f * (c and 255)) / 255 }
    return sum / 16
}

/** The picture smaller and smeared, [w] wide; blown up again it costs nothing to draw. */
fun smeared(b: Bitmap, w: Int, reach: Int, passes: Int): Bitmap {
    val h = w * 9 / 16; val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val k = maxOf(w / b.width.toFloat(), h / b.height.toFloat())
    var from = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b; while (from.width > w * 3) from = Bitmap.createScaledBitmap(from, from.width / 2, from.height / 2, true)
    Canvas(out).drawBitmap(from, null, RectF((w - b.width * k) / 2, (h - b.height * k) / 2, (w + b.width * k) / 2, (h + b.height * k) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
    val a = IntArray(w * h); out.getPixels(a, 0, w, 0, 0, w, h); val n = 2 * reach + 1; val o = IntArray(w * h)
    // a running sum, so a wide smear is as fast as a narrow one
    repeat(passes) { for (across in listOf(true, false)) {
        a.copyInto(o); val lines = if (across) h else w; val long = if (across) w else h; val step = if (across) 1 else w
        for (l in 0 until lines) {
            val at = if (across) l * w else l; var red = 0; var green = 0; var blue = 0
            fun add(i: Int, by: Int) { val c = o[at + i.coerceIn(0, long - 1) * step]; red += by * (c shr 16 and 255); green += by * (c shr 8 and 255); blue += by * (c and 255) }
            for (i in -reach..reach) add(i, 1)
            for (i in 0 until long) { a[at + i * step] = (255 shl 24) or (red / n shl 16) or (green / n shl 8) or blue / n; add(i + reach + 1, 1); add(i - reach, -1) }
        }
    } }
    return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
}

/** A thick piece of clear glass: the picture behind it is squeezed in at the edges, and its rim shines in the colours of that picture. */
class Glass {
    private val round = 10; private val deep = 14; private val around = 4 * (round + 1); private val count = around * (deep + 1)
    private var at = FloatArray(0); private var from = FloatArray(0); private val tex = FloatArray(count * 2)
    private val order = ShortArray(around * deep * 6).also { var n = 0; for (k in 0 until deep) for (i in 0 until around) { val a = k * around + i; val b = k * around + (i + 1) % around; for (v in intArrayOf(a, b, a + around, b, b + around, a + around)) it[n++] = v.toShort() } }
    private val shape = Path(); private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val turned = Matrix(); private val place = RectF()
    /** Only a few: a shader holds on to its picture. */
    private val shaders = android.util.LruCache<Bitmap, BitmapShader>(4)
    private fun shader(b: Bitmap) = shaders.get(b) ?: BitmapShader(b, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).also { shaders.put(b, it) }
    /** One for each rim: moving a shader makes the TV set it up again. */
    private val rims = android.util.LruCache<Pair<Bitmap, Float>, BitmapShader>(6)
    /** The same few pieces of glass are drawn over and over, so their nets are kept. */
    private val nets = android.util.LruCache<List<Float>, Pair<FloatArray, FloatArray>>(16)
    private fun gain(k: Float, plus: Float) = ColorMatrixColorFilter(floatArrayOf(k, 0f, 0f, 0f, plus, 0f, k, 0f, 0f, plus, 0f, 0f, k, 0f, plus, 0f, 0f, 0f, 1f, 0f))
    private val bright = gain(1.3f, 6f)
    private val vivid = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
    private val glowing = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.7f); postConcat(ColorMatrix(floatArrayOf(1.45f, 0f, 0f, 0f, 16f, 0f, 1.45f, 0f, 0f, 16f, 0f, 0f, 1.45f, 0f, 16f, 0f, 0f, 0f, 1f, 0f))) })
    /** Clear at the rim, nothing where the frosted middle begins. */
    private val fading = IntArray(count * 2) { i -> val k = 1 - (i / around).toFloat() / deep; if (i >= count) 0 else ((255 * k * (2 - k)).toInt() shl 24) or 0xFFFFFF }

    private fun mesh(x: Float, y: Float, w: Float, h: Float, corner: Float, bend: Float, push: Float) {
        val key = listOf(x, y, w, h, corner, bend, push); nets.get(key)?.let { at = it.first; from = it.second; return }
        at = FloatArray(count * 2); from = FloatArray(count * 2); nets.put(key, at to from); var n = 0
        for (k in 0..deep) {
            val d = bend * k / deep; val s = lens(d, bend, push)
            for (q in 0 until 4) for (i in 0..round) {
                val turn = (q * 90 + i * 90f / round) * Math.PI.toFloat() / 180; val nx = -cos(turn); val ny = -sin(turn)   // inwards; starts at the left, goes over the top
                val cx = if (q == 0 || q == 3) x + corner else x + w - corner; val cy = if (q < 2) y + corner else y + h - corner
                at[n] = cx + nx * (corner - d); at[n + 1] = cy + ny * (corner - d); from[n] = cx + nx * (corner - s); from[n + 1] = cy + ny * (corner - s); n += 2
            }
        }
    }

    /** A thin line in the colours of what lies [push] outside of it. Drawn as a line, because cutting a ring out of the picture is slow. */
    private fun rim(c: Canvas, b: Behind, x: Float, y: Float, w: Float, h: Float, r: Float, push: Float) {
        val picture = b.edge ?: b.picture; val s = rims.get(picture to x + y) ?: BitmapShader(picture, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).also { rims.put(picture to x + y, it) }; turned.setScale(b.place.width() / picture.width, b.place.height() / picture.height); turned.postTranslate(b.place.left, b.place.top)
        turned.postScale(w / (w + 2 * push), h / (h + 2 * push), x + w / 2, y + h / 2); s.setLocalMatrix(turned)
        p.shader = s; p.colorFilter = if (b.edge != null) glowing else bright; p.color = ((b.solid * 255).toInt() shl 24) or 0xFFFFFF; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f
        place.set(x + .75f, y + .75f, x + w - .75f, y + h - .75f); c.drawRoundRect(place, r - .75f, r - .75f, p); p.style = Paint.Style.FILL; p.shader = null; p.colorFilter = null
    }

    private fun squeezed(c: Canvas, b: Behind, filter: ColorFilter?, fades: Boolean = false) {
        val picture = b.edge ?: b.picture; val sx = picture.width / b.place.width(); val sy = picture.height / b.place.height()
        for (i in 0 until count) { tex[2 * i] = (from[2 * i] - b.place.left) * sx; tex[2 * i + 1] = (from[2 * i + 1] - b.place.top) * sy }
        p.shader = shader(picture); p.colorFilter = filter; p.color = ((b.solid * 255).toInt() shl 24) or 0xFFFFFF
        c.drawVertices(Canvas.VertexMode.TRIANGLES, count * 2, at, 0, tex, 0, if (fades) fading else null, 0, order, 0, order.size, p); p.shader = null; p.colorFilter = null
    }

    /** [tint] draws whatever lies on the glass but under its rim. */
    fun draw(c: Canvas, behind: List<Behind>, x: Float, y: Float, w: Float, h: Float, corner: Float, bend: Float, push: Float, tint: () -> Unit) {
        val r = corner.coerceIn(1f, minOf(w, h) / 2); val deepest = minOf(bend, r); val bends = deepest > 0 && (Build.VERSION.SDK_INT >= 29 || !c.isHardwareAccelerated)   // older ones cannot draw a mesh: flat glass there
        shape.rewind(); shape.addRoundRect(x, y, x + w, y + h, r, r, Path.Direction.CW)
        if (bends) mesh(x, y, w, h, r, deepest, push)
        c.save(); c.clipPath(shape)
        for (b in behind) if (b.solid > .004f) { p.color = ((b.solid * 255).toInt() shl 24) or 0xFFFFFF; p.colorFilter = if (b.edge != null) vivid else null; c.drawBitmap(b.picture, null, b.place, p); p.colorFilter = null; if (bends) squeezed(c, b, if (b.edge != null) vivid else null, b.edge != null) }
        tint(); c.restore()
        for (b in behind) if (b.solid > .004f) rim(c, b, x, y, w, h, r, if (bends) push else 0f)
    }
}

/** Finished pieces of glass, kept on the graphics chip so that a frame only has to lay them down. */
@TargetApi(29)
class Panes {
    // only a few: each one holds on to its picture. More than one frame ever uses, which is two pictures behind two pieces
    private val kept = object : android.util.LruCache<List<Any>, RenderNode>(6) { override fun entryRemoved(evicted: Boolean, key: List<Any>, old: RenderNode, new: RenderNode?) = old.discardDisplayList() }

    /** [k]: how many dots of the TV make one of ours. [paint] is only asked when there is no such piece yet. */
    fun draw(c: Canvas, what: List<Any>, solid: Float, k: Float, x: Float, y: Float, w: Float, h: Float, paint: (Canvas) -> Unit) {
        if (solid <= .004f) return
        val left = floor(x * k).toInt(); val top = floor(y * k).toInt(); val key = what + k
        val node = kept.get(key) ?: RenderNode("glass").also { it.setPosition(left, top, ceil((x + w) * k).toInt(), ceil((y + h) * k).toInt()); it.setUseCompositingLayer(true, null); kept.put(key, it) }
        if (!node.hasDisplayList()) { val n = node.beginRecording(); try { n.translate(-left.toFloat(), -top.toFloat()); n.scale(k, k); paint(n) } finally { node.endRecording() } }
        node.alpha = solid; c.save(); c.scale(1 / k, 1 / k); c.drawRenderNode(node); c.restore()
    }
}
