package com.jsoizo.komutant.result

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.useLines

private val classSelector = Regex("[a-z_][A-Za-z0-9_$*]*(\\.[A-Za-z_$][A-Za-z0-9_$*]*)+")

internal fun readTestHits(directory: Path): Map<Int, Set<String>> =
    try {
        if (Files.exists(directory.resolve("incomplete")) || !Files.isDirectory(directory)) {
            emptyMap()
        } else {
            val owners = mutableMapOf<Int, MutableSet<String>>()
            val unattributed = mutableSetOf<Int>()
            Files.newDirectoryStream(directory, "*.log").use { journals ->
                for (journal in journals) {
                    journal.useLines { lines ->
                        for (line in lines) {
                            val fields = line.split('\t', limit = 3)
                            val id = fields.first().toIntOrNull()?.takeIf { it > 0 }
                            if (id == null || fields.getOrNull(2) != "") throw IOException("Invalid test hit record")
                            val owner = fields[1]
                            if (classSelector.matches(owner)) owners.getOrPut(id, ::mutableSetOf).add(owner)
                            else unattributed.add(id)
                        }
                    }
                }
            }
            owners - unattributed
        }
    } catch (_: IOException) {
        emptyMap()
    }

internal data class SelectedTests(val classes: Set<String>, val expected: Map<TestCase, Int>)

internal fun BaselineResult.Passed.selectTests(id: Int): SelectedTests? {
    val classes =
        testClassesByHit[id].orEmpty().filter { owner -> tests.keys.any { !it.skipped && it.belongsTo(owner) } }.toSet()
    if (classes.isEmpty()) return null
    val expected = tests.filterKeys { test -> classes.any { test.belongsTo(it) } }
    if (expected == tests) return null
    return SelectedTests(classes, expected)
}

/**
 * A baseline test belongs to an owner when its class name, with nested classes separated by `.`, is the owner pattern
 * or ends with `.` followed by it. Kotlin/JS, Kotlin/Wasm and Kotlin/Native prefix the class name with the test task
 * name, and the JVM separates nested classes with `$`.
 */
internal fun TestCase.belongsTo(pattern: String): Boolean =
    className
        .replace('$', '.')
        .matches(
            Regex("(?:.*\\.)?" + pattern.split('*').joinToString(".*", transform = Regex::escape) + "$"),
        )

internal fun SelectedTests.fallbackReason(run: TestExecution, id: Int, failFast: Boolean): String? =
    when (run) {
        is TestExecution.Timeout ->
            if (id in run.hits) null else "selected test run timed out before reaching the mutant"
        is TestExecution.Error -> run.reason.describe()
        is TestExecution.Passed -> "selected tests passed"
        is TestExecution.Failed ->
            when {
                id !in run.hits -> "selected tests did not reach the mutant"
                run.cause is KillCause.TestTaskFailure -> "selected test task failed without a test failure"
                !failFast && run.tests != expected -> "test inventory differs from the selection"
                failFast && !includesStoppedRun(run.tests) -> "test inventory differs from the selection"
                else -> null
            }
    }

/** Gradle records a JVM test that `failFast` stopped as skipped, and omits the tests that had not started. */
private fun SelectedTests.includesStoppedRun(tests: Map<TestCase, Int>): Boolean = tests.all { (test, count) ->
    val executed = test.copy(skipped = false)
    if (test.skipped) {
        count + tests.getOrDefault(executed, 0) <= expected.getOrDefault(test, 0) + expected.getOrDefault(executed, 0)
    } else {
        count <= expected.getOrDefault(test, 0)
    }
}
