package sample

import kotlin.test.Test
import kotlin.test.assertEquals

private fun answer(): Int = js("42")

private fun forget() {
    js("undefined")
}

class JsInteropTest {
    @Test
    fun callsJavaScript() {
        forget()
        assertEquals(42, answer())
    }
}
