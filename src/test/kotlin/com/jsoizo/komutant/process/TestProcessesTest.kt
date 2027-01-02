package com.jsoizo.komutant.process

import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class TestProcessesTest {
    @TempDir lateinit var directory: Path

    @Test
    fun stopsTheTestProcessesOfTheGivenRunAndTheirChildren() {
        val stoppedHits = directory.resolve("run 1/hits")
        val stopped = startTestProcess(stoppedHits, directory.resolve("child 1"))
        val other = startTestProcess(directory.resolve("run 2/hits"), directory.resolve("child 2"))
        try {
            stopTestProcesses(stoppedHits)

            for (process in stopped) process.onExit().get(10, TimeUnit.SECONDS)
            assertTrue(other.all { it.isAlive }, "A process of another run was stopped")
        } finally {
            (stopped + other).forEach { it.destroyForcibly() }
        }
    }

    @Test
    fun createsNoWindowsJobForABuildWithoutTests() {
        val windowsJob =
            TestProcessCleanup.WINDOWS_JOB.track(hits = null) { windowsJob, stopTests ->
                stopTests()
                windowsJob
            }

        assertNull(windowsJob)
    }

    private fun startTestProcess(hits: Path, marker: Path): List<ProcessHandle> {
        val java = ProcessHandle.current().info().command().orElseThrow()
        val probe = WindowsTestJobTest.Probe::class.java
        val classpath = File(probe.protectionDomain.codeSource.location.toURI()).path
        val builder =
            ProcessBuilder(java, "-D$HITS_ENV=$hits", "-cp", classpath, probe.name, "spawnAndHold", marker.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
        builder.environment()[HITS_ENV] = hits.toString()
        val process = builder.start()
        val child = process.inputStream.bufferedReader().readLine().toLong()
        return listOf(process.toHandle(), ProcessHandle.of(child).orElseThrow())
    }
}
