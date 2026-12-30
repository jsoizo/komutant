package com.jsoizo.komutant

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class TestSelectionTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun truncatedClassNamesDoNotBecomeSelectors() {
        directory.resolve("fork-1.log").writeText("1\tsample.Example\t\n2\tsample.A")

        assertEquals(emptyMap(), readTestHits(directory))
    }
}
