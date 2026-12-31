package integration

import kotlin.test.Test
import kotlin.test.assertEquals

class SelectionTest {
    @Test
    fun seesTheScenario() {
        assertEquals("select-relevant-tests", System.getProperty("integration.scenario"))
    }
}
