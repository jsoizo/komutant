package com.jsoizo.mutation

import java.io.File

private const val MAX_COMPILER_ERRORS = 5
private const val MAX_FAILURE_LINES = 20
private const val FAILURE_HEADER = "* What went wrong:"

/** Returns the first compiler errors in [log], or Gradle's description of the first failure if there are none. */
internal fun buildErrors(log: File): List<String> =
    log.useLines { lines -> lines.filter { it.startsWith("e: ") }.take(MAX_COMPILER_ERRORS).toList() }
        .ifEmpty { log.useLines { firstFailure(it) } }

private fun firstFailure(lines: Sequence<String>): List<String> =
    lines.dropWhile { it != FAILURE_HEADER }
        .drop(1)
        .takeWhile { !it.startsWith("* ") }
        .take(MAX_FAILURE_LINES)
        .toList()
        .dropLastWhile { it.isBlank() }
