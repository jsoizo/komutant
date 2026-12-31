package integration.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RequestsIntegrationTest {
    @Test
    fun checksDaysBoundary() {
        assertEquals("integration", javaClass.getResource("/suite.txt")?.readText())
        assertFalse(isRecent(7))
    }

    @Test
    fun coversSize() {
        assertFalse(isSmall(1000))
    }
}
