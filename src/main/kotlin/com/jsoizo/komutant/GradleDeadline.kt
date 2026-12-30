package com.jsoizo.komutant

import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal data class TimeLimit(val secondsToReachMutant: Int, val secondsAfterReachingMutant: Int)

internal class GradleDeadline(private val limit: TimeLimit, private val hit: Path) {
    fun awaitTimeoutSeconds(isFinished: (Duration) -> Boolean): Int? {
        val start = TimeSource.Monotonic.markNow()
        var reached: TimeSource.Monotonic.ValueTimeMark? = null
        while (!isFinished(100.milliseconds)) {
            if (reached == null && Files.exists(hit)) reached = TimeSource.Monotonic.markNow()
            val seconds = if (reached == null) limit.secondsToReachMutant else limit.secondsAfterReachingMutant
            if ((reached ?: start).elapsedNow() > seconds.seconds) return seconds
        }
        return null
    }
}
