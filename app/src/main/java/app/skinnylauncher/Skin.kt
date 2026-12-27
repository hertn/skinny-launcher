package app.skinnylauncher

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A mistake in a skin file, worded so the person (or AI) who wrote it can fix it. */
class SkinError(message: String) : Exception(message)

/** Reads one { } block of skin.json. Every key must be known, so a typo is reported instead of ignored. */
class Block(private val json: JSONObject, private val path: String, private val text: String, private val from: Int = 0, val fonts: MutableSet<String> = LinkedHashSet()) {
    private val known = HashSet<String>()

    /** Where a key of this very block stands: not the same word as a value, or inside a smaller block. -1 when not found. */
    private fun find(key: String): Int {
        var depth = 0; var i = from
        while (i < text.length) {
            when (text[i]) {
                '"' -> {
                    var end = i + 1
                    while (end < text.length && text[end] != '"') end += if (text[end] == '\\') 2 else 1
                    if (depth == 1 && text.startsWith("\"$key\"", i) && text.drop(end + 1).trimStart().startsWith(":")) return i
                    i = end
                }
                '{', '[' -> depth++
                '}', ']' -> if (--depth == 0) return -1
            }
            i++
        }
        return -1
    }

    private fun fail(key: String, why: String): Nothing {
        val at = find(key)
        throw SkinError((if (at >= 0) "Line ${text.take(at).count { it == '\n' } + 1}: " else "") + "\"${if (path.isEmpty()) key else "$path.$key"}\" $why")
    }

    /** The word is not in this block, so point at the block and not at the same word further down. */
    private fun missing(key: String): Nothing =
        throw SkinError(if (path.isEmpty()) "\"$key\" is missing" else "Line ${text.take(from).count { it == '\n' } + 1}: \"$path.$key\" is missing")

    private fun raw(key: String): Any? { known += key; return json.opt(key).takeIf { it != JSONObject.NULL } }

    fun num(key: String, default: Float?, min: Float = -10000f, max: Float = 10000f): Float {
        val v = raw(key) ?: return default ?: missing(key)
        val f = (v as? Number)?.toFloat() ?: fail(key, "must be a number")
        if (f < min || f > max) fail(key, "must be between ${min.toInt()} and ${max.toInt()}")
        return f
    }

    fun flag(key: String, default: Boolean = false): Boolean = when (val v = raw(key)) { null -> default; is Boolean -> v; else -> fail(key, "must be true or false") }

    fun str(key: String, default: String?, vararg allowed: String): String {
        val v = raw(key) ?: return default ?: missing(key)
        if (v !is String) fail(key, "must be text in quotes")
        if (allowed.isNotEmpty() && v !in allowed) fail(key, "must be one of: ${allowed.joinToString(", ")}")
        return v
    }

    /** A file inside the skin's own folder. */
    fun file(key: String): String? = raw(key)?.let { checkFile(key, it) }

    /** A font for one part: a file, "sans", or null for the font of the whole skin. */
    fun font(): String? = if (raw("font") == "sans") "sans" else file("font")?.also { fonts += it }

    /** Every word in this block with its file. */
    fun allFiles(): Map<String, String> = json.keys().asSequence().toList().associateWith { file(it) ?: missing(it) }

    /** Every word in this block with its text, in the order it was written. */
    fun allTexts(): Map<String, String> = json.keys().asSequence().toList().associateWith { str(it, null) }

    fun files(key: String): List<String> {
        val v = raw(key) ?: return emptyList()
        if (v !is JSONArray) fail(key, "must be a list like [\"a.mp4\", \"b.mp4\"]")
        return (0 until v.length()).map { checkFile(key, v.get(it)) }
    }

    private fun checkFile(key: String, v: Any): String {
        if (v !is String || !Regex("[A-Za-z0-9 _-][A-Za-z0-9 ._-]*").matches(v)) fail(key, "must be the name of a file in the skin folder")
        return v
    }

