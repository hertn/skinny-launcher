package app.skinnylauncher

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.*
import android.opengl.*
import android.opengl.GLES20.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Turns any video the TV can play into a tape: 480x360, 25 pictures a second, every picture a key frame, soft colours like VHS. */
object TapeMaker {
    private const val W = 480; private const val H = 360
    /** Only the start of a long video is used. A tape is a minute at most: a longer video is sped up to fit, at most to double speed. */
    private const val LONGEST_US = 120_000_000L
    private const val TAPE_US = 60_000_000L

    /** Source time per tape picture. A video of up to a minute keeps its own speed. */
    fun step(length: Long) = 40_000L * maxOf(length, TAPE_US) / TAPE_US

    /** One picture of the tape, next to it. */
    fun still(tape: File) = File(tape.path.removeSuffix(".mp4") + ".jpg")

    private fun videoTrack(ex: MediaExtractor) = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") } ?: throw SkinError("There is no video in that file")

    /** Can this file be wound as it is? */
    fun isTape(file: File): Boolean {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path); val t = videoTrack(ex); val f = ex.getTrackFormat(t); ex.selectTrack(t)
            if (f.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_VIDEO_AVC || f.getInteger(MediaFormat.KEY_WIDTH) > 1280) return false
            while (ex.sampleTime >= 0) { if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) return false; if (!ex.advance()) break }
            return true
        } catch (e: java.io.IOException) { throw SkinError("The TV cannot read that video") } finally { ex.release() }
    }

    fun make(from: File, to: File, progress: (Float) -> Unit) {
        val ex = MediaExtractor()
        try { ex.setDataSource(from.path) } catch (e: java.io.IOException) { ex.release(); throw SkinError("The TV cannot read that video") }
        var encoder: MediaCodec? = null; var decoder: MediaCodec? = null; var muxer: MediaMuxer? = null; var gl: Painter? = null
        try {
            val track = videoTrack(ex); val format = ex.getTrackFormat(track); ex.selectTrack(track)
            val length = minOf(if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else LONGEST_US, LONGEST_US)
            val step = step(length)
            val enc = encoder(); encoder = enc; gl = Painter(enc.createInputSurface()); enc.start()
            val turned = (if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0) % 180 != 0
            val w = format.getInteger(MediaFormat.KEY_WIDTH).toFloat(); val h = format.getInteger(MediaFormat.KEY_HEIGHT).toFloat()
            gl.shape(if (turned) h / w else w / h)
            val dec = try { MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { it.configure(format, gl.surface, null, 0); it.start() } }
                catch (e: Exception) { Log.w("tape", "no decoder", e); throw SkinError("This TV cannot play that kind of video") }
            decoder = dec
            val mux = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); muxer = mux
            val info = MediaCodec.BufferInfo(); var out = -1; var fed = false; var done = false; var picture = 0L; var idle = 0

            fun drain(end: Boolean) {
                while (true) {
                    val i = enc.dequeueOutputBuffer(info, if (end) 100_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 100) return else continue }
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { out = mux.addTrack(enc.outputFormat); mux.start() }
                    if (i < 0) continue
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(out, enc.getOutputBuffer(i)!!, info)
                    enc.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
            val key = Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }
            val got = MediaCodec.BufferInfo(); var first = -1L
            while (!done) {
                if (Thread.interrupted()) throw InterruptedException()
                if (!fed) {
                    val i = dec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) { dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = dec.dequeueOutputBuffer(got, 5_000)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) { if (++idle > 2000) throw SkinError("The TV got stuck on that video"); continue }
                if (o < 0) continue
                idle = 0
                if (first < 0) first = got.presentationTimeUs
                val at = got.presentationTimeUs - first; val wanted = got.size > 0 && at >= picture * step && at < length
                dec.releaseOutputBuffer(o, wanted)
                if (wanted) {
                    gl.take()
                    while (at >= picture * step) { enc.setParameters(key); gl.draw(picture * 40_000_000L, if (picture == 24L) still(to) else null); picture++; drain(false) }
                    progress((at.toFloat() / length).coerceIn(0f, 1f))
                }
                if (got.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || at >= length) done = true
            }
            idle = 0; enc.signalEndOfInputStream(); drain(true)
            if (out < 0 || picture < 25) throw SkinError("That video is too short: a tape needs at least a second")
            mux.stop()
        } finally {
            decoder?.release(); encoder?.release(); gl?.close(); ex.release()
            try { muxer?.release() } catch (e: IllegalStateException) { Log.w("tape", "unfinished file", e) }   // stopped half way: the caller deletes it
        }
        if (!isTape(to)) throw SkinError("This TV cannot make tapes")
    }

    private fun encoder(): MediaCodec {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 25); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0)
        }
        for (c in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) if (c.isEncoder && c.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }) {
            val codec = try { MediaCodec.createByCodecName(c.name) } catch (e: java.io.IOException) { continue }
            try { codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); return codec } catch (e: Exception) { Log.w("tape", "${c.name} cannot make tapes", e); codec.release() }
        }
        throw SkinError("This TV cannot make tapes")
    }

    /** Draws each picture of the video, cut to 4:3, into the encoder. */
    private class Painter(private val target: Surface) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); private val context: EGLContext; private val window: EGLSurface
        private val program: Int; private val texture: Int; private val frames: SurfaceTexture; private val ready = Semaphore(0)
        val surface: Surface
        private val m = FloatArray(16); private var sx = 1f; private var sy = 1f
        private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

        init {
            val v = IntArray(2); EGL14.eglInitialize(display, v, 0, v, 1)
            val configs = arrayOfNulls<EGLConfig>(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* recordable */, 1, EGL14.EGL_NONE), 0, configs, 0, 1, v, 0)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            window = EGL14.eglCreateWindowSurface(display, configs[0], target, intArrayOf(EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, window, window, context)) throw SkinError("This TV cannot make tapes")
            program = glCreateProgram()
            for ((type, code) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to FRAGMENT)) { val s = glCreateShader(type); glShaderSource(s, code); glCompileShader(s); glAttachShader(program, s) }
            glLinkProgram(program)
            val t = IntArray(1); glGenTextures(1, t, 0); texture = t[0]; glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            for (k in listOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GL_LINEAR)
            for (k in listOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GL_CLAMP_TO_EDGE)
            frames = SurfaceTexture(texture).also { it.setOnFrameAvailableListener({ ready.release() }, Handler(Looper.getMainLooper())) }
            surface = Surface(frames)
        }
        fun shape(aspect: Float) { val want = W.toFloat() / H; if (aspect > want) sx = want / aspect else sy = aspect / want }
        fun take() { if (!ready.tryAcquire(3, TimeUnit.SECONDS)) throw SkinError("The TV got stuck on that video"); frames.updateTexImage(); frames.getTransformMatrix(m) }
        fun draw(ns: Long, still: File?) {
            glViewport(0, 0, W, H); glUseProgram(program)
            glUniformMatrix4fv(glGetUniformLocation(program, "m"), 1, false, m, 0); glUniform2f(glGetUniformLocation(program, "cut"), sx, sy)
            val a = glGetAttribLocation(program, "a"); glEnableVertexAttribArray(a); glVertexAttribPointer(a, 2, GL_FLOAT, false, 0, quad); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            if (still != null) {
                val b = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder()); glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, b); b.position(0)
                val p = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(b) }   // GL starts at the bottom
                still.outputStream().use { Bitmap.createBitmap(p, 0, 0, W, H, Matrix().apply { setScale(1f, -1f) }, false).compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            EGLExt.eglPresentationTimeANDROID(display, window, ns); EGL14.eglSwapBuffers(display, window)
        }
        fun close() {
            surface.release(); frames.release()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
            target.release()
        }
        private companion object {
            const val VERTEX = "attribute vec2 a; varying vec2 p; void main(){ p=a*.5+.5; gl_Position=vec4(a,0.,1.); }"
            // sharp-ish brightness, colours smeared sideways
            const val FRAGMENT = """#extension GL_OES_EGL_image_external : require
precision highp float; varying vec2 p; uniform samplerExternalOES s; uniform mat4 m; uniform vec2 cut;
vec3 at(float x,float y){ vec2 q=(p+vec2(x/480.,y/360.)-.5)*cut+.5; return texture2D(s,(m*vec4(q,0.,1.)).xy).rgb; }
void main(){
  vec3 c=vec3(0.), w=vec3(0.);
  for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++) c+=at(float(i)*.5,float(j)*.35);
  for(int i=-3;i<=3;i++) w+=at(float(i)*2.+2.,0.);
  c/=9.; w/=7.; const vec3 k=vec3(.299,.587,.114);
  gl_FragColor=vec4(clamp(vec3(dot(c,k))*1.04+(w-dot(w,k))*1.3,0.,1.),1.);
}"""
        }
    }
}
