package integration

import kotlin.test.Test
import kotlin.test.assertFalse

class LimitsIntegrationTest {
    @Test
    fun checksChildBoundary() {
        assertFalse(isChild(12))
    }
}