    /** #RRGGBB or #RRGGBBAA, as on the web. */
    fun color(key: String, default: Int?): Int {
        val v = raw(key) ?: return default ?: missing(key)
        val hex = (v as? String)?.takeIf { Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})").matches(it) } ?: fail(key, "must be a colour like #ffe94a or #ffe94acc")
        val rgb = hex.substring(1, 7).toInt(16)
        val alpha = if (hex.length == 9) hex.substring(7).toInt(16) else 255
        return (alpha shl 24) or rgb
    }

    fun <T> block(key: String, read: (Block) -> T): T? {
        val v = raw(key) ?: return null
        if (v !is JSONObject) fail(key, "must be a block in { }")
        val b = Block(v, if (path.isEmpty()) key else "$path.$key", text, maxOf(from, find(key)), fonts)
        return read(b).also { b.finish() }
    }

    /** A list of blocks: [ { }, { } ]. */
    fun <T> blocks(key: String, read: (Block) -> T): List<T> {
        val v = raw(key) ?: return emptyList(); var at = maxOf(from, find(key))
        if (v !is JSONArray) fail(key, "must be a list of blocks like [ { }, { } ]")
        return (0 until v.length()).map { i ->
            val o = v.get(i) as? JSONObject ?: fail(key, "must be a list of blocks like [ { }, { } ]")
            at = text.indexOf('{', at); val b = Block(o, if (path.isEmpty()) key else "$path.$key", text, at, fonts)
            var depth = 0   // on to the end of this block; a file name cannot hold a bracket
            do { if (text[at] == '{') depth++ else if (text[at] == '}') depth--; at++ } while (depth > 0 && at < text.length)
            read(b).also { b.finish() }
        }
    }

    /** Places like [[10, 20], [30, 40]]. */
    fun points(key: String): List<Pair<Float, Float>> {
        val v = raw(key) ?: return listOf(0f to 0f); val why = "must be a list of places like [[10, 20], [30, 40]]"
        if (v !is JSONArray) fail(key, why)
        return (0 until v.length()).map { i -> val q = v.optJSONArray(i); if (q == null || q.length() != 2 || q.opt(0) !is Number || q.opt(1) !is Number) fail(key, why); q.getDouble(0).toFloat() to q.getDouble(1).toFloat() }
    }

    fun <T> needed(key: String, read: (Block) -> T): T = block(key, read) ?: missing(key)

    /** Everything in here is checked somewhere else. */
    fun anything() { known += json.keys().asSequence() }

    fun finish() { json.keys().forEach { if (it !in known) fail(it, "is not something a skin can set") } }
}

class Words(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val size = b.num("size", null, 8f, 600f)
    val weight = b.num("weight", 400f, 100f, 900f).toInt(); val color = b.color("color", null)
    val right = b.str("align", "left", "left", "right") == "right"
    val shadow = b.color("shadow", 0); val blink = b.flag("blink")
    val idle = b.str("idle", ""); val forward = b.str("forward", ""); val back = b.str("back", ""); val font = b.font()
}

class Picked(b: Block) {
    val grow = b.num("grow", 1f, 1f, 2f); val border = b.color("border", 0); val borderWidth = b.num("borderWidth", 0f, 0f, 40f)
    val color = b.color("color", 0xFFFFFFFF.toInt()); val background = b.color("background", 0); val shadow = b.num("shadow", 0f, 0f, 1f); val borderGap = b.num("borderGap", 0f, 0f, 40f)
}

class Rows(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val width = b.num("width", null, 10f)
    val rowHeight = b.num("rowHeight", null, 10f); val size = b.num("size", null, 8f, 600f)
    val color = b.color("color", null); val corner = b.num("corner", 0f, 0f); val background = b.color("background", 0)
    val rowBackground = b.color("rowBackground", 0); val preview = b.block("preview", ::Frame)
    val title = b.needed("title", ::Words); val selected = b.needed("selected", ::Picked); val font = b.font()
}

class Frame(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val width = b.num("width", null, 10f); val corner = b.num("corner", 0f, 0f)
    val border = b.color("border", 0); val borderWidth = b.num("borderWidth", 0f, 0f, 40f); val background = b.color("background", 0)
    /** Logos drawn with teletext blocks in a space this high, and what to show there while Settings is chosen. */
    val teletext = b.flag("teletext"); val height = b.num("height", width * 9 / 16, 10f); val settings = b.file("settings")
}

/** A panel behind the first row of a grid at the bottom of the screen. Going down from it opens the whole grid, with its top at [open]. */
class Dock(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val width = b.num("width", null, 10f); val height = b.num("height", null, 10f)
    val corner = b.num("corner", 0f, 0f); val background = b.color("background", 0); val open = b.num("open", 140f, 0f, 1000f); val names = b.flag("names")
    /** Instead of the overlays of the apps, for the rows under the first one. */
    /** "frosted" is the smeared picture of effects.glass; "clear" keeps the picture and squeezes what lies [push] outside into the edges, [bend] deep. */
    val clear = b.str("glass", "frosted", "frosted", "clear") == "clear"; val bend = b.num("bend", 54f, 0f, 200f); val push = b.num("push", bend * 1.3f, 0f, 400f); val shine = b.color("shine", 0)
    val restOverlay = b.block("restOverlay", ::Overlay); val restSelectedOverlay = b.block("restSelectedOverlay", ::Overlay)
}

