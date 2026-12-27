package com.jsoizo.mutation

import org.gradle.api.GradleException
import org.gradle.api.logging.Logging
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

internal const val ACTIVE_ID_PROPERTY = "mutation.activeId"
internal const val INVOCATION_DIR_PROPERTY = "mutation.invocationDir"
internal const val ACTIVE_ID_ENV = "KOTLIN_MUTATION_ID"
internal const val HITS_ENV = "KOTLIN_MUTATION_HITS"

internal val mutationEnvironmentKeys = setOf(ACTIVE_ID_ENV, HITS_ENV)

internal fun daemonPidFile(hits: Path): Path = hits.resolveSibling("${hits.fileName}.pid")

internal sealed interface GradleRun {
    data class Completed(val exitCode: Int, val hits: Set<Int>) : GradleRun

    data class TimedOut(val seconds: Int, val hits: Set<Int>) : GradleRun
}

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
        val deadline = limit?.let { GradleDeadline(it, hits, activeId) }
        val arguments = tasks + listOf("-P$ACTIVE_ID_PROPERTY=$activeId", "-P$INVOCATION_DIR_PROPERTY=$directory")
        val run = when (command) {
            is GradleCommand.Cli -> {
                val builder = ProcessBuilder(command.command + arguments).redirectErrorStream(true).redirectOutput(log)
                builder.environment().keys.removeAll(mutationEnvironmentKeys)
                awaitExit(builder.start(), hits, log, deadline)
            }
            is GradleCommand.Tooling -> runToolingBuild(command, arguments, log, hits, deadline)
        }
        return consume(run, files)
    } finally {
        try {
            directory.deleteRecursively()
        } catch (error: IOException) {
            // A late process can still write here, but no later run reads this directory
            Logging.getLogger("com.jsoizo.mutation").warn("Could not delete $directory. ${error.message}")
        }
    }
}

internal fun readHitIds(hits: Path): Set<Int> = Files.newDirectoryStream(hits).use { paths ->
    paths.map { path ->
        val name = path.fileName.toString()
        name.toIntOrNull() ?: throw IOException("Unexpected file in the hits directory: $name")
    }.toSet()
}

private fun awaitExit(process: Process, hits: Path, log: File, deadline: GradleDeadline?): GradleRun = try {
    deadline?.await(onTimeout = { terminate(process, hits, log) }) {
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
