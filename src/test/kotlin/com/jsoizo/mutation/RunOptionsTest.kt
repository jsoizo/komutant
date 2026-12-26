package com.jsoizo.mutation

import org.gradle.api.GradleException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RunOptionsTest {
    private val desktop = MutationTarget("desktop", MutationRuntime.JVM, "desktopTest")
    private val host = MutationTarget("host", MutationRuntime.MACOS_ARM64, "hostTest")

    @Test
    fun readsTheOptionsAndFallsBackToTheBuildScript() {
        assertEquals(
            RunOptions(
                listOf(host), baselineTimeoutSeconds = 1200, fixedMutantTimeoutSeconds = 60, failFast = false, diffBase = "origin/main",
            ),
            options(
                "mutation.targets" to " host ", "mutation.baselineTimeoutSeconds" to "1200",
                "mutation.timeoutSeconds" to "60", "mutation.failFast" to "false", "mutation.diffBase" to "origin/main",
            ),
        )
        assertEquals(
            RunOptions(
                listOf(desktop, host), baselineTimeoutSeconds = 300, fixedMutantTimeoutSeconds = null, failFast = true, diffBase = null,
            ),
            options("sample" to "1"),
        )
    }

    @Test
    fun explainsInvalidOptions() {
        val cases = listOf(
            ("mutation.targets" to "js") to "Invalid value for -Pmutation.targets: js. Available targets: [desktop, host]",
            ("mutation.timeoutSeconds" to "abc") to
                "Invalid value for -Pmutation.timeoutSeconds: abc. Use a positive number of seconds.",
            ("mutation.timeoutSeconds" to "0") to "Invalid value for -Pmutation.timeoutSeconds: 0. Use a positive number of seconds.",
            ("mutation.baselineTimeoutSeconds" to "0") to
                "Invalid value for -Pmutation.baselineTimeoutSeconds: 0. Use a positive number of seconds.",
            ("mutation.baselineTimeoutSeconds" to "-1") to
                "Invalid value for -Pmutation.baselineTimeoutSeconds: -1. Use a positive number of seconds.",
            ("mutation.failFast" to "yes") to "Invalid value for -Pmutation.failFast: yes. Use true or false.",
            ("mutation.target" to "desktop") to "Unknown options: [mutation.target]. " +
                "Available options: [mutation.targets, mutation.baselineTimeoutSeconds, mutation.timeoutSeconds, mutation.failFast, " +
                "mutation.diffBase]",
        )
        for ((option, message) in cases) {
            assertEquals(message, assertFailsWith<GradleException> { options(option) }.message)
        }
    }

    private fun options(vararg properties: Pair<String, String>): RunOptions =
        mapOf(*properties).let {
            runOptions(listOf(desktop, host), it.keys, baselineTimeoutByDefault = 300, failFastByDefault = true, it::get)
        }
}
