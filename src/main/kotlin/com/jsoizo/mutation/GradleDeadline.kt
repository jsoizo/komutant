package com.jsoizo.mutation

import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal data class TimeLimit(val secondsToReachMutant: Int, val secondsAfterwards: Int)

internal class GradleDeadline(private val limit: TimeLimit, private val hits: Path, private val activeId: Int) {
    fun await(onTimeout: () -> Unit, isFinished: (Duration) -> Boolean): GradleRun.TimedOut? {
        val hit = hits.resolve("$activeId")
        val start = TimeSource.Monotonic.markNow()
        var reached: TimeSource.Monotonic.ValueTimeMark? = null
        while (!isFinished(100.milliseconds)) {
            if (reached == null && Files.exists(hit)) reached = TimeSource.Monotonic.markNow()
            val seconds = if (reached == null) limit.secondsToReachMutant else limit.secondsAfterwards
            if ((reached ?: start).elapsedNow() > seconds.seconds) {
                try {
                    return GradleRun.TimedOut(seconds, readHitIds(hits))
                } finally {
                    onTimeout()
                }
            }
        }
        return null
    }
}
