package integration.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.fail

class RequestsIntegrationTest {
    @Test
    fun checksDurationBoundary() {
        assertFalse(isFast(200))
    }

    @Test
    fun needsAnotherServer() {
        fail("The filter of the integrationTest task excludes this test")
    }
}
