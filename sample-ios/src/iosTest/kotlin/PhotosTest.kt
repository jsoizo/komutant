package sample

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotosTest {
    @Test
    fun recognizesPhotosByExtension() {
        assertTrue(isPhoto("/photos/cat.heic"))
        assertFalse(isPhoto("/photos/cat.txt"))
    }

    @Test
    fun smallAlbumFits() {
        assertTrue(fitsInAlbum(3))
    }
}
