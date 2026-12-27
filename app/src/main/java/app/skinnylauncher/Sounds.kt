package app.skinnylauncher

import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import kotlin.concurrent.thread

/** The sounds of one skin, as loud as Settings says. */
class Sounds(private val shelf: SkinShelf, private val prefs: SharedPreferences) {
    private var pool: SoundPool? = null; private var ids = emptyMap<String, Int>(); private var last = 0L; private var varies = false
    val any get() = ids.isNotEmpty()
    /** 0 is off, 5 is what the skin is made for, 10 is almost three times that. */
    val volume get() = prefs.getInt("volume", 5)

    fun load(id: String, skin: Skin) {
        release(); varies = skin.videos.isNotEmpty(); val wanted = mapOf("forward" to skin.forward, "back" to skin.back, "open" to skin.open, "close" to skin.close).filterValues { it != null }
        if (wanted.isEmpty()) return
        val new = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()).build()
        ids = wanted.mapValues { (_, f) -> if (id.startsWith("my/")) new.load(shelf.file(id, f!!).path, 1) else new.load(shelf.asset(id, f!!), 1) }
        pool = new
    }
    // not here on the main thread: release() waits for loading to end, and a TV whose decoder is stuck never ends it
    fun release() { pool?.let { old -> thread { old.release() } }; pool = null; ids = emptyMap() }

    /** The next sound is as loud as the first one. */
    fun fresh() { last = 0 }
    fun play(name: String) {
        if (volume == 0) return
        // flipping fast: the first sound is heard, the rest stay in the background. No two clicks of a tape are quite the same, but a note keeps its pitch
        val now = SystemClock.uptimeMillis(); val base = if (name == "open" || name == "close") .4f else if (now - last < 350) .13f else .28f; last = now
        val v = (base * Math.pow(volume / 5.0, 1.5).toFloat()).coerceAtMost(1f)
        ids[name]?.let { pool?.play(it, v, v, 1, 0, if (varies) .97f + Math.random().toFloat() * .06f else 1f) }
    }
}