/** What the chosen app has to show, as a big picture behind everything with its name and a few words. */
class Shelf(b: Block) { val title = b.needed("title", ::Words); val about = b.block("about", ::Words); val width = b.num("width", 1100f, 100f); val posters = b.block("posters", ::Posters)
    /** Shown while Up leads to the picture alone. */
    val hint = b.block("hint", ::Hint)
    /** Where the dots of several shows stand while the picture is alone; without it they are always there, under the words. */
    val dots = b.num("dots", 0f, 0f, 1080f)
    /** Where the title stands on wide pictures that have no words in them, in its own lettering if the app supplies that. Without this such apps show their posters. */
    val logo = b.block("logo", ::TitleArt)
    /** How long each picture stays before the next one comes. */
    val seconds = (b.num("seconds", 9f, 3f, 600f) * 1000).toLong()
    /** How dark the bottom and the left of the pictures get, so that words can be read. */
    val shade = b.num("shade", 1f, 0f, 1f)
}

/** The most room the title of a show gets, standing on [bottom]. */
class TitleArt(b: Block) { val x = b.num("x", null); val bottom = b.num("bottom", null); val width = b.num("width", 640f, 50f); val height = b.num("height", 220f, 20f) }

/** A few words with an arrow above them, x is their middle. */
class Hint(b: Block) {
    val text = b.str("text", "Press up for full screen"); val x = b.num("x", 960f); val y = b.num("y", null); val size = b.num("size", 23f, 8f, 200f)
    /** How long after coming home it fades away; 0 is never. */
    val seconds = (b.num("seconds", 0f, 0f, 600f) * 1000).toLong()
    val color = b.color("color", 0x9EFFFFFF.toInt()); val weight = b.num("weight", 500f, 100f, 900f).toInt(); val font = b.font()
}

/** The shows side by side as posters, standing on [bottom], with the name of their row above. */
class Posters(b: Block) {
    val x = b.num("x", null); val bottom = b.num("bottom", null); val height = b.num("height", null, 50f, 900f); val gap = b.num("gap", 40f, 0f); val corner = b.num("corner", 0f, 0f)
    val headingSize = b.num("headingSize", 38f, 8f, 200f); val color = b.color("color", 0xFFFFFFFF.toInt()); val font = b.font()
    /** How the chosen poster looks; without it, like the chosen app. */
    val selected = b.block("selected", ::Picked)
}

/** A Settings button of its own, for skins that do not want Settings among the apps. x and y are its top left corner. */
class Button(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val size = b.num("size", null, 20f, 400f)
    val color = b.color("color", null); val background = b.color("background", 0); val selected = b.needed("selected", ::Picked)
    val corner = b.num("corner", size / 2, 0f); val image = b.file("image"); val textSize = b.num("textSize", 0f, 0f, 200f); val font = b.font()
    /** The picture as it is, such as a photo, cut to the shape of the button, instead of painted in one colour. */
    val ownColors = b.flag("ownColors"); val choices = b.files("choices")
    /** "control": reaching it opens the control center. Where that is off it is a Settings button like any other. */
    val control = b.str("opens", "settings", "settings", "control") == "control"
    /** More buttons in a row, the first one at x. Empty: only Settings. */
    val buttons = b.blocks("buttons") { Extra(it, color) }; val gap = b.num("gap", size * .3f, 0f)
    var nameSize = 0f; var nameColor = 0
    init {
        b.block("names") { n -> nameSize = n.num("size", null, 8f, 200f); nameColor = n.color("color", 0xFFFFFFFF.toInt()) }
        if (choices.isNotEmpty() && (image !in choices || choices.size > 12)) throw SkinError("\"settingsButton.choices\" can have up to 12 pictures, and \"image\" must be one of them")
        if (buttons.isNotEmpty() && buttons.none { it.does == "settings" }) throw SkinError("\"settingsButton.buttons\" needs one that does \"settings\"")
    }
}

/** One button of the row and what it does. */
class Extra(b: Block, plain: Int) { val does = b.str("does", null, "inputs", "store", "skins", "light", "settings"); val image = b.file("image"); val color = b.color("color", plain); val ownColors = b.flag("ownColors") }

