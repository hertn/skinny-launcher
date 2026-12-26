package app.skinnylauncher

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.exp

/**
 * Shows any frame of a video, in any order. Every frame of a tape must be a key frame, so winding back costs the same as forward.
 *
 * One decoder stays for as long as the screen does, and only the tape in it changes. Throwing a decoder away in the middle of a picture crashes Android 12's
 * decoder service (seen on a Philips TV), and after that no app on the TV can play or decode anything until ours is closed.
 */
class TapeReader(private val surface: Surface, private val failed: () -> Unit) {
    @Volatile var wantedUs = 0L
    @Volatile var lengthUs = 0L; private set
    @Volatile var shown = 0; private set
    @Volatile private var running = true
    private val next = AtomicReference<AssetFileDescriptor?>()
    private val stopped = CountDownLatch(1)
    private val worker = thread(name = "tape") { run() }

    /** Changing tapes quickly only plays the last one. */
    fun load(source: AssetFileDescriptor, atUs: Long) { lengthUs = 0; wantedUs = atUs; next.getAndSet(source)?.close() }

    /**
     * Small tapes go to Android's own software decoder first: it leaves the TV's video chip free for other apps and behaves the same everywhere.
     * Big ones, and tapes it cannot play, go to the video chip. Low latency is asked only where it is offered: a Philips (MediaTek) refuses the whole video otherwise.
     */
    private fun open(format: MediaFormat, surface: Surface): MediaCodec {
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val small = format.getInteger(MediaFormat.KEY_WIDTH) * format.getInteger(MediaFormat.KEY_HEIGHT) <= 640 * 480
        fun soft(c: MediaCodecInfo) = c.name.startsWith("c2.android.") || c.name.startsWith("OMX.google.")
        val choices = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { c -> !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } && !c.name.endsWith(".secure") }
            .sortedBy { soft(it) != small }
        var problem: Exception? = null
        for (c in choices) {
            val codec = try { MediaCodec.createByCodecName(c.name) } catch (e: java.io.IOException) { problem = e; continue }
            try {
                val low = android.os.Build.VERSION.SDK_INT >= 30 && c.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
                if (low) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1) else if (android.os.Build.VERSION.SDK_INT >= 29) format.removeKey(MediaFormat.KEY_LOW_LATENCY)
                codec.configure(format, surface, null, 0); codec.start()
                Log.i("tape", "playing with ${c.name}"); return codec
            } catch (e: IllegalStateException) { problem = e } catch (e: IllegalArgumentException) { problem = e }   // CodecException is an IllegalStateException
            Log.w("tape", "${c.name} refused the tape", problem); codec.release()
        }
        throw problem ?: java.io.IOException("no decoder for $mime")
    }

    private var codec: MediaCodec? = null; private var width = 0; private var height = 0
    private var stamp = 0L; private var lastStamp = -1L; private var out = -1L
    private val info = MediaCodec.BufferInfo()

    private fun run() {
        try {
            while (running) {
                val source = next.getAndSet(null); if (source == null) { Thread.sleep(10); continue }
                try { source.use { play(it) } } catch (e: Exception) { Log.e("tape", "cannot play", e); discard(); if (running && next.get() == null) failed() }
            }
        } finally { discard(); stopped.countDown(); next.getAndSet(null)?.close(); surface.release() }
    }

    /** Until the next tape, or the end. */
    private fun play(source: AssetFileDescriptor) {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(source.fileDescriptor, source.startOffset, source.length)
            val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            insert(format)
            if (next.get() == null) lengthUs = format.getLong(MediaFormat.KEY_DURATION)
            val codec = codec!!; var last = -1L; var repeats = 0
            while (running && next.get() == null) {
                val want = wantedUs
                ex.seekTo(want, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val at = ex.sampleTime
                // A decoder may hold on to the last frames until more arrive: repeat the final one until it comes out
                val stuck = out < lastStamp && repeats < 24
                if (at >= 0 && (at != last || stuck)) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        stamp += 40_000
                        codec.queueInputBuffer(i, 0, maxOf(n, 0), stamp, 0)
                        if (at != last) { last = at; lastStamp = stamp; repeats = 0 } else repeats++
                    }
                } else Thread.sleep(4)
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, if (stuck) 5_000L else 0L)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    if (o >= 0) { codec.releaseOutputBuffer(o, true); out = info.presentationTimeUs; shown++ }
                }
            }
        } finally { ex.release() }
    }

    /** The same decoder when the picture size is the same, which is every tape this app makes. */
    private fun insert(format: MediaFormat) {
        val w = format.getInteger(MediaFormat.KEY_WIDTH); val h = format.getInteger(MediaFormat.KEY_HEIGHT); val c = codec
        if (c != null && w == width && h == height && format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC) {
            finish(c); c.flush()
            for (k in listOf("csd-0", "csd-1")) format.getByteBuffer(k)?.let { b ->
                val i = c.dequeueInputBuffer(500_000); if (i < 0) throw java.io.IOException("the decoder does not take the next tape")
                val n = b.remaining(); c.getInputBuffer(i)!!.put(b.duplicate()); c.queueInputBuffer(i, 0, n, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
            }
        } else { discard(); width = w; height = h; codec = synchronized(gate) { open(format, surface) } }
        out = -1; lastStamp = -1
    }

    /** Lets the decoder finish the pictures it is working on. */
    private fun finish(c: MediaCodec) {
        val until = System.nanoTime() + 200_000_000L
        while (out < stamp && System.nanoTime() < until) { val o = c.dequeueOutputBuffer(info, 40_000); if (o >= 0) { c.releaseOutputBuffer(o, false); out = info.presentationTimeUs } else if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break }
    }

    /** Stopped first, because release() alone returns while the decoder is still busy. The pause keeps a new decoder from meeting a half-gone one. */
    private fun discard() {
        val c = codec ?: return; codec = null
        synchronized(gate) {
            try { finish(c); c.stop() } catch (e: IllegalStateException) { Log.w("tape", "the decoder had already failed", e) }
            c.release(); if (!running) stopped.countDown(); Thread.sleep(150)
        }
    }

    fun close() { running = false; stopped.await(1, TimeUnit.SECONDS) }

    private companion object { val gate = Any() }
}

