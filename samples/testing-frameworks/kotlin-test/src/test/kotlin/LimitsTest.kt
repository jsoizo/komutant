package sample.limits

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LimitsTest {
    @Test
    fun rejectsOverweightCarryOn() {
        assertFalse(canCarryOn(10))
    }

    @Test
    fun allowsQuickTransfer() {
        assertTrue(isQuickTransfer(15))
    }
}