/** How things move, each picked from a short list, so that no skin can make a TV stutter. A speed of 2 is twice as fast. */
class Animations(b: Block) {
    val move = b.str("move", "", "instant", "smooth", "bouncy", "steps"); val moveSpeed = b.num("moveSpeed", 1f, .25f, 4f)
    val selected = b.str("selected", "none", "none", "pulse", "glow", "float", "shake"); val selectedSpeed = b.num("selectedSpeed", 1f, .25f, 4f)
    val open = b.str("open", "none", "none", "fade", "zoom", "off", "static"); private val openSpeed = b.num("openSpeed", 1f, .25f, 4f)
    val background = b.str("background", "fade", "cut", "fade", "slide", "static"); private val backgroundSpeed = b.num("backgroundSpeed", 1f, .25f, 4f)
    val openMs = if (open == "none") 0L else (420 / openSpeed).toLong(); val backgroundMs = if (background == "cut") 1f else 600 / backgroundSpeed
}

/** A picture or some words anywhere on the screen. */
class Decoration(b: Block) {
    val image = b.file("image"); val text = b.str("text", ""); val x = b.num("x", null); val y = b.num("y", null)
    val width = b.num("width", 0f, 0f); val height = b.num("height", 0f, 0f); val solid = b.num("solid", 1f, 0f, 1f); val sharp = b.flag("sharp")
    val frames = b.num("frames", 1f, 1f, 100f).toInt(); val fps = b.num("fps", 4f, .1f, 30f)
    val wave = b.num("wave", 0f, 0f, 500f); val waveSeconds = b.num("waveSeconds", 4f, .2f, 600f); val blink = b.num("blink", 0f, 0f, 60f)
    val size = b.num("size", 40f, 8f, 600f); val color = b.color("color", 0xFFFFFFFF.toInt()); val weight = b.num("weight", 400f, 100f, 900f).toInt(); val font = b.font()
    val align = b.str("align", "left", "left", "center", "right"); val room = b.num("room", 0f, 0f)
    val front = b.flag("front"); private val on = b.str("on", "home", "home", "settings", "both")
    /** A piece of clear glass instead of a picture. With [hug] its left edge keeps that far from the clock, however long the time is. */
    val glass = b.flag("glass"); val corner = b.num("corner", height / 2, 0f); val background = b.color("background", 0); val shine = b.color("shine", 0); val bend = b.num("bend", 14f, 0f, 200f); val push = b.num("push", bend * 1.3f, 0f, 400f); val hug = b.num("hug", 0f, 0f)
    val moves = wave > 0 || blink > 0 || frames > 1
    fun shownIn(settings: Boolean) = on == "both" || (on == "settings") == settings
    init { if (glass) { if (image != null || text.isNotEmpty() || width <= 0 || height <= 0) throw SkinError("a \"glass\" decoration needs \"width\" and \"height\", and no \"image\" or \"text\"") } else if ((image == null) == text.isEmpty()) throw SkinError("each of the \"decorations\" needs an \"image\" or a \"text\", and not both") }
    /** Pictures the owner of the TV can pick from instead of [image]. */
    val choices = b.files("choices")
    init { if (choices.isNotEmpty() && (image !in choices || choices.size > 12)) throw SkinError("\"choices\" can have up to 12 pictures, and \"image\" must be one of them") }
}

/** A picture laid over every tile, such as a window frame. x and y: how far left of and above the tile it starts. */
class Overlay(b: Block) { val image = b.file("image") ?: throw SkinError("an \"overlay\" needs an \"image\""); val x = b.num("x", 0f); val y = b.num("y", 0f) }

class Apps(b: Block) {
    val layout = b.str("layout", null, "row", "grid", "list")
    val x = b.num("x", null); val y = b.num("y", null); val width = b.num("width", null, 10f)
    val gap = b.num("gap", 0f, 0f); val rowGap = b.num("rowGap", gap, 0f); val columns = b.num("columns", 4f, 1f, 12f).toInt()
    val corner = b.num("corner", 0f, 0f); val numbers = b.flag("numbers")
    /** Page numbers as on teletext: the first app's number, 0 for none. */
    val pages = b.num("pages", 0f, 0f, 899f).toInt(); val numberColor = b.color("numberColor", 0)
    val rowHeight = b.num("rowHeight", if (layout == "list") null else 0f, 0f); val size = b.num("size", if (layout == "list") null else 40f, 8f, 600f)
    val color = b.color("color", 0xFFFFFFFF.toInt()); val selected = b.needed("selected", ::Picked)
    val shine = b.color("shine", 0); val pixels = b.num("pixels", 0f, 0f, 20f).toInt(); val spread = b.flag("spread")
    val overlay = b.block("overlay", ::Overlay); val selectedOverlay = b.block("selectedOverlay", ::Overlay)
    /** How many times as wide as high a tile is. TV banners are 16:9; another shape cuts a little off them. */
    val shape = b.num("shape", 16 / 9f, .5f, 3f)
    val dock = b.block("dock", ::Dock)
    val font = b.font(); var nameFont: String? = null
    var nameSize = 0f; var nameColor = 0
    init { b.block("name") { n -> nameColor = n.color("color", 0xFFFFFFFF.toInt()); nameSize = n.num("size", 34f, 8f, 200f); if (n.str("show", "selected", "selected", "never") == "never") nameSize = 0f; nameFont = n.font() } }
}

