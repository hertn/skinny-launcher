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

    fun flag(key: String): Boolean = when (val v = raw(key)) { null -> false; is Boolean -> v; else -> fail(key, "must be true or false") }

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
    val restOverlay = b.block("restOverlay", ::Overlay); val restSelectedOverlay = b.block("restSelectedOverlay", ::Overlay)
}

/** What the chosen app has to show, as a big picture behind everything with its name and a few words. */
class Shelf(b: Block) { val title = b.needed("title", ::Words); val about = b.block("about", ::Words); val width = b.num("width", 1100f, 100f); val posters = b.block("posters", ::Posters) }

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
    /** More buttons in a row, the first one at x. Empty: only Settings. */
    val buttons = b.blocks("buttons") { Extra(it, color) }; val gap = b.num("gap", size * .3f, 0f)
    var nameSize = 0f; var nameColor = 0
    init {
        b.block("names") { n -> nameSize = n.num("size", null, 8f, 200f); nameColor = n.color("color", 0xFFFFFFFF.toInt()) }
        if (buttons.isNotEmpty() && buttons.none { it.does == "settings" }) throw SkinError("\"settingsButton.buttons\" needs one that does \"settings\"")
    }
}

/** One button of the row and what it does. */
class Extra(b: Block, plain: Int) { val does = b.str("does", null, "inputs", "store", "skins", "light", "settings"); val image = b.file("image"); val color = b.color("color", plain) }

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
    val moves = wave > 0 || blink > 0 || frames > 1
    fun shownIn(settings: Boolean) = on == "both" || (on == "settings") == settings
    init { if ((image == null) == text.isEmpty()) throw SkinError("each of the \"decorations\" needs an \"image\" or a \"text\", and not both") }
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
    val pixels = b.num("pixels", 0f, 0f, 20f).toInt(); val spread = b.flag("spread")
    val overlay = b.block("overlay", ::Overlay); val selectedOverlay = b.block("selectedOverlay", ::Overlay)
    /** How many times as wide as high a tile is. TV banners are 16:9; another shape cuts a little off them. */
    val shape = b.num("shape", 16 / 9f, .5f, 3f)
    val dock = b.block("dock", ::Dock)
    val font = b.font(); var nameFont: String? = null
    var nameSize = 0f; var nameColor = 0
    init { b.block("name") { n -> nameColor = n.color("color", 0xFFFFFFFF.toInt()); nameSize = n.num("size", 34f, 8f, 200f); if (n.str("show", "selected", "selected", "never") == "never") nameSize = 0f; nameFont = n.font() } }
}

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
    val choices get() = decorations.firstOrNull { it.choices.isNotEmpty() }?.choices.orEmpty()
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
    var scanlines = 0f; var static = 0; var fringe = 0f; var round = 0f; var squiggle = false; var glass = false; var smooth = false
    var forward: String? = null; var back: String? = null; var open: String? = null

    init {
        b.needed("background") { g ->
            image = g.file("image"); backColor = g.color("color", 0xFF000000.toInt()); shade = g.num("shade", 0f, 0f, 1f); shadeLeft = g.num("shadeLeft", 0f, 0f, 1f)
            scene = g.block("scene", ::Scene); videos = g.files("videos"); g.str("onMove", "wind", "wind")
        }
        b.block("effects") { e ->
            scanlines = e.num("scanlines", 0f, 0f, 10f); static = e.num("static", 0f, 0f, 16f).toInt(); fringe = e.num("fringe", 0f, 0f, 10f)
            round = e.num("roundScreen", 0f, 0f, 200f); squiggle = e.flag("squiggle"); glass = e.flag("glass"); smooth = e.flag("smooth")
        }
        if (apps.dock != null && (apps.layout != "grid" || apps.dock.open >= apps.y)) throw SkinError("\"apps.dock\" needs the grid layout, and its \"open\" has to be higher up than the \"y\" of the apps")
        b.block("sounds") { s -> forward = s.file("forward"); back = s.file("back"); open = s.file("open") }
    }

    val fonts: Set<String> = b.fonts

    /** Every file the skin asks for. */
    val files: List<String> get() = otherFiles + (fonts + icons.values + decorations.mapNotNull { it.image } + decorations.flatMap { it.choices }).toList() + listOfNotNull(image, forward, back, open, settingsButton?.image, *settingsButton?.buttons.orEmpty().map { it.image }.toTypedArray(), apps.overlay?.image, apps.selectedOverlay?.image, apps.dock?.restOverlay?.image, apps.dock?.restSelectedOverlay?.image, picture?.settings) + videos + (scene?.things?.map { it.image } ?: emptyList())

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
