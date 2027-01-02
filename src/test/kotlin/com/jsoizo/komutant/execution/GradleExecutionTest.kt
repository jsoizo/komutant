package com.jsoizo.komutant.execution

import com.jsoizo.komutant.protocol.RunMode
import com.jsoizo.komutant.protocol.TimeLimit
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class GradleExecutionTest {
    @TempDir lateinit var hits: Path

    @Test
    fun recordsHitsAtEachDeadlineBeforeCancellation() {
        val before = deadline(TimeLimit(secondsToReachMutant = 0, secondsAfterReachingMutant = 60))
        val after = deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterReachingMutant = 0))

        assertEquals(
            GradleRun.TimedOut(0, emptySet()),
            awaitGradleTimeout(before, hits, onTimeout = ::reachMutant) { false },
        )
        assertEquals(GradleRun.TimedOut(0, setOf(1)), awaitGradleTimeout(after, hits, onTimeout = {}) { false })
    }

    @Test
    fun cancelsTheBuildEvenIfReadingHitIdsFails() {
        hits.resolve("invalid").createFile()
        val before = deadline(TimeLimit(secondsToReachMutant = 0, secondsAfterReachingMutant = 60))
        var cancelled = false

        assertFailsWith<IOException> { awaitGradleTimeout(before, hits, onTimeout = { cancelled = true }) { false } }

        assertTrue(cancelled)
    }

    @Test
    fun startsTheTimeLimitWhenTheMutantIsReached() {
        var calls = 0

        val deadline = deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterReachingMutant = 1))
        val timedOut =
            awaitGradleTimeout(deadline, hits, onTimeout = {}) {
                calls++
                if (calls == 1) {
                    Thread.sleep(1_200)
                    reachMutant()
                }
                calls == 2
            }

        assertNull(timedOut)
    }

    @Test
    fun watchesForAHitOnlyWhenAMutantRuns() {
        val limit = TimeLimit(secondsToReachMutant = 60, secondsAfterReachingMutant = 30)

        assertEquals(GradleDeadline.None, RunMode.Preparation.deadline(hits))
        assertEquals(GradleDeadline.Fixed(900), RunMode.Baseline(timeoutSeconds = 900).deadline(hits))
        assertEquals(
            GradleDeadline.TwoStage(limit, hits.resolve("7")),
            RunMode.Mutant(7, limit, failFast = false).deadline(hits),
        )
    }

    @Test
    fun waitsForABuildWithoutADeadline() {
        val finished = ArrayDeque(listOf(false, true))

        assertNull(GradleDeadline.None.awaitTimeoutSeconds { finished.removeFirst() })
        assertTrue(finished.isEmpty())
    }

    @Test
    fun reportsTheInterruptionEvenIfCancellingTheBuildFails() {
        val interruption = InterruptedException()
        val failure = IllegalStateException("Could not list the processes")

        val thrown =
            assertFailsWith<InterruptedException> { cancelOnInterruption({ throw failure }) { throw interruption } }

        assertSame(interruption, thrown)
        assertEquals(listOf<Throwable>(failure), thrown.suppressedExceptions)
    }

    @Test
    fun leavesTheDaemonOfABuildThatDidNotConfigureTheProject() {
        stopDaemon(hits.resolve("daemon.pid"), hits.resolve("build.log").toFile())
    }

    private fun deadline(limit: TimeLimit) = GradleDeadline.TwoStage(limit, hits.resolve("1"))

    private fun reachMutant() {
        hits.resolve("1").createFile()
    }
}
