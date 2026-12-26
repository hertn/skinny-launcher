package app.skinnylauncher

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    @Test fun onlySkinsWithAHigherVersionAreUpdated() {
        val list = org.json.JSONArray("""[{"repo":"Ann/One","path":"","version":"1.10"},{"repo":"ann/two","path":"My Skin","version":"1.0"},{"repo":"ann/old","path":""},{"repo":"ann/first","path":"","version":"1.0"}]""")
        val here = mapOf("my/One" to ("ann/one" to "1.9"), "my/Two" to ("ann/two/my skin" to "1.0"), "my/Old" to ("ann/old" to "1.0"), "my/First" to ("ann/first" to ""), "my/Gone" to ("bob/gone" to "1.0"))
        assertEquals(setOf("my/One", "my/First"), newerSkins(list, here).keys)
    }
    @Test fun versionsAreComparedAsNumbers() {
        assertTrue(newer("v1.10", "1.9.2")); assertTrue(newer("0.2", "0.1")); assertTrue(newer("v1.0.1", "1.0"))
        assertFalse(newer("v0.1", "0.1")); assertFalse(newer("1.0", "1.0.0")); assertFalse(newer("v0.9", "1.0")); assertFalse(newer("nonsense", "0.1"))
    }
}
