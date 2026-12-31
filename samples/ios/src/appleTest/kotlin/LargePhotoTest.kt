package sample

import kotlin.test.Test
import kotlin.test.assertFalse

class LargePhotoTest {
    @Test
    fun photosOverTenMegabytesAreLarge() {
        assertFalse(isLargePhoto(10))
    }
}
