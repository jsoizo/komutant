package sample.limits

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class LimitsTest {
    @ParameterizedTest
    @ValueSource(ints = [10, 11])
    fun rejectsOverweightCarryOn(weight: Int) {
        assertFalse(canCarryOn(weight))
    }
}

class TransferTest {
    @Test
    fun allowsQuickTransfer() {
        assertTrue(isQuickTransfer(15))
    }
}