/** The look of the buttons in the control center. The notice and the gear take from [like] what they do not say themselves. */
class Keys(b: Block, like: Keys? = null, piece: Boolean = false) {
    val columns: Int = b.num("columns", like?.columns?.toFloat() ?: 2f, 1f, 4f).toInt(); val x: Float = b.num("x", like?.x?.takeIf { !piece }); val y: Float = b.num("y", if (like == null || piece) null else -1f)
    val width: Float = b.num("width", if (piece) like?.width else like?.let { it.width * it.columns + it.gap * (it.columns - 1) }, 10f); val height: Float = b.num("height", like?.height, 10f)
    val gap: Float = b.num("gap", like?.gap ?: 20f, 0f); val rowGap: Float = b.num("rowGap", like?.rowGap ?: gap, 0f); val corner: Float = b.num("corner", like?.corner ?: 0f, 0f)
    val size: Float = b.num("size", like?.size, 8f, 200f); val valueSize: Float = b.num("valueSize", like?.valueSize ?: size, 8f, 200f); val weight: Int = b.num("weight", like?.weight?.toFloat() ?: 600f, 100f, 900f).toInt()
    val color: Int = b.color("color", like?.color); val valueColor: Int = b.color("valueColor", like?.valueColor ?: color); val shadow: Int = b.color("shadow", like?.shadow ?: 0); val background: Int = b.color("background", like?.background ?: 0)
    /** 0 leaves the pictures out. With an iconBackground they stand on a round spot, in iconOn while the thing is on. */
    val iconSize: Float = b.num("iconSize", like?.iconSize ?: 0f, 0f, 400f); val iconColor: Int = b.color("iconColor", like?.iconColor ?: color); val iconBackground: Int = b.color("iconBackground", like?.iconBackground ?: 0); val iconOn: Int = b.color("iconOn", like?.iconOn ?: iconBackground)
    /** "side": the picture left of the words. "stacked": above them, both in the middle. "icon": only the picture. */
    val style: String = b.str("style", like?.style ?: "side", "side", "stacked", "icon")
    /** iconLit: the picture itself while the thing is on. ownColors: the skin's own picture is not painted. shine: a line of light round the button. */
    val iconLit: Int = b.color("iconLit", like?.iconLit ?: 0); val ownColors: Boolean = b.flag("ownColors", like?.ownColors == true); val shine: Int = b.color("shine", like?.shine ?: 0)
    /** Smears what is behind the button. Over other apps that needs Android 11; before it the background is made thicker there. */
    val glass: Boolean = b.flag("glass", like?.glass == true); val bend: Float = b.num("bend", like?.bend ?: 20f, 0f, 200f); val push: Float = b.num("push", like?.push ?: (bend * 1.3f), 0f, 400f)
    /** What the button says while the thing is off is left out, and a name of two lines keeps both. */
    val hideOff: Boolean = b.flag("hideOff", like?.hideOff == true)
    val iconX: Float = b.num("iconX", like?.iconX ?: 20f, 0f); val iconY: Float = b.num("iconY", like?.iconY ?: 0f, 0f)
    val textX: Float = b.num("textX", like?.textX ?: 20f, 0f); val textY: Float = b.num("textY", like?.textY ?: 0f, 0f)
    val overlay: Overlay? = b.block("overlay", ::Overlay) ?: like?.overlay; val selectedOverlay: Overlay? = b.block("selectedOverlay", ::Overlay) ?: like?.selectedOverlay
    val selected: Picked = b.block("selected", ::Picked) ?: like?.selected ?: throw SkinError("\"controlCenter.buttons\" needs \"selected\""); val font: String? = b.font() ?: like?.font
}