/** Tape seconds per second at full speed. Clips under 21 seconds wind slower, or they would start over at every press. */
fun topSpeed(length: Double) = (length / 3).coerceIn(1.0, 7.0)

/** The tape behind the menu: winds with a speed ramp, wobbles and gets static like a paused VHS. Drawn small (480x360) and stretched by the TV. */
class TapeView(context: Context) : GLSurfaceView(context), GLSurfaceView.Renderer {
    @Volatile var static = 5
    @Volatile var shadeLeft = 0f
    @Volatile var onWinding: (Int) -> Unit = {}
    @Volatile var onFailed: () -> Unit = {}
    /** Tape position in seconds, kept by the screen between visits. */
    @Volatile var position = 1.0
    val framesShown get() = reader?.shown ?: 0
    var framesDrawn = 0; private set

    private val main = Handler(Looper.getMainLooper())
    private var openSource: (() -> AssetFileDescriptor)? = null
    @Volatile private var reader: TapeReader? = null
    private var frames: SurfaceTexture? = null
    private var program = 0; private var texture = 0
    private val matrix = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private var windNs = 0L; private var windShown = 0; private var windDrawn = 0
    private var speed = 0.0 /* 1 = full speed */; private var lastNs = 0L; private var winding = 0
    @Volatile private var pushUntilNs = 0L
    @Volatile private var direction = 1
    // When the tape stands still, only the static moves: 25 pictures a second are enough
    private val tick = object : Runnable { override fun run() { requestRender(); main.postDelayed(this, 40) } }

    init {
        setEGLContextClientVersion(2); holder.setFixedSize(480, 360); preserveEGLContextOnPause = false
        setRenderer(this); renderMode = RENDERMODE_WHEN_DIRTY; isFocusable = false
    }

    fun play(source: () -> AssetFileDescriptor) { openSource = source; queueEvent { if (texture != 0) openTape() } }

    fun push(dir: Int) { direction = dir; pushUntilNs = System.nanoTime() + 420_000_000L; renderMode = RENDERMODE_CONTINUOUSLY }

    override fun onResume() { super.onResume(); main.removeCallbacks(tick); main.post(tick) }
    override fun onPause() { main.removeCallbacks(tick); queueEvent { closeTape() }; super.onPause() }

    private fun closeTape() { reader?.close(); reader = null; frames?.release(); frames = null }

