package app.skinnylauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class ShowsTest {
    private val wide = 16 / 9f; private val tall = 2 / 3f
    private fun kept(vararg shapes: Float) = Shows.onlyPosters(shapes.toList()) { it }

    @Test fun aMixKeepsThePosters() = assertEquals(listOf(tall, tall), kept(wide, wide, tall, wide, tall))
    @Test fun wideOnlyStays() = assertEquals(listOf(wide, wide), kept(wide, wide))
    @Test fun oneOddPosterChangesNothing() = assertEquals(5, kept(wide, wide, wide, wide, tall).size)
    @Test fun nothingStaysNothing() = assertEquals(0, kept().size)
}