/** The panel that opens over everything while Home is held. */
class Control(b: Block) {
    val x = b.num("x", null); val y = b.num("y", null); val width = b.num("width", null, 100f); val corner = b.num("corner", 0f, 0f); val pixels = b.num("pixels", 0f, 0f, 20f).toInt()
    /** Without a height it is as high as what is in it, with [pad] under the last thing. */
    val height = b.num("height", 0f, 0f, 1080f); val pad = b.num("pad", 36f, 0f)
    val background = b.color("background", 0); val backgroundEnd = b.color("backgroundEnd", background); val border = b.color("border", 0); val borderWidth = b.num("borderWidth", 0f, 0f, 40f)
    /** How much darker the rest of the screen gets. */
    val dim = b.num("dim", .3f, 0f, 1f)
    /** A picture as the panel. Its lowest [foot] always stays at the bottom, however high the panel is. */
    val picture = b.block("picture", ::Overlay); val foot = b.num("foot", 0f, 0f)
    val open = b.str("open", "slide", "slide", "drop", "fade", "static")
    val clock = b.block("clock", ::Words); val date = b.block("date", ::Words); val title = b.block("title", ::Words); val titleText = title?.idle.orEmpty().ifEmpty { "Control center" }
    val keys = b.needed("buttons") { Keys(it) }
    val note = b.block("note") { Keys(it, keys) } ?: Keys(Block(JSONObject(), "controlCenter.note", ""), keys)
    /** The gear as a button of its own. Without it Settings is one of the buttons. */
    val settings = b.block("settings") { Keys(it, keys) }
    /** Every button at a place and in a size of its own. The devices and inputs to pick from still use the rows of [keys]. */
    val pieces: Map<String, Keys> = b.block("pieces") { p -> ALL.filter { it != "note" }.mapNotNull { id -> p.block(id) { Keys(it, keys, piece = true) }?.let { id to it } }.toMap() }.orEmpty()
    init { if (pieces.isNotEmpty()) ALL.firstOrNull { it != "note" && it !in MORE && it !in pieces && !(it == "settings" && settings != null) }?.let { throw SkinError("\"controlCenter.pieces\" has no place for \"$it\"") } }
    /** Buttons that are only there when the skin asks for them, here or with a place in [pieces]. */
    val extra: Set<String> = b.files("extra").toSet() + pieces.keys.filter { it in MORE }
    init { extra.firstOrNull { it !in MORE }?.let { throw SkinError("\"controlCenter.extra\" has no button \"$it\". There are: ${MORE.joinToString(", ")}") } }
    init { if (pieces.isNotEmpty()) extra.firstOrNull { it !in pieces }?.let { throw SkinError("\"controlCenter.pieces\" has no place for \"$it\"") } }
    /** The button that is chosen when it opens. */
    val start = b.str("start", "wifi", *ALL.toTypedArray())
    /** The clock, the Settings button and the decorations of the home screen are gone while it is open. */
    val hidesClock = b.flag("hidesClock")
    /** Smears the whole screen behind the buttons, not only what is under them. */
    val blur = b.flag("blur")
    val names = b.block("names") { it.allTexts() }.orEmpty().also { known(it) }; val icons = b.block("icons") { it.allFiles() }.orEmpty().also { known(it) }
    private fun known(m: Map<String, String>) { m.keys.firstOrNull { it !in ALL }?.let { throw SkinError("\"controlCenter\" has no button \"$it\". There are: ${ALL.joinToString(", ")}") } }
    val hasGlass = blur || (pieces.values + keys + note + listOfNotNull(settings)).any { it.glass }
    fun time(closing: Boolean) = when (open) { "drop" -> if (closing) 420f else 900f; "static" -> if (closing) 380f else 620f; "fade" -> if (closing) 160f else 220f; else -> if (closing) 220f else 360f }
    val fonts = listOfNotNull(clock?.font, date?.font, title?.font, keys.font, note.font, settings?.font, *pieces.values.map { it.font }.toTypedArray()).filter { it != "sans" }.toSet()
    val files = icons.values.toSet() + listOfNotNull(picture, keys.overlay, keys.selectedOverlay, note.overlay, note.selectedOverlay, settings?.overlay, settings?.selectedOverlay, *pieces.values.flatMap { listOf(it.overlay, it.selectedOverlay) }.toTypedArray()).map { it.image }
    private companion object { val ALL = listOf("wifi", "bluetooth", "sleep", "sound", "inputs", "accessibility", "settings", "off", "note", "search", "controller", "launcher", "profile"); val MORE = listOf("search", "controller", "launcher", "profile") }
}

fun light(c: Int) = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 2550f

