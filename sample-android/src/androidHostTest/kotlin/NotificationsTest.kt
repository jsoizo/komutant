package sample

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationsTest {
    @Test
    fun channelsAreRequiredSinceAndroid8() {
        assertFalse(needsChannel(25))
        assertTrue(needsChannel(26))
    }

    @Test
    fun shortTextFits() {
        assertTrue(fitsInNotification("Your order has shipped."))
    }
}
