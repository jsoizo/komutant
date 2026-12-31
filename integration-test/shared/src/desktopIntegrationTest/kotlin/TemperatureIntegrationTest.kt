package integration

import kotlin.test.Test
import kotlin.test.assertFalse

class TemperatureIntegrationTest {
    @Test
    fun checksCoolBoundary() {
        assertFalse(isCool(15))
    }
}
