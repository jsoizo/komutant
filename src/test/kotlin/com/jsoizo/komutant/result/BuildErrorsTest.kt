package com.jsoizo.komutant.result

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class BuildErrorsTest {
    @TempDir lateinit var directory: File

    @Test
    fun keepsTheFirstLineOfTheFirstFiveCompilerErrors() {
        val log =
            """
            > Task :compileKotlinJvm FAILED
            e: file:///sample/Broken.kt:1:16 Return type mismatch: expected 'Int', actual 'String'.
            e: file:///sample/Broken.kt:5:9 None of the following candidates is applicable:

            fun over(x: Int, y: Int): Int:
              Argument type mismatch: actual type is 'Double', but 'Int' was expected.
            e: file:///sample/Broken.kt:6:14 Null cannot be a value of a non-null type 'Int'.
            e: file:///sample/Broken.kt:7:10 Unresolved reference 'gone1'.
            e: file:///sample/Broken.kt:8:9 Unresolved reference 'gone2'.
            e: file:///sample/Broken.kt:9:9 Unresolved reference 'gone3'.

            FAILURE: Build failed with an exception.

            * What went wrong:
            Execution failed for task ':compileKotlinJvm' (registered in build file 'build.gradle.kts').
            > A failure occurred while executing org.jetbrains.kotlin.compilerRunner.btapi.BuildToolsApiCompilationWork

            * Try:
            > Run with --stacktrace option to get the stack trace.
        """

        assertEquals(
            listOf(
                "e: file:///sample/Broken.kt:1:16 Return type mismatch: expected 'Int', actual 'String'.",
                "e: file:///sample/Broken.kt:5:9 None of the following candidates is applicable:",
                "e: file:///sample/Broken.kt:6:14 Null cannot be a value of a non-null type 'Int'.",
                "e: file:///sample/Broken.kt:7:10 Unresolved reference 'gone1'.",
                "e: file:///sample/Broken.kt:8:9 Unresolved reference 'gone2'.",
            ),
            errorsIn(log),
        )
    }

    @Test
    fun keepsTheFirstGradleFailureIfThereAreNoCompilerErrors() {
        val log =
            """
            FAILURE: Build completed with 2 failures.

            1: Task failed with an exception.
            -----------
            * What went wrong:
            Execution failed for task ':gen' (registered in build file 'build.gradle.kts').
            > Schema file is missing
              Run ./fetch first

            * Try:
            > Run with --stacktrace option to get the stack trace.
            ==============================================================================

            2: Task failed with an exception.
            -----------
            * What went wrong:
            Execution failed for task ':gen2' (registered in build file 'build.gradle.kts').
            > Second problem

            * Try:
            > Run with --stacktrace option to get the stack trace.
        """

        assertEquals(
            listOf(
                "Execution failed for task ':gen' (registered in build file 'build.gradle.kts').",
                "> Schema file is missing",
                "  Run ./fetch first",
            ),
            errorsIn(log),
        )
    }

    private fun errorsIn(log: String): List<String> =
        buildErrors(directory.resolve("build.log").apply { writeText(log.trimIndent()) })
}
