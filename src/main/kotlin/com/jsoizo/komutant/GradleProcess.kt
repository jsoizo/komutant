package com.jsoizo.komutant

import org.gradle.api.GradleException
import org.gradle.api.logging.Logging
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

@OptIn(ExperimentalPathApi::class)
internal fun <T> runGradle(
    command: GradleCommand,
    tasks: List<String>,
    log: File,
    activeId: Int,
    limit: TimeLimit?,
    consume: (GradleRun, InvocationFiles) -> T,
): T {
    val logPath = log.toPath()
    val logDirectory = logPath.parent
    if (Files.isSymbolicLink(logDirectory) || Files.isSymbolicLink(logPath)) {
        throw IOException("Cannot write ${logDirectory.fileName}/${logPath.fileName} through a symbolic link")
    }
    Files.createDirectories(logDirectory)
    val directory = Files.createTempDirectory(logDirectory, "run-").toAbsolutePath()
    try {
        val files = InvocationFiles(directory.toFile())
        val hits = files.hits
        Files.createDirectory(hits)
        val deadline = limit?.let { GradleDeadline(it, hits.resolve("$activeId")) }
        val arguments = tasks + listOf("-P$ACTIVE_ID_PROPERTY=$activeId", "-P$INVOCATION_DIR_PROPERTY=$directory")
        val run = when (command) {
            is GradleCommand.Cli -> {
                val builder = ProcessBuilder(command.command + arguments).redirectErrorStream(true).redirectOutput(log)
                builder.environment().keys.removeAll(mutationEnvironmentKeys)
                awaitExit(builder.start(), hits, log, deadline)
            }
            is GradleCommand.Tooling -> {
                val job = if (command.windowsNative && deadline != null) WindowsTestJob.create() else null
                job.use {
                    val workerArguments = if (job == null) arguments else arguments + "-P$WINDOWS_JOB_PROPERTY=${job.name()}"
                    runToolingBuild(command, workerArguments, log, hits, deadline) {
                        if (command.windowsNative) job?.close() else stopTestProcesses(hits)
                    }
                }
            }
        }
        return consume(run, files)
    } finally {
        try {
            directory.deleteRecursively()
        } catch (error: IOException) {
            // A late process can still write here, but no later run reads this directory
            Logging.getLogger("com.jsoizo.komutant").warn("Could not delete $directory. ${error.message}")
        }
    }
}

private fun awaitExit(process: Process, hits: Path, log: File, deadline: GradleDeadline?): GradleRun = try {
    awaitGradleTimeout(deadline, hits, onTimeout = { terminate(process, hits, log) }) {
        process.waitFor(it.inWholeMilliseconds, TimeUnit.MILLISECONDS)
    } ?: GradleRun.Completed(process.waitFor(), readHitIds(hits))
} catch (interrupted: InterruptedException) {
    try {
        terminate(process, hits, log)
    } catch (error: GradleException) {
        interrupted.addSuppressed(error)
    }
    throw interrupted
}

private fun terminate(process: Process, hits: Path, log: File) {
    val descendants = process.descendants().use { it.toList() }
    process.destroyForcibly()
    descendants.asReversed().forEach { it.destroyForcibly() }
    try {
        // The daemon of a command-line build is not a descendant. It has no file if it did not configure the project yet.
        if (Files.exists(daemonPidFile(hits))) stopDaemon(hits, log)
    } finally {
        stopTestProcesses(hits)
    }
}
