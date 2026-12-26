package com.jsoizo.mutation

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GradleDeadlineTest {
    @TempDir
    lateinit var hits: Path

    @Test
    fun limitsTheTimeToReachTheMutantAndTheTimeAfterwardsSeparately() {
        assertEquals(GradleRun.TimedOut(0, emptySet()), deadline(TimeLimit(secondsToReachMutant = 0, secondsAfterwards = 60)).await { false })

        reachMutant()
        assertEquals(GradleRun.TimedOut(0, setOf(1)), deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterwards = 0)).await { false })
    }

    @Test
    fun startsTheTimeLimitWhenTheMutantIsReached() {
        var calls = 0

        val timedOut = deadline(TimeLimit(secondsToReachMutant = 60, secondsAfterwards = 1)).await {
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
