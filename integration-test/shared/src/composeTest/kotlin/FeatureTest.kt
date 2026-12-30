package integration

import kotlin.test.Test
import kotlin.test.assertFalse

class FeatureTest {
    @Test
    fun checksFeatureDefault() {
        assertFalse(isFeatureEnabled())
    }
}