class Skin private constructor(b: Block, val isDark: Boolean) {
    /** The same skin in other colours, for the button that switches between light and dark. */
    var hasDark = false; private set
    init { b.block("dark") { hasDark = true; it.anything() } }
    private var otherFiles = emptyList<String>()
    val name = b.str("name", null)
    /** The maker's own number. A higher one in the skin library is an update. */
    val version = b.str("version", "").also { if (it.isNotEmpty() && !Regex("\\d{1,6}(\\.\\d{1,6}){0,3}").matches(it)) throw SkinError("\"version\" must be a number like \"1.0\" or \"1.2.3\"") }
    val wide = b.str("screen", "16:9", "16:9", "4:3") == "16:9"
    val font = b.str("font", "sans").let { if (it == "sans") null else b.file("font")?.also { f -> b.fonts += f } }
    val uppercase = b.flag("uppercase"); val settingsName = b.str("settingsName", "Settings")
    var image: String? = null; var scene: Scene? = null; var backColor = 0; var shade = 0f; var shadeLeft = 0f; var videos = emptyList<String>()
    val clock = b.block("clock", ::Words); val date = b.block("date", ::Words); val status = b.block("status", ::Words); val page = b.block("page", ::Words)
    val shelf = b.block("shelf", ::Shelf); val animations = b.block("animations", ::Animations) ?: Animations(Block(JSONObject(), "animations", ""))
    val decorations = b.blocks("decorations", ::Decoration)
    val choices get() = decorations.firstOrNull { it.choices.isNotEmpty() }?.choices ?: settingsButton?.choices.orEmpty()
    val firstChoice get() = decorations.firstOrNull { it.choices.isNotEmpty() }?.image ?: settingsButton?.image
    /** The Settings button stands under the tiles, so Down leads to it. A docked grid opens downwards, so there it is always Up. */
    /** The picture to pick stands above the tiles, so Up can reach it. */
    val faceAbove get() = settingsButton != null && settingsBelow && apps.layout != "list" && decorations.any { it.choices.isNotEmpty() && it.shownIn(false) && it.y < apps.y }
    val settingsBelow get() = apps.dock == null && (settingsButton?.y ?: 0f) > apps.y
    /** Own pictures for apps, by the name of the package; "settings" is the Settings tile. */
    val icons = b.block("icons") { it.allFiles() } ?: emptyMap()
    /** Who made the skin and what is in it: what to whom. */
    val credits = b.block("credits") { it.allTexts() } ?: emptyMap()
    val apps = b.needed("apps", ::Apps); val picture = b.block("picture", ::Frame)
    val settingsButton = b.block("settingsButton", ::Button)
    val menu = b.needed("menu", ::Rows); val options = b.needed("options", ::Frame)
    private val ownControl = b.block("controlCenter", ::Control)
    /** Its own control center, or a plain one in the colours of its menu. */
    val control: Control by lazy { ownControl ?: plainControl() }
    var scanlines = 0f; var static = 0; var fringe = 0f; var round = 0f; var squiggle = false; var glass = false; var smooth = false
    var forward: String? = null; var back: String? = null; var open: String? = null; var close: String? = null

    init {
        b.needed("background") { g ->
            image = g.file("image"); backColor = g.color("color", 0xFF000000.toInt()); shade = g.num("shade", 0f, 0f, 1f); shadeLeft = g.num("shadeLeft", 0f, 0f, 1f)
            scene = g.block("scene", ::Scene); videos = g.files("videos"); g.str("onMove", "wind", "wind")
        }
        b.block("effects") { e ->
            scanlines = e.num("scanlines", 0f, 0f, 10f); static = e.num("static", 0f, 0f, 16f).toInt(); fringe = e.num("fringe", 0f, 0f, 10f)
            round = e.num("roundScreen", 0f, 0f, 200f); squiggle = e.flag("squiggle"); glass = e.flag("glass"); smooth = e.flag("smooth")
        }
        if (decorations.any { it.choices.isNotEmpty() } && settingsButton?.choices.orEmpty().isNotEmpty()) throw SkinError("only one of \"settingsButton\" and the \"decorations\" can have \"choices\"")
        if (apps.dock != null && (apps.layout != "grid" || apps.dock.open >= apps.y)) throw SkinError("\"apps.dock\" needs the grid layout, and its \"open\" has to be higher up than the \"y\" of the apps")
        b.block("sounds") { s -> forward = s.file("forward"); back = s.file("back"); open = s.file("open"); close = s.file("close") }
    }

