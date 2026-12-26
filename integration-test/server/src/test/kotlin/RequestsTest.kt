package integration.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RequestsTest {
    @Test
    fun checksSizeBoundary() {
        assertFalse(isSmall(1000))
    }

    @Test
    fun coversDuration() {
        assertTrue(isFast(50))
    }
}
