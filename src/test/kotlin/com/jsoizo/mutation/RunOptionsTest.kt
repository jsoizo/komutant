package com.jsoizo.mutation

import org.gradle.api.GradleException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunOptionsTest {
    private val desktop = MutationTarget("desktop", MutationPlatform.JVM, "desktopTest")
    private val host = MutationTarget("host", MutationPlatform.MACOS_ARM64, "hostTest")

    @Test
    fun readsTheOptionsAndFallsBackToTheBuildScript() {
        assertEquals(
            RunOptions(
                listOf(host), skippedPlatforms = emptySet(), baselineTimeoutSeconds = 1200,
                fixedMutantTimeoutSeconds = 60, failFast = false, diffBase = "origin/main",
            ),
            options(
                "mutation.targets" to " host ", "mutation.baselineTimeoutSeconds" to "1200",
                "mutation.timeoutSeconds" to "60", "mutation.failFast" to "false", "mutation.diffBase" to "origin/main",
            ),
        )
        assertEquals(
            RunOptions(
                listOf(desktop, host), skippedPlatforms = emptySet(), baselineTimeoutSeconds = 300,
                fixedMutantTimeoutSeconds = null, failFast = true, diffBase = null,
            ),
            options("sample" to "1"),
        )
    }

    @Test
    fun selectsCustomNamedTargetsByPlatform() {
        assertEquals(listOf(desktop), options(platforms = { setOf(MutationPlatform.JVM) }).targets)
        assertEquals(listOf(host), options(platforms = { setOf(MutationPlatform.MACOS_ARM64) }).targets)

        val both = setOf(MutationPlatform.MACOS_ARM64, MutationPlatform.JVM)
        assertEquals(listOf(desktop, host), options(platforms = { both }).targets)
        val partial = options(platforms = { both }, available = listOf(desktop))
        assertEquals(listOf(desktop), partial.targets)
        assertEquals(setOf(MutationPlatform.MACOS_ARM64), partial.skippedPlatforms)
    }

    @Test
    fun targetNamesSkipThePlatformProviderForEitherPropertySource() {
        val property = "mutation.targets" to "host"
        val missingPlatforms = { error("No platform value") }

        for (commandLineNames in listOf(setOf(property.first), emptySet())) {
            val result = options(property, platforms = missingPlatforms, commandLineNames = commandLineNames)
            assertEquals(listOf(host), result.targets)
            assertEquals(emptySet(), result.skippedPlatforms)
        }
    }

    @Test
    fun explainsWhenNoRunnableTargetsMatchThePlatforms() {
        val mac = setOf(MutationPlatform.MACOS_ARM64)
        for ((available, description) in listOf(listOf(desktop) to "[desktop (JVM)]", emptyList<MutationTarget>() to "[]")) {
            val error = assertFailsWith<GradleException> { options(platforms = { mac }, available = available) }
            assertEquals(
                "No runnable mutation targets match mutation.platforms [MACOS_ARM64]. Available targets: $description.",
                error.message,
            )
        }
    }

    @Test
    fun explainsWhyTheRequestedAndroidTargetIsMissing() {
        val hint = "Add host tests."
        val attempts = listOf(
            { options(available = emptyList(), missingAndroidHint = hint) },
            { options("mutation.targets" to "android", missingAndroidHint = hint) },
            { options(platforms = { setOf(MutationPlatform.ANDROID) }, missingAndroidHint = hint) },
        )
        for (attempt in attempts) {
            val message = assertFailsWith<GradleException> { attempt() }.message.orEmpty()
            assertTrue(message.endsWith(". $hint"), message)
        }
        val typo = assertFailsWith<GradleException> { options("mutation.targets" to "desktpo", missingAndroidHint = hint) }
        assertFalse(hint in typo.message.orEmpty(), typo.message)
    }

    @Test
    fun explainsInvalidOptions() {
        val cases = listOf(
            ("mutation.targets" to "js") to "Invalid value for -Pmutation.targets: js. Available targets: [desktop, host].",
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

    private fun options(
        vararg properties: Pair<String, String>,
        platforms: () -> Set<MutationPlatform> = { emptySet() },
        available: List<MutationTarget> = listOf(desktop, host),
        missingAndroidHint: String? = null,
        commandLineNames: Set<String> = properties.map { it.first }.toSet(),
    ): RunOptions = runOptions(
        available, missingAndroidHint, platforms, commandLineNames, baselineTimeoutByDefault = 300, failFastByDefault = true,
        mapOf(*properties)::get,
    )
}
