package com.jsoizo.mutation

import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GradleDeadlineTest {
    @TempDir
    lateinit var hits: Path

    @Test
    fun recordsHitsAtEachDeadlineBeforeCancellation() {
        val before = deadline(TimeLimit(secondsToReachMutant = 0, secondsAfterwards = 60))
        val after = deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterwards = 0))

        assertEquals(GradleRun.TimedOut(0, emptySet()), before.await(onTimeout = ::reachMutant) { false })
        assertEquals(GradleRun.TimedOut(0, setOf(1)), after.await(onTimeout = {}) { false })
    }

    @Test
    fun cancelsTheBuildEvenIfTheHitDirectoryIsUnreadable() {
        hits.resolve("invalid").createFile()
        val before = deadline(TimeLimit(secondsToReachMutant = 0, secondsAfterwards = 60))
        var cancelled = false

        assertFailsWith<IOException> { before.await(onTimeout = { cancelled = true }) { false } }

        assertTrue(cancelled)
    }

    @Test
    fun startsTheTimeLimitWhenTheMutantIsReached() {
        var calls = 0

        val timedOut = deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterwards = 1)).await(onTimeout = {}) {
            calls++
            if (calls == 1) {
                Thread.sleep(1_200)
                reachMutant()
            }
            calls == 2
        }

        assertNull(timedOut)
    }

    private fun deadline(limit: TimeLimit) = GradleDeadline(limit, hits, activeId = 1)

    private fun reachMutant() {
        hits.resolve("1").createFile()
    }
}
