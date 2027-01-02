package com.jsoizo.komutant.configuration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.gradle.api.GradleException

class CompilerSelectionTest {
    @Test
    fun selectsPublishedCompilerByMinorVersion() {
        assertEquals("com.jsoizo:komutant-compiler-2.3", compilerCoordinates("2.3.21").substringBeforeLast(':'))
        assertEquals("com.jsoizo:komutant-compiler-2.4", compilerCoordinates("2.4.10").substringBeforeLast(':'))
        assertEquals("com.jsoizo:komutant-compiler-2.4", compilerCoordinates("2.4.21").substringBeforeLast(':'))
        assertEquals("com.jsoizo:komutant-compiler-2.5", compilerCoordinates("2.5.0").substringBeforeLast(':'))
    }

    @Test
    fun rejectsUnknownAndPrereleaseCompilers() {
        for (version in
            listOf("2.2.21", "3.0.0", "2.5.0-RC", "2.3", "02.05.0", "999999999999.0.0", "2.999999999999.0")) {
            assertFailsWith<GradleException>(version) { compilerCoordinates(version) }
        }
    }

    @Test
    fun supportsWebTargetsFromKotlin25() {
        val supported =
            listOf(
                KotlinMinorVersion(2, 5),
                KotlinMinorVersion(2, 6),
                KotlinMinorVersion(2, 10),
                KotlinMinorVersion(3, 0),
            )
        val unsupported = listOf(KotlinMinorVersion(2, 3), KotlinMinorVersion(2, 4), KotlinMinorVersion(1, 9))

        assertEquals(supported, (unsupported + supported).filter { it.supportsWeb })
    }
}
