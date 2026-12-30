package sample

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoundariesTest {
    @Test
    fun freezingStartsBelowZero() {
        assertFalse(isFreezing(0))
    }

    @Test
    fun lowStockNeedsRestock() {
        assertTrue(needsRestock(2))
    }

    @Test
    fun stopsAfterThirdAttempt() {
        assertFalse(canRetry(3))
    }

    @Test
    fun zeroDoesNotWait() {
        waitForNonNegative(0)
    }
}
