package sample.limits

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
