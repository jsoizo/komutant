package sample

import kotlin.test.Test
import kotlin.test.assertTrue

class MessageTest {
    @Test
    fun shortTextFits() {
        assertTrue(fitsInNotification("Your order has shipped."))
    }
}
