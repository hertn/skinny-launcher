package app.skinnylauncher

import org.junit.Assert.*
import org.junit.Test

class ShowsTest {
    private val wide = 16 / 9f; private val tall = 2 / 3f
    private fun kept(vararg shapes: Float) = Shows.onlyPosters(shapes.toList()) { it }

    @Test fun aMixKeepsThePosters() = assertEquals(listOf(tall, tall), kept(wide, wide, tall, wide, tall))
    @Test fun wideOnlyStays() = assertEquals(listOf(wide, wide), kept(wide, wide))
    @Test fun oneOddPosterChangesNothing() = assertEquals(5, kept(wide, wide, wide, wide, tall).size)
    private fun show(row: String, name: String, shape: Float) = 1 to Show("app", row, name, "", "p", "l", shape)
    private val mix = listOf(show("Library", "a", tall), show("Next Up", "b", wide), show("Library", "c", tall))
    @Test fun thePickedRowShowsAlone() = assertEquals(listOf("b"), Shows.chosen(mix, "Next Up").map { it.title })
    @Test fun withoutAPickEverythingShows() = assertEquals(listOf("a", "c"), Shows.chosen(mix, null).map { it.title })
    @Test fun aRowThatIsGoneShowsEverything() = assertEquals(listOf("a", "c"), Shows.chosen(mix, "Gone").map { it.title })
    @Test fun nothingStaysNothing() = assertEquals(0, kept().size)
    @Test fun wideTwinOfAPoster() {
        val s = Show("app", "row", "Film", "", "poster", "link", 2 / 3f, "wide", "logo"); val f = s.full!!
        assertEquals("wide", f.picture); assertEquals("link", f.link); assertEquals("logo", f.lettering!!.picture); assertTrue(f.isFull); assertFalse(s.isFull); assertSame(f, s.full)
        assertNull(show("row", "x", 2 / 3f).second.full); assertNull(Show("app", "row", "Film", "", "art", "link", 16 / 9f, "wide", "logo").full)   // art made for the screen stays
    }

    @Test fun filmNumberInAnAddOnsOwnId() {
        val link = "intent:///detail/series/ukxmastt0096657#Intent;scheme=stremio;end"
        assertEquals("tt0096657", Shows.film(link, "")); assertEquals("tt0096657", Shows.film("stremio:///detail/movie/own1", "https://x/poster/tt0096657/img"))
        assertNull(Shows.film("stremio:///detail/channel/yt_abc", "https://x/a.jpg")); assertNull(Shows.film("intent://tt0096657#Intent;scheme=other;end", "tt0096657"))
    }

    @Test fun discoverShowsWhatIsOut() {
        fun m(id: String, day: String) = """{"id":"$id","name":"n$id","released":${if (day.isEmpty()) "null" else "\"${day}T00:00:00.000Z\""}}"""
        val json = """{"metas":[${m("tt1", "1990-11-16")},${m("tt2", "2027-05-01")},${m("tt3", "2026-11-01")},${m("x4", "2026-11-01")},${m("tt5", "")}]}"""; val now = 1798329600000L   // 27 December 2026
        assertEquals(listOf("ntt1", "ntt3"), Shows.catalog("a.stremio", "Popular films", "movie", json, now).map { it.second.title })
        val new = Shows.catalog("a.stremio", "New films", "movie", json, now).single().second
        assertEquals("stremio:///detail/movie/tt3", new.link); assertTrue(new.full!!.picture.endsWith("background/medium/tt3/img")); assertEquals(0, Shows.discoverRows("app.iptv").size)
    }
}
