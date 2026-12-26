package app.skinnylauncher

import android.graphics.*
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/** One picture in a scene: a whole layer, or something small that moves. Its frames stand under each other in the file. */
class Thing(b: Block) {
    val image = b.file("image") ?: throw SkinError("every thing in \"background.scene.things\" needs an \"image\"")
    val frames = b.num("frames", 1f, 1f, 100f).toInt(); val fps = b.num("fps", 4f, 0f, 60f)
    val at = b.points("at"); val depth = b.num("depth", 0f, 0f, 4f)
    val speed = b.num("speed", 0f, -2000f, 2000f); val every = b.num("every", 0f, 0f, 3600f); val shown = b.num("shown", 0f, 0f, 3600f); val start = b.num("start", 0f, 0f, 3600f)
    val wave = b.num("wave", 0f, 0f, 500f); val waveSeconds = b.num("waveSeconds", 4f, .1f, 600f)

    /** Seconds into its own round for the copy at place [i]. Copies are out of step, so they do not all move together. */
    fun round(t: Double, i: Int): Double { val own = t + start + i * every * .37; return if (every > 0) own % every else own }
    fun frame(t: Double, i: Int) = Math.floorMod(floor((t + i * .37) * fps).toLong(), frames.toLong()).toInt()
}

/** A moving picture drawn small and blown up, like an old game console did. */
class Scene(b: Block) {
    val width = b.num("width", 480f, 16f, 1920f).toInt(); val height = b.num("height", 270f, 16f, 1080f).toInt()
    val step = b.num("step", 0f, 0f, 1000f); val snow = b.num("snow", 0f, 0f, 10f); val things = b.blocks("things", ::Thing)
}

/** Paints a scene. All in memory and at its small size, so even a slow TV has little to do. */
class ScenePainter(private val scene: Scene, private val pictures: List<Bitmap>) {
    val out: Bitmap = Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.RGB_565)   // half the memory to send to the screen each time
    private val c = Canvas(out); private val p = Paint(); private val src = Rect(); private val dst = Rect()
    private var camera = -1f; private var clock = 0.0
    private val flakes = List((scene.snow * 38 * scene.width * scene.height / 129_600).toInt()) { floatArrayOf((Math.random() * scene.width).toFloat(), (Math.random() * scene.height).toFloat(), (it % 3).toFloat()) }
    /** How far the camera can go before the shortest full-width layer runs out. */
    private val travel = scene.things.indices.filter { scene.things[it].depth > 0 && pictures[it].width > scene.width }.minOfOrNull { (pictures[it].width - scene.width) / scene.things[it].depth } ?: Float.MAX_VALUE
    private var spent = 0L; private var drawn = 0

    /** Moves on by [dt] seconds towards app [at]. True while the camera is still on its way. */
    fun draw(dt: Float, at: Int): Boolean {
        val began = System.nanoTime(); clock += dt
        val goal = cameraAt(at, scene.step, travel); if (camera < 0) camera = goal
        camera += (goal - camera) * (1 - Math.exp(-dt * 5.0).toFloat()); if (abs(goal - camera) < .3f) camera = goal
        out.eraseColor(0)
        scene.things.forEachIndexed { k, thing ->
            val b = pictures[k]; val h = b.height / thing.frames; val shift = (camera * thing.depth).toInt()
            thing.at.forEachIndexed { i, (px, py) ->
                val round = thing.round(clock, i)
                if (thing.shown > 0 && round > thing.shown) return@forEachIndexed
                val x = (px + thing.speed * round).toInt() - shift
                if (x >= scene.width || x + b.width <= 0) return@forEachIndexed
                val y = (py + if (thing.wave > 0) sin(round * 2 * PI / thing.waveSeconds) * thing.wave else 0.0).toInt(); val f = thing.frame(clock, i) * h
                src.set(0, f, b.width, f + h); dst.set(x, y, x + b.width, y + h); c.drawBitmap(b, src, dst, p)
            }
        }
        for ((x, y, l) in flakes) {
            val near = l.toInt(); val a = x + sin(clock * (.6 + l * .2) + x) * 4 - camera * SHIFT[near]; val b = (y + clock * FALL[near]) % scene.height
            val left = (((a % scene.width) + scene.width) % scene.width).toInt().toFloat(); val top = b.toInt().toFloat(); val z = if (near == 2) 2f else 1f
            p.color = if (near == 0) 0xB0D5DCFF.toInt() else -1; c.drawRect(left, top, left + z, top + z, p)
        }
        p.color = -1; spent += System.nanoTime() - began
        if (++drawn == 300) Log.i("scene", "%.1f ms a picture".format(spent / 300e6))
        return camera != goal
    }

    private companion object { val SHIFT = floatArrayOf(.4f, .8f, 1.3f); val FALL = floatArrayOf(14f, 24f, 40f) }
}

/** Where the camera stands for each app: a step further every time, until the scene runs out. */
fun cameraAt(at: Int, step: Float, travel: Float) = minOf(at * step, travel)

private val DITHER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

/** An app picture as an old game would have shown it: [w] x [h] big blocks in 216 colours, with the in-between ones dotted. */
fun chunky(from: Bitmap, w: Int, h: Int): Bitmap {
    val soft = if (from.config == Bitmap.Config.HARDWARE) from.copy(Bitmap.Config.ARGB_8888, false) else from
    val fw = soft.width; val fh = soft.height; val all = IntArray(fw * fh); soft.getPixels(all, 0, fw, 0, 0, fw, fh); val out = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val x0 = x * fw / w; val x1 = maxOf(x0 + 1, (x + 1) * fw / w); val y0 = y * fh / h; val y1 = maxOf(y0 + 1, (y + 1) * fh / h); var r = 0; var g = 0; var b = 0; var a = 0
        for (v in y0 until minOf(y1, fh)) for (u in x0 until minOf(x1, fw)) { val q = all[v * fw + u]; val o = q ushr 24; a += o; r += (q shr 16 and 255) * o; g += (q shr 8 and 255) * o; b += (q and 255) * o }
        val n = (minOf(y1, fh) - y0) * (minOf(x1, fw) - x0); val dot = (DITHER[y % 4 * 4 + x % 4] + .5f) / 16 - .5f
        // see-through parts show the dark tile behind them
        fun level(sum: Int, behind: Int): Int { val v = sum / 255f / n + behind * (1 - a / 255f / n); return Math.round(((v - 128) * 1.12f + 134 + dot * 28).coerceIn(0f, 255f) / 51) * 51 }
        out[y * w + x] = (255 shl 24) or (level(r, 0x2B) shl 16) or (level(g, 0x2F) shl 8) or level(b, 0x38)
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}
