package app.skinnylauncher

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SkinTest {
    @Test fun tapesDoNotRepeatSoon() {
        assertEquals(40_000L, TapeMaker.step(25_000_000)); assertEquals(40_000L, TapeMaker.step(60_000_000)); assertEquals(60_000L, TapeMaker.step(90_000_000)); assertEquals(80_000L, TapeMaker.step(120_000_000))
        assertEquals(7.0, topSpeed(41.0), .0); assertEquals(7.0, topSpeed(31.0), .0); assertTrue(topSpeed(5.0) < 2)
    }

    private val dir = File("src/main/assets/skins")
    private fun text(id: String) = File(dir, "$id/skin.json").readText()
    private val sample = File("src/test/sample.json").readText()
    private fun error(text: String) = try { Skin.parse(text); "no error" } catch (e: SkinError) { e.message!! }

    @Test fun builtInSkinsAreCompleteAndTheirFilesExist() = dir.listFiles()!!.filter { it.isDirectory }.forEach { d ->
        Skin.parse(text(d.name)).files.forEach { assertTrue("${d.name}/$it", File(d, it).exists()) }
    }
    @Test fun backCanHaveASound() {
        val s = Skin.parse(text("village").replace("\"open\": \"open.wav\"", "\"open\": \"open.wav\", \"close\": \"shut.wav\"")); assertEquals("shut.wav", s.close); assertTrue("shut.wav" in s.files)
    }
    @Test fun everySkinHasAControlCenter() {
        for (s in dir.listFiles()!!.filter { it.isDirectory }.map { Skin.parse(text(it.name)) } + Skin.parse(sample) + Skin.parse(arcadeText)) {
            val c = s.control; val sw = if (s.wide) 1920 else 1440; assertTrue(s.name, c.x >= 0 && c.x + c.width <= sw && c.fonts.all { it in s.files })
            // eight buttons and a notice fit on the screen
            val end = if (c.note.y >= 0) c.note.y + c.note.height else c.keys.y + (8 + c.keys.columns - 1) / c.keys.columns * (c.keys.height + c.keys.rowGap) - c.keys.rowGap + c.note.rowGap + c.note.height; assertTrue("${s.name} ends at $end", end <= 1080)
        }
        assertEquals("drop", Skin.parse(text("village")).control.open); assertEquals("slide", Skin.parse(sample).control.open)
    }
    @Test fun controlCenterMistakesAreNamed() {
        assertTrue(error(text("vcr").replace("\"inputs\": \"Input\"", "\"input\": \"Input\"")).contains("no button \"input\""))
        assertTrue(error(text("vcr").replace("\"dim\": 1, \"open\": \"static\"", "\"dim\": 1, \"open\": \"zoom\"")).contains("\"controlCenter.open\" must be one of: slide, drop"))
    }
    @Test fun arrowsInTheControlCenter() {
        fun to(at: Int, side: Int, down: Int, columns: Int = 2, n: Int = 7) = nextKey(at, side, down, columns, n, true, true)
        assertEquals(1, to(0, 1, 0)); assertEquals(1, to(1, 1, 0)); assertEquals(6, to(6, 1, 0)); assertEquals(6, to(5, 0, 1)); assertEquals(7, to(6, 0, 1)); assertEquals(6, to(7, 0, -1)); assertEquals(-1, to(0, 0, -1)); assertEquals(1, to(-1, 0, 1)); assertEquals(3, to(3, 1, 0, 1))
        assertEquals(6, nextKey(6, 0, 1, 2, 7, true, false)); assertEquals(0, nextKey(0, 0, -1, 2, 7, false, false))
    }
    private val loose = File("src/test/os27.json").readText()
    @Test fun looseButtonsKnowTheirPlace() {
        val s = Skin.parse(loose); val c = s.control; assertEquals(11, c.pieces.size); assertEquals(205f, c.pieces["wifi"]!!.width); assertEquals(46.5f, c.pieces["search"]!!.corner); assertEquals(setOf("search", "controller", "launcher", "profile"), c.extra); assertTrue(s.settingsButton!!.control); assertEquals(12, s.choices.size); assertFalse(c.settings!!.glass)
        assertTrue(s.apps.dock!!.clear && s.settingsButton!!.ownColors && c.hasGlass && c.pieces["off"]!!.glass); assertFalse(Skin.parse(text("standard")).control.hasGlass); assertEquals("Profile.png", s.firstChoice); assertTrue("robot.png" in s.files)
        assertTrue(error(loose.replace("\"bluetooth\":     { \"x\": 1646, \"y\": 244 },", "")).contains("no place for \"bluetooth\"")); assertTrue(error(loose.replace("{ \"x\": 1421, \"y\": 356 }", "{ \"x\": 1421 }")).contains("\"controlCenter.pieces.sound.y\" is missing"))
        assertTrue(error(loose.replace("[\"Profile.png\", ", "[")).contains("must be one of them"))
    }
    @Test fun arrowsBetweenLooseButtons() {
        val c = Skin.parse(loose).control; val names = listOf("wifi", "bluetooth", "sleep", "sound", "controller", "accessibility", "inputs", "search", "off", "launcher", "profile", "settings")
        val places = names.mapIndexed { i, n -> val l = c.pieces[n] ?: c.settings!!; i to floatArrayOf(l.x, l.y, l.x + l.width, l.y + l.height) }.toMap()
        fun to(from: String, side: Int, down: Int) = names[nextPiece(names.indexOf(from), side, down, places)]
        assertEquals("off", to("wifi", -1, 0)); assertEquals("wifi", to("off", 1, 0)); assertEquals("bluetooth", to("wifi", 0, 1)); assertEquals("sleep", to("bluetooth", 0, 1)); assertEquals("off", to("sound", 0, -1)); assertEquals("sound", to("off", 0, 1))
        assertEquals("search", to("accessibility", 1, 0)); assertEquals("inputs", to("launcher", 1, 0)); assertEquals("launcher", to("sound", 0, 1)); assertEquals("controller", to("launcher", 0, 1)); assertEquals("profile", to("settings", 1, 0)); assertEquals("settings", to("profile", -1, 0)); assertEquals("settings", to("wifi", 0, -1)); assertEquals("wifi", to("settings", 0, 1)); assertEquals("settings", to("settings", 0, -1)); assertEquals("wifi", to("wifi", 1, 0))
        for (n in names) assertTrue(n, names.any { m -> m != n && listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1).any { (s, d) -> to(m, s, d) == n } })
    }
    @Test fun aMissingButtonLeavesNoHole() {
        val row = mapOf("a" to floatArrayOf(0f, 9f, 5f, 5f), "b" to floatArrayOf(10f, 9f, 5f, 5f), "c" to floatArrayOf(20f, 9f, 5f, 5f), "wide" to floatArrayOf(30f, 9f, 50f, 5f))
        assertEquals(mapOf("a" to 0f, "c" to 10f, "wide" to 30f), closed(row, setOf("a", "c", "wide"))); assertEquals(20f, closed(row, row.keys)["c"])
    }
    @Test fun glassSqueezesTheEdgeOnly() {
        assertEquals(-76f, lens(0f, 56f, 76f)); assertEquals(56f, lens(56f, 56f, 76f)); assertEquals(80f, lens(80f, 56f, 76f))
        for (d in 0 until 56) assertTrue(lens(d + 1f, 56f, 76f) > lens(d.toFloat(), 56f, 76f))   // never folds back over itself
    }
    @Test fun glassDarkensOverBrightPictures() { assertEquals(0x48101010, readable(0x48101010, .2f)); assertEquals(165, readable(0x48101010, 1f) ushr 24); assertEquals(0x101010, readable(0x48101010, 1f) and 0xFFFFFF) }
    @Test fun sleepTimerGoesRound() { assertEquals(15, nextSleep(0, 1)); assertEquals(30, nextSleep(23, 1)); assertEquals(15, nextSleep(23, -1)); assertEquals(0, nextSleep(120, 1)); assertEquals(120, nextSleep(0, -1)); assertEquals(0, nextSleep(15, -1)) }
    private val arcade = File("../examples/Space Arcade"); private val arcadeText = File(arcade, "skin.json").readText()
    @Test fun shippedSkinsNameTheirMakers() { (dir.listFiles()!!.filter { it.isDirectory }.map { text(it.name) } + arcadeText).forEach { assertEquals("hertn", Skin.parse(it).credits["Creator"]) }; assertTrue(Skin.parse(sample).credits.isEmpty()) }
    @Test fun creditsAreWords() = assertTrue(error(arcadeText.replace("\"Creator\": \"hertn\"", "\"Creator\": 5")).contains("\"credits.Creator\" must be text in quotes"))
    @Test fun exampleSkinIsComplete() {
        val s = Skin.parse(arcadeText); s.files.forEach { assertTrue(it, File(arcade, it).exists()) }
        assertEquals(setOf("pixel.ttf", "vcr.ttf"), s.fonts); assertEquals("youtube.png", s.icons["com.google.android.youtube.tv"]); assertEquals("sans", s.menu.font); assertEquals("off", s.animations.open)
        assertEquals(1, s.decorations.count { it.shownIn(true) })
    }
    @Test fun settingsIsReachedTheWayItStands() { assertTrue(Skin.parse(arcadeText).settingsBelow); assertFalse(Skin.parse(text("standard")).settingsBelow); assertFalse(Skin.parse(text("village")).settingsBelow) }
    @Test fun unknownAnimationNamesTheChoices() = assertTrue(error(arcadeText.replace("\"steps\"", "\"wobble\"")).let { it.startsWith("Line 4: \"animations.move\" must be one of") && "bouncy" in it })
    @Test fun iconOutsideTheSkinIsRefused() = assertTrue(error(arcadeText.replace("\"tv.png\"", "\"../tv.png\"")).contains("\"icons.app.iptv\" must be the name of a file"))
    @Test fun decorationIsAPictureOrWords() = assertTrue(error(arcadeText.replace("\"image\": \"ship.png\"", "\"text\": \"x\", \"image\": \"ship.png\"")).contains("not both"))
    @Test fun skinsWithoutTheNewPartsStayAsTheyWere() { val s = Skin.parse(sample); assertEquals("none", s.animations.open); assertEquals("", s.animations.move); assertEquals(0L, s.animations.openMs); assertTrue(s.icons.isEmpty() && s.decorations.isEmpty()) }
    private val lit = sample.replace("\"settingsButton\": {", "\"dark\": { \"background\": { \"color\": \"#222222\", \"image\": \"night.jpg\" }, \"clock\": { \"color\": \"#ff0000\" } },\n  \"settingsButton\": { \"buttons\": [ { \"does\": \"light\", \"image\": \"moon.png\" }, { \"does\": \"settings\" } ],")
    @Test fun darkChangesOnlyWhatItSays() {
        val light = Skin.parse(lit); val dark = Skin.parse(lit, true)
        assertTrue(light.hasDark && !light.isDark && dark.hasDark && dark.isDark && !Skin.parse(sample, true).isDark)
        assertEquals(0xFFFF0000.toInt(), dark.clock!!.color); assertEquals(150f, dark.clock!!.size); assertEquals(-1, light.clock!!.color); assertEquals(.55f, dark.shade)
        for (s in listOf(light, dark)) assertTrue(s.files.containsAll(listOf("wallpaper.jpg", "night.jpg", "moon.png")))
        assertEquals(listOf("light", "settings"), dark.settingsButton!!.buttons.map { it.does })
    }
    @Test fun mistakesInDarkAreFound() { assertEquals("In \"dark\": \"clock.color\" must be a colour like #ffe94a or #ffe94acc", error(lit.replace("#ff0000", "red"))); assertTrue(error(lit.replace("{ \"color\": \"#ff0000\"", "{ \"colr\": 1")).contains("\"clock.colr\" is not something")) }
    @Test fun settingsCannotBeLeftOut() = assertTrue(error(lit.replace(", { \"does\": \"settings\" }", "")).contains("needs one that does \"settings\""))
    @Test fun coloursAreReadLikeOnTheWeb() = assertEquals(0xCCFFFFFF.toInt(), Skin.parse(sample).date!!.color)
    @Test fun wrongColourNamesTheLine() = assertEquals("Line 5: \"date.color\" must be a colour like #ffe94a or #ffe94acc",
        error(sample.replace("#ffffffcc\" },\n  \"apps", "white\" },\n  \"apps")))
    @Test fun typoIsReported() = assertTrue(error(text("vcr").replace("\"rowHeight\": 70, \"size\": 76, \"color\": \"#ffffff\", \"numbers\"", "\"rowHeight\": 70, \"size\": 76, \"color\": \"#ffffff\", \"nubmers\"")).contains("\"apps.nubmers\" is not something"))
    @Test fun missingPartIsReported() = assertTrue(error("{\"name\":\"x\"}").contains("is missing"))
    @Test fun missingWordNamesItsOwnBlock() = assertEquals("Line 4: \"clock.size\" is missing", error(sample.replace("\"size\": 150, ", "")))
    @Test fun sameWordElsewhereIsNotBlamed() = assertTrue(error(sample.replace(Regex("\"selected\": \\{ \"grow\"[^}]*\\},\\s*(\"name\": \\{[^}]*\\})"), "$1,\n\n\"selected\": { \"color\": \"red\" }")).startsWith("Line 9: \"apps.selected.color\""))
    @Test fun chosenPlaceStaysInView() { for (seen in 1..5) for (count in 1..12) for (at in 0 until count) assertTrue(at - firstShown(at, seen, count) in 0 until seen) }
    @Test fun gridEdgesStay() {
        assertEquals(2, gridRow(2, -1, 4, 10)); assertEquals(8, gridRow(8, 1, 4, 10))
        assertEquals(9, gridRow(7, 1, 4, 10)); assertEquals(1, gridRow(5, -1, 4, 10))
        assertEquals(3, gridSide(3, 1, 4, 10)); assertEquals(4, gridSide(4, -1, 4, 10)); assertEquals(0, gridSide(0, -1, 4, 10)); assertEquals(9, gridSide(9, 1, 4, 10)); assertEquals(6, gridSide(5, 1, 4, 10))
    }
    @Test fun sceneIsRead() {
        val scene = Skin.parse(text("village")).scene!!; val santa = scene.things.first { it.image == "santa.png" }
        assertEquals(15, scene.things.size); assertEquals(14, santa.frames); assertEquals(-142f to 30f, santa.at.single())
        assertEquals(3.0, santa.round(0.0, 0), .001); assertEquals(1.0, santa.round(15.0, 0), .001); assertEquals(0, santa.frame(14 / 8.0, 0))
    }
    @Test fun cameraStopsWhereTheSceneEnds() { assertEquals(0f, cameraAt(0, 36f, 180f)); assertEquals(108f, cameraAt(3, 36f, 180f)); assertEquals(180f, cameraAt(5, 36f, 180f)); assertEquals(180f, cameraAt(39, 36f, 180f)) }
    @Test fun typoInASceneNamesItsLine() {
        val bad = text("village").replace("\"speed\": 62", "\"sped\": 62"); val line = bad.lines().indexOfFirst { "sped" in it } + 1
        assertEquals("Line $line: \"background.scene.things.sped\" is not something a skin can set", error(bad))
    }
    @Test fun wrongPlaceInASceneIsReported() = assertTrue(error(text("village").replace("[[-122, 134]]", "[-122, 134]")).contains("\"background.scene.things.at\" must be a list of places"))
    @Test fun teletextHasEightColours() = assertEquals(listOf(0, 7, 1, 2, 5, 6), listOf(teletextColour(20, 20, 30), teletextColour(200, 200, 210), teletextColour(230, 30, 30), teletextColour(250, 150, 10), teletextColour(20, 40, 240), teletextColour(150, 60, 240)))
    @Test fun logoIsCutFromTheWordBesideIt() {
        val w = 320; val px = IntArray(w * 180) { 0xFF101010.toInt() }
        fun fill(x: Int, y: Int, a: Int, b: Int) { for (v in y until y + b) for (u in x until x + a) px[v * w + u] = -1 }
        fill(40, 60, 60, 60); for (k in 0..5) fill(130 + k * 20, 75, 14, 30); fill(300, 10, 4, 4)
        val logo = Logo(px, w, 180); assertEquals(listOf(40, 60, 100, 120), listOf(logo.left, logo.top, logo.right, logo.bottom)); assertEquals(0, logo.ink[12 * w + 302])
        val plain = Logo(IntArray(w * 180) { -1 }, w, 180); assertEquals(listOf(0, 0, w, 180), listOf(plain.left, plain.top, plain.right, plain.bottom))
    }
    @Test fun choicesAreFilesAndHoldTheFirstPicture() {
        fun with(d: String) = sample.trimEnd().removeSuffix("}") + ", \"decorations\": [{ \"image\": \"a.png\", \"x\": 1, \"y\": 1, \"choices\": [$d] }] }"
        val skin = Skin.parse(with("\"a.png\", \"b.png\"")); assertEquals(listOf("a.png", "b.png"), skin.choices); assertTrue("b.png" in skin.files)
        assertTrue(error(with("\"b.png\"")).contains("must be one of them"))
    }
    @Test fun brokenJsonIsReported() = assertTrue(error("{\n\"name\": \"x\"\n\"screen\": 1}").contains("not valid"))
    @Test fun filesOutsideTheSkinAreRefused() = assertTrue(error(sample.replace("wallpaper.jpg", "../../secret")).contains("name of a file"))
}
