package integration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LimitsTest {
    @Test
    fun checksBoundary() {
        val scenario = System.getProperty("integration.scenario")
        val value =
            when (scenario) {
                "failing-baseline" -> 9
                "post-test-failure" -> 11
                else -> 10
            }
        if (scenario.startsWith("fail-fast")) Thread.sleep(2_000)
        if (scenario == "post-test-failure") fits(10)
        val fitsLimit = fitsThroughHelper(value)
        if (scenario == "timeout" && fitsLimit) Thread.sleep(60_000)
        while (scenario == "endless-output" && fitsLimit) println("retrying")
        if (scenario == "test-process-crash" && fitsLimit) Runtime.getRuntime().halt(1)
        assertFalse(fitsLimit)
    }

    @Test
    fun checksBoundaryAgain() {
        if (!System.getProperty("integration.scenario").startsWith("fail-fast")) return
        // Gradle needs a moment to stop the tests after the first failure
        Thread.sleep(2_000)
        assertFalse(fits(10))
    }

    @Test
    fun coversChildAge() {
        val scenario = System.getProperty("integration.scenario")
        if (scenario == "timeout") {
            assertFalse(isChild(12))
        } else {
            assertTrue(isChild(7))
            if (scenario == "select-relevant-tests" || scenario == "post-test-failure") isChild(12)
        }
    }

    @Test
    fun seesBuildConfiguration() {
        assertEquals("project value", System.getProperty("integration.projectValue"))
        assertEquals("system value", System.getProperty("integration.systemValue"))
        assertEquals("environment value", System.getenv("MUTATION_FIXTURE_VALUE"))
    }
}

// Adds an owner without tests (LimitsTestKt), which test selection has to ignore
private fun fitsThroughHelper(value: Int): Boolean = fits(value)
