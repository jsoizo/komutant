package com.jsoizo.komutant.protocol

import java.io.File

internal const val OUTPUT_DIRECTORY = "komutant"

internal class MutationFiles(work: File, target: String) {
    val tools = work.resolve("tools/$target")
    val manifest = work.resolve("mutation/$target.json")
}

internal class InvocationFiles(directory: File) {
    val workerConfiguration = directory.resolve("worker.json")
    val daemonPid = directory.resolve("daemon.pid").toPath()
    val hits = directory.resolve("hits").toPath()
    val testResults = directory.resolve("test-results").toPath()
    val testRunFailure = directory.resolve("test-run-failed")
    val testTimes = directory.resolve("test-times.json")
    val testHits = directory.resolve("test-hits").toPath()
}
