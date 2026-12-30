package com.jsoizo.komutant

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.useLines

private val classSelector = Regex("[a-z_][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+")

internal fun readTestHits(directory: Path): Map<Int, Set<String>> = try {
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
    val classes = testClassesByHit[id] ?: return null
    val expected = tests.filterKeys { test -> classes.any { test.belongsTo(it) } }
    if (expected == tests || classes.any { owner -> expected.keys.none { !it.skipped && it.belongsTo(owner) } }) return null
    return SelectedTests(classes, expected)
}

private fun TestCase.belongsTo(owner: String): Boolean =
    className == owner || className.startsWith("$owner.") || className.startsWith("$owner$")

internal fun SelectedTests.fallbackReason(run: TestExecution, id: Int, failFast: Boolean): String? = when (run) {
    is TestExecution.Timeout -> "selected test run timed out"
    is TestExecution.Error -> run.reason.describe()
    is TestExecution.Passed -> when {
        id !in run.hits -> "selected tests did not reach the mutant"
        run.tests != expected -> "test inventory differs from the selection"
        else -> null
    }
    is TestExecution.Failed -> when {
        id !in run.hits -> "selected tests did not reach the mutant"
        run.cause is KillCause.TestTaskFailure -> "selected test task failed without a test failure"
        !failFast && run.tests != expected -> "test inventory differs from the selection"
        failFast && run.tests.any { (test, count) -> count > expected.getOrDefault(test, 0) } ->
            "test inventory differs from the selection"
        else -> null
    }
}
