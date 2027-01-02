package com.jsoizo.komutant.execution

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration

internal sealed interface GradleRun {
    data class Completed(val exitCode: Int, val hits: Set<Int>) : GradleRun

    data class TimedOut(val seconds: Int, val hits: Set<Int>) : GradleRun
}

internal fun awaitGradleTimeout(
    deadline: GradleDeadline,
    hits: Path?,
    onTimeout: () -> Unit,
    isFinished: (Duration) -> Boolean,
): GradleRun.TimedOut? {
    val seconds = deadline.awaitTimeoutSeconds(isFinished) ?: return null
    try {
        return GradleRun.TimedOut(seconds, readHitIds(hits))
    } finally {
        onTimeout()
    }
}

internal fun <T> cancelOnInterruption(cancelBuild: () -> Unit, awaitBuild: () -> T): T =
    try {
        awaitBuild()
    } catch (interrupted: InterruptedException) {
        try {
            cancelBuild()
        } catch (error: Exception) {
            interrupted.addSuppressed(error)
        }
        throw interrupted
    }

/** [hits] is null for a build that runs no tests. */
internal fun readHitIds(hits: Path?): Set<Int> =
    if (hits == null) emptySet()
    else
        Files.newDirectoryStream(hits).use { paths ->
            paths
                .map { path ->
                    val name = path.fileName.toString()
                    name.toIntOrNull() ?: throw IOException("Unexpected file in the hits directory: $name")
                }
                .toSet()
        }
