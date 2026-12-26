package app.skinnylauncher

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    @Test fun versionsAreComparedAsNumbers() {
        assertTrue(newer("v1.10", "1.9.2")); assertTrue(newer("0.2", "0.1")); assertTrue(newer("v1.0.1", "1.0"))
        assertFalse(newer("v0.1", "0.1")); assertFalse(newer("1.0", "1.0.0")); assertFalse(newer("v0.9", "1.0")); assertFalse(newer("nonsense", "0.1"))
    }
}
