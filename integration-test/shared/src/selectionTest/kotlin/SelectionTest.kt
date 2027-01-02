package integration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SelectionTest {
    @Test
    fun seesTheScenario() {
        assertEquals("select-relevant-tests", System.getProperty("integration.scenario"))
    }

    @Test
    fun checksAValueAboveTheBoundary() {
        assertFalse(fits(11))
    }
}
