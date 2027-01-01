package com.jsoizo.komutant.execution

import org.gradle.api.GradleException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal const val CANCELLATION_GRACE_SECONDS = 10L

internal fun stopDaemon(pidFile: Path, log: File) {
    // The daemon has no file if it did not configure the project yet
    if (!Files.exists(pidFile)) return
    try {
        val pid = Files.readString(pidFile).toLongOrNull() ?: return
        val daemon = ProcessHandle.of(pid).orElse(null) ?: return
        daemon.destroyForcibly()
        daemon.onExit().get(CANCELLATION_GRACE_SECONDS, TimeUnit.SECONDS)
    } catch (error: Exception) {
        if (error !is IOException && error !is TimeoutException) throw error
        throw GradleException("Could not stop the cancelled Gradle build. See $log", error)
    }
}
