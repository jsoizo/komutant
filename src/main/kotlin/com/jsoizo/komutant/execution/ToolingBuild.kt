package com.jsoizo.komutant.execution

import com.jsoizo.komutant.process.mutationEnvironmentKeys
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import org.gradle.tooling.BuildCancelledException
import org.gradle.tooling.BuildException
import org.gradle.tooling.GradleConnectionException
import org.gradle.tooling.GradleConnector
import org.gradle.tooling.ResultHandler

internal fun runToolingBuild(
    command: GradleCommand.Tooling,
    arguments: List<String>,
    log: File,
    daemonPid: Path,
    hits: Path?,
    deadline: GradleDeadline,
    stopTests: () -> Unit,
): GradleRun =
    log.outputStream().use { output ->
        val connection =
            try {
                GradleConnector.newConnector()
                    .useInstallation(command.gradleHome)
                    .useGradleUserHomeDir(command.userHome)
                    .forProjectDirectory(command.rootDir)
                    .connect()
            } catch (error: GradleConnectionException) {
                throw connectionFailure(error, output)
            }
        val cancellation = GradleConnector.newCancellationTokenSource()
        val finished = CompletableFuture<GradleConnectionException?>()

        fun cancelBuild() {
            try {
                cancellation.cancel()
                val stopped =
                    try {
                        val failure = finished.get(CANCELLATION_GRACE_SECONDS, TimeUnit.SECONDS)
                        failure == null || failure is BuildCancelledException || failure is BuildException
                    } catch (_: TimeoutException) {
                        false
                    }
                // A cancelled build can take minutes to process test output, and its daemon locks the project cache for
                // the next run
                if (!stopped) stopDaemon(daemonPid, log)
            } finally {
                stopTests()
            }
        }

        var started = false
        try {
            connection
                .newBuild()
                .withArguments(command.arguments + arguments)
                .setEnvironmentVariables(System.getenv() - mutationEnvironmentKeys)
                .setStandardOutput(output)
                .setStandardError(output)
                .withCancellationToken(cancellation.token())
                .run(
                    object : ResultHandler<Void> {
                        override fun onComplete(result: Void?) {
                            finished.complete(null)
                        }

                        override fun onFailure(failure: GradleConnectionException) {
                            finished.complete(failure)
                        }
                    },
                )
            started = true

            val timedOut =
                cancelOnInterruption(::cancelBuild) {
                    awaitGradleTimeout(deadline, hits, onTimeout = ::cancelBuild) { finished.isDoneWithin(it) }
                }
            if (timedOut != null) return timedOut
            val exitCode =
                when (val failure = finished.get()) {
                    null -> 0
                    is BuildException -> 1
                    else -> throw connectionFailure(failure, output)
                }
            GradleRun.Completed(exitCode, readHitIds(hits))
        } finally {
            if (started && !finished.isDone) {
                // Closing a Tooling API connection waits for pending operations.
                finished.whenCompleteAsync { _, _ -> connection.close() }
            } else {
                connection.close()
            }
        }
    }

private fun connectionFailure(error: GradleConnectionException, log: OutputStream): IOException {
    PrintStream(log, true).let(error::printStackTrace)
    return IOException("Gradle could not complete the build", error)
}

private fun CompletableFuture<*>.isDoneWithin(duration: Duration): Boolean =
    try {
        get(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        true
    } catch (_: TimeoutException) {
        false
    }
