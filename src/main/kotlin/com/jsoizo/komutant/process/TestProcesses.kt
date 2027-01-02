package com.jsoizo.komutant.process

import java.io.File
import java.io.IOException
import java.nio.file.Path
import org.gradle.api.logging.Logging
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

private const val PROCESS_TOKEN_ENV = "KOMUTANT_PROCESS_TOKEN"

internal enum class TestProcessCleanup {
    HITS_PATH,
    WINDOWS_JOB;

    /** [hits] is null for a build that runs no tests. */
    fun <T> track(hits: Path?, build: (windowsJob: String?, stopTests: () -> Unit) -> T): T =
        if (hits == null) build(null) {}
        else
            when (this) {
                HITS_PATH -> build(null) { stopTestProcesses(hits) }
                WINDOWS_JOB -> WindowsTestJob.create().use { job -> build(job.name(), job::close) }
            }
}

internal fun KotlinNativeTest.startInWindowsJob(windowsJob: String) {
    doFirst {
        environment(WindowsTestJob.EXECUTABLE_ENV, executable.absolutePath)
        args = WindowsTestJob.launcherArguments(windowsJob) + args
        executable(File(WindowsTestJob.javaExecutable()))
    }
}

internal fun stopWindowsJob(windowsJob: String): Unit = WindowsTestJob.stop(windowsJob)

internal fun stopTestProcesses(hits: Path) {
    // A Gradle daemon can exit while its test process is still running.
    try {
        testProcesses(hits).forEach { it.destroyForcibly() }
    } catch (error: IOException) {
        Logging.getLogger("com.jsoizo.komutant")
            .warn("Could not check for test processes left by a stopped run. ${error.message}")
    }
}

private fun testProcesses(hits: Path): List<ProcessHandle> {
    val setting = "$HITS_ENV=${hits.toAbsolutePath()}"
    // The environment may have been replaced, but a JVM system property stays in the arguments
    val tokens = setOf(setting, "-D$setting")
    return when (HostOs.current) {
        HostOs.LINUX ->
            ProcessHandle.allProcesses()
                .use { it.toList() }
                .filter { process ->
                    listOf("environ", "cmdline").any { file ->
                        linuxProcessEntries(process.pid(), file).any(tokens::contains)
                    }
                }
        // Processes started by the tests do not have the token in their arguments
        HostOs.WINDOWS ->
            windowsProcessesListedWith("-D$setting").flatMap { process ->
                process.descendants().use { it.toList() } + process
            }
        HostOs.OTHER -> processesListedWith(tokens)
    }
}

private fun linuxProcessEntries(pid: Long, file: String): List<String> =
    try {
        // Files.readAllBytes would fail for every process if the thread is interrupted
        File("/proc/$pid/$file").readBytes().decodeToString().split('\u0000')
    } catch (_: IOException) {
        emptyList()
    }

private fun processesListedWith(tokens: Set<String>): List<ProcessHandle> {
    val builder = ProcessBuilder("ps", "axeww", "-o", "pid=,command=").redirectError(ProcessBuilder.Redirect.DISCARD)
    // ps escapes non-ASCII paths in the C locale
    builder.environment()["LC_ALL"] = "en_US.UTF-8"
    return outputLines(builder)
        .filter { line -> tokens.any { " $it " in "$line " } }
        .mapNotNull { line -> ProcessHandle.of(line.trim().substringBefore(' ').toLong()).orElse(null) }
}

private fun windowsProcessesListedWith(token: String): List<ProcessHandle> {
    val query =
        "\$ErrorActionPreference = 'Stop'; Get-CimInstance Win32_Process | " +
            "Where-Object { \$_.CommandLine -and \$_.CommandLine.Contains(\$env:$PROCESS_TOKEN_ENV) } | ForEach-Object { \$_.ProcessId }"
    val builder =
        ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", query)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
    // In the arguments, the token would match PowerShell itself
    builder.environment()[PROCESS_TOKEN_ENV] = token
    return outputLines(builder).mapNotNull { pid -> ProcessHandle.of(pid.trim().toLong()).orElse(null) }
}

private fun outputLines(builder: ProcessBuilder): List<String> {
    val process = builder.start()
    // PowerShell waits for the end of a redirected input
    process.outputStream.close()
    val lines = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readLines() }
    // Unlike waitFor, join lets the cleanup finish when the thread is interrupted
    val exitCode = process.onExit().join().exitValue()
    if (exitCode != 0) throw IOException("${builder.command().first()} exited with $exitCode")
    return lines
}
