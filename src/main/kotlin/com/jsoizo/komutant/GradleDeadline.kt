package com.jsoizo.komutant

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@Serializable
internal data class TimeLimit(val secondsToReachMutant: Int, val secondsAfterReachingMutant: Int)

internal sealed interface GradleDeadline {
    data object None : GradleDeadline

    data class Fixed(val seconds: Int) : GradleDeadline

    /** The second limit starts when the tests create [hit]. */
    data class TwoStage(val limit: TimeLimit, val hit: Path) : GradleDeadline

    fun awaitTimeoutSeconds(isFinished: (Duration) -> Boolean): Int? {
        val start = TimeSource.Monotonic.markNow()
        var reached: TimeSource.Monotonic.ValueTimeMark? = null
        while (!isFinished(100.milliseconds)) {
            if (reached == null && this is TwoStage && Files.exists(hit)) reached = TimeSource.Monotonic.markNow()
            val seconds = when (this) {
                None -> continue
                is Fixed -> seconds
                is TwoStage -> if (reached == null) limit.secondsToReachMutant else limit.secondsAfterReachingMutant
            }
            if ((reached ?: start).elapsedNow() > seconds.seconds) return seconds
        }
        return null
    }
}

internal fun RunMode.deadline(hits: Path): GradleDeadline = when (this) {
    RunMode.Preparation -> GradleDeadline.None
    is RunMode.Baseline -> GradleDeadline.Fixed(timeoutSeconds)
    is RunMode.Mutant -> GradleDeadline.TwoStage(limit, hits.resolve("$id"))
}