    private fun openTape() {
        val source = openSource ?: return
        val r = reader ?: SurfaceTexture(texture).let { st -> st.setOnFrameAvailableListener { requestRender() }; frames = st; TapeReader(Surface(st)) { main.post { onFailed() } } }.also { reader = it }
        try { r.load(source(), (position * 1e6).toLong()) } catch (e: java.io.IOException) { main.post { onFailed() } }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        program = glCreateProgram()
        for ((type, code) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = glCreateShader(type); glShaderSource(s, code); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) Log.e("tape", "shader: " + glGetShaderInfoLog(s))
            glAttachShader(program, s)
        }
        glLinkProgram(program)
        val t = IntArray(1); glGenTextures(1, t, 0); texture = t[0]
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        for (k in listOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GL_LINEAR)
        for (k in listOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GL_CLAMP_TO_EDGE)
        closeTape(); openTape()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = glViewport(0, 0, width, height)

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime(); val dt = minOf(.05, (now - lastNs) / 1e9); lastNs = now
        val goal = if (now < pushUntilNs) direction.toDouble() else 0.0
        speed += (goal - speed) * (1 - exp(-dt * if (goal != 0.0) 7.0 else 4.5))
        if (goal == 0.0 && abs(speed) < .017) { speed = 0.0; if (renderMode != RENDERMODE_WHEN_DIRTY) renderMode = RENDERMODE_WHEN_DIRTY }
        reader?.let { r ->
            val length = r.lengthUs / 1e6
            if (length > 0) { position = ((position + speed * topSpeed(length) * dt) % length + length) % length; r.wantedUs = (position * 1e6).toLong() }
        }
        val w = if (abs(speed) > .07) (if (speed > 0) 1 else -1) else 0
        if (w != winding) {
            if (w != 0) { windNs = now; windShown = framesShown; windDrawn = framesDrawn }
            else { val sec = (now - windNs) / 1e9; Log.i("tape", "wound %.1f s: %.0f new pictures/s, drawn %.0f/s".format(sec, (framesShown - windShown) / sec, (framesDrawn - windDrawn) / sec)) }
            winding = w; main.post { onWinding(w) } }
        val st = frames
        glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT)
        if (st == null) return
        st.updateTexImage(); st.getTransformMatrix(matrix)
        glUseProgram(program)
        fun at(n: String) = glGetUniformLocation(program, n)
        glUniformMatrix4fv(at("m"), 1, false, matrix, 0)
        glUniform1f(at("t"), (now / 1_000_000 % 100_000) / 1000f); glUniform1f(at("v"), speed.toFloat().coerceIn(-1f, 1f))
        glUniform1f(at("stat"), static.toFloat()); glUniform1f(at("left"), shadeLeft)
        val a = glGetAttribLocation(program, "a"); glEnableVertexAttribArray(a); glVertexAttribPointer(a, 2, GL_FLOAT, false, 0, quad)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); framesDrawn++
    }

    private companion object {
        const val VERTEX = "attribute vec2 a; varying vec2 p; void main(){ p=vec2(a.x*.5+.5,.5-a.y*.5); gl_Position=vec4(a,0.,1.); }"
        const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
precision highp float; varying vec2 p; uniform samplerExternalOES s; uniform mat4 m; uniform float t,v,stat,left;
float h(vec2 q){ return fract(sin(dot(q,vec2(12.9898,78.233)))*43758.5453); }
void main(){
  float row=floor(p.y*180.)*2., seed=mod(floor(t*25.),97.), a=abs(v);
  float roll=mod(t*35.7,460.)-50., k=(row-roll)/16., tear=mod(row-t*500.*sign(v),190.);
  float o=sin(row/40.+t*3.33)*.6+(h(vec2(row,seed))-.5)*stat*.24+sin(row/70.+t*16.7)*5.*a*a;
  if(abs(k)<2.4) o+=sin(k*3.)*stat*1.4*exp(-k*k);
  if(a>.15&&tear<14.) o+=sin(tear/14.*3.1416)*34.*v;
  vec3 c=texture2D(s,(m*vec4(clamp(p.x-o/480.,0.,1.),1.-p.y,0.,1.)).xy).rgb*.87;
  c*=1.-left*(1.-smoothstep(.35,.62,p.x));
  float line=floor(p.y*360.), d=stat*.0006;
  if(abs(row-roll)<5.) d+=stat*.012;
  if(line>349.) d+=stat*.035;
  if(a>.15&&tear<12.) d+=.3*a;
  float part=floor(p.x*(8.+16.*h(vec2(line,seed+3.)))+h(vec2(line,seed+7.))*9.);
  if(h(vec2(part+line*1.7,seed+11.))<d) c=mix(c,vec3(1.),.15+.7*h(vec2(part,line+seed)));
  gl_FragColor=vec4(c,1.);
}"""
    }
}
