package sample.limits

import org.testng.Assert.assertFalse
import org.testng.Assert.assertTrue
import org.testng.annotations.DataProvider
import org.testng.annotations.Test

class LimitsTest {
    @DataProvider
    fun overweightBags(): Array<Array<Any>> = arrayOf(arrayOf(10), arrayOf(11))

    @Test(dataProvider = "overweightBags")
    fun rejectsOverweightCarryOn(weight: Int) {
        assertFalse(canCarryOn(weight))
    }

    @Test
    fun allowsQuickTransfer() {
        assertTrue(isQuickTransfer(15))
    }
}
