package app.skinnylauncher

import org.junit.Assert.assertEquals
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
}
