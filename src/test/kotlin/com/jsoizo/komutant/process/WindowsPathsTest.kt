package com.jsoizo.komutant.process

import java.io.IOException
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class WindowsPathsTest {
    private val path = """C:\Users\日本語\.gradle"""

    @Test
    fun rejectsPathsOutsideTheSystemCodePage() {
        val error =
            assertFailsWith<IOException> {
                WindowsTestJob.requireEncodable(path, Charset.forName("windows-1252"), "Set TEMP.")
            }

        assertContains(error.message.orEmpty(), path)
        assertContains(error.message.orEmpty(), "Set TEMP.")
    }

    @Test
    fun acceptsPathsInTheSystemCodePage() {
        WindowsTestJob.requireEncodable(path, Charset.forName("windows-31j"), "")
    }
}