    private fun plainControl(): Control {
        fun hex(c: Int) = "#%06x%02x".format(c and 0xFFFFFF, c ushr 24)
        fun see(c: Int, by: Int) = (by shl 24) or (c and 0xFFFFFF)
        val ink = menu.color or (255 shl 24); val behind = listOf(options.background, menu.background, backColor).firstOrNull { it ushr 24 > 0 } ?: 0
        val back = see(if (kotlin.math.abs(light(behind) - light(ink)) > .4f) behind else if (light(ink) > .5f) 0x14161c else 0xf4f4f6, 0xFF); val round = minOf(maxOf(menu.corner, options.corner), 40f)
        val on = menu.selected.background.takeIf { it ushr 24 > 0 } ?: ink; val onInk = if (kotlin.math.abs(light(menu.selected.color) - light(on)) > .25f) menu.selected.color else if (light(on) > .5f) 0x111111 else 0xffffff
        val x = (if (wide) 1920 else 1440) - 768; fun o(vararg p: Pair<String, Any>) = JSONObject().apply { p.forEach { put(it.first, it.second) } }
        val face = menu.font?.let { arrayOf<Pair<String, Any>>("font" to it) } ?: emptyArray()
        val json = o("x" to x, "y" to 48, "width" to 720, "corner" to round, "background" to hex(back), "border" to hex(see(ink, 0x30)), "borderWidth" to 2, "open" to if (animations.open == "static") "static" else if (animations.move == "steps") "fade" else "slide",
            "clock" to o("x" to x + 44, "y" to 84, "size" to 72, "weight" to 600, "color" to hex(ink), *face), "date" to o("x" to x + 46, "y" to 174, "size" to 28, "color" to hex(see(ink, 0xB8)), *face),
            "settings" to o("x" to x + 592, "y" to 92, "width" to 84, "height" to 84, "corner" to if (round > 0) 42 else 0, "iconSize" to 40),
            "buttons" to o("x" to x + 36, "y" to 238, "width" to 314, "height" to 128, "gap" to 20, "corner" to round * .7f, "size" to 27, "valueSize" to 23, "color" to hex(ink), "valueColor" to hex(see(ink, 0xA8)), "background" to hex(see(ink, 0x1c)),
                "iconSize" to 40, "iconX" to 24, "textX" to 88, "selected" to o("color" to hex(see(onInk, 255)), "background" to hex(see(on, 255)), "border" to hex(menu.selected.border), "borderWidth" to menu.selected.borderWidth), *face))
        val text = json.toString(); return Control(Block(json, "controlCenter", text))
    }

    val fonts: Set<String> = b.fonts

    /** Every file the skin asks for. */
    val files: List<String> get() = otherFiles + (fonts + icons.values + decorations.mapNotNull { it.image } + decorations.flatMap { it.choices } + settingsButton?.choices.orEmpty()).toList() + ownControl?.files.orEmpty() + listOfNotNull(image, forward, back, open, close, settingsButton?.image, *settingsButton?.buttons.orEmpty().map { it.image }.toTypedArray(), apps.overlay?.image, apps.selectedOverlay?.image, apps.dock?.restOverlay?.image, apps.dock?.restSelectedOverlay?.image, picture?.settings) + videos + (scene?.things?.map { it.image } ?: emptyList())

    companion object {
        /** Both the light and the dark skin are read, so a mistake in either is found at once. */
        fun parse(text: String, dark: Boolean = false): Skin {
            val light = read(text, false); if (!light.hasDark) return light
            val all = JSONObject(text); val change = all.getJSONObject("dark"); all.remove("dark"); over(all, change)
            val night = try { read(all.toString(1), true) } catch (e: SkinError) { throw SkinError("In \"dark\": " + e.message!!.replace(Regex("^Line \\d+: "), "")) }
            night.hasDark = true
            return if (dark) night.also { it.otherFiles = light.files } else light.also { it.otherFiles = night.files }
        }

        /** Puts [change] over [base], block by block. A list is replaced as a whole. */
        private fun over(base: JSONObject, change: JSONObject) {
            for (k in change.keys()) { val new = change.get(k); val old = base.opt(k); if (new is JSONObject && old is JSONObject) over(old, new) else base.put(k, new) }
        }

        private fun read(text: String, dark: Boolean): Skin {
            val json = try { JSONObject(text) } catch (e: JSONException) {
                val at = Regex("character (\\d+)").find(e.message ?: "")?.groupValues?.get(1)?.toInt()
                val line = at?.let { n -> "Line ${text.take(n).count { it == '\n' } + 1}: " } ?: ""
                throw SkinError(line + "skin.json is not valid. A comma, quote or bracket is missing or extra there")
            }
            val b = Block(json, "", text)
            return Skin(b, dark).also { b.finish() }
        }
    }
}
