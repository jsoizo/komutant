package sample

import kotlin.test.Test
import kotlin.test.assertTrue

class FreezingTest {
    @Test
    fun waterFreezesBelowZero() {
        assertTrue(isFreezing(-1))
    }
}
