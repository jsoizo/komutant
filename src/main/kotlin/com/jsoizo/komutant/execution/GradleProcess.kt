package com.jsoizo.komutant.execution

import com.jsoizo.komutant.process.mutationEnvironmentKeys
import com.jsoizo.komutant.process.stopTestProcesses
import com.jsoizo.komutant.protocol.INVOCATION_DIR_PROPERTY
import com.jsoizo.komutant.protocol.InvocationFiles
import com.jsoizo.komutant.protocol.RunMode
import com.jsoizo.komutant.protocol.WorkerConfiguration
import com.jsoizo.komutant.protocol.write
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import org.gradle.api.logging.Logging

@OptIn(ExperimentalPathApi::class)
internal fun <T> runGradle(
    command: GradleCommand,
    tasks: List<String>,
    log: File,
    mode: RunMode,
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
        val hits =
            when (mode) {
                RunMode.Preparation -> null
                is RunMode.Tests -> Files.createDirectory(files.hits)
            }
        val deadline = mode.deadline(files.hits)
        val arguments = tasks + "-P$INVOCATION_DIR_PROPERTY=$directory"
        val run =
            when (command) {
                is GradleCommand.Cli -> {
                    files.write(WorkerConfiguration(command.settings, mode))
                    val builder =
                        ProcessBuilder(command.command + arguments).redirectErrorStream(true).redirectOutput(log)
                    builder.environment().keys.removeAll(mutationEnvironmentKeys)
                    awaitExit(builder.start(), files.daemonPid, hits, log, deadline)
                }
                is GradleCommand.Tooling ->
                    command.testProcessCleanup.track(hits) { windowsJob, stopTests ->
                        files.write(WorkerConfiguration(command.settings, mode, windowsJob))
                        runToolingBuild(command, arguments, log, files.daemonPid, hits, deadline, stopTests)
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

private fun awaitExit(process: Process, daemonPid: Path, hits: Path?, log: File, deadline: GradleDeadline): GradleRun {
    fun cancelBuild() = terminate(process, daemonPid, hits, log)

    return cancelOnInterruption(::cancelBuild) {
        awaitGradleTimeout(deadline, hits, onTimeout = ::cancelBuild) {
            process.waitFor(it.inWholeMilliseconds, TimeUnit.MILLISECONDS)
        } ?: GradleRun.Completed(process.waitFor(), readHitIds(hits))
    }
}

private fun terminate(process: Process, daemonPid: Path, hits: Path?, log: File) {
    val descendants = process.descendants().use { it.toList() }
    process.destroyForcibly()
    descendants.asReversed().forEach { it.destroyForcibly() }
    try {
        // The daemon of a command-line build is not a descendant
        stopDaemon(daemonPid, log)
    } finally {
        hits?.let(::stopTestProcesses)
    }
}
