package integration

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TicketsTest {
    @Test
    fun adultsNeedATicket() {
        assertFalse(needsTicket(17))
        assertTrue(needsTicket(18))
    }
}
