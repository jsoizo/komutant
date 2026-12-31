package com.jsoizo.komutant.runtime

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal fun environment(name: String): String? = System.getProperty(name) ?: System.getenv(name)

private val recorded = ConcurrentHashMap.newKeySet<Int>()
// Shared by every thread, because a coroutine can leave a scope on one thread and resume on another.
private val scopes = ConcurrentHashMap<String, Int>()

public fun enterScope(owner: String) {
    scopes.merge(owner, 1, Int::plus)
}

public fun exitScope(owner: String) {
    scopes.computeIfPresent(owner) { _, count -> if (count <= 1) null else count - 1 }
}

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) File(directory, id.toString()).createNewFile()
}

private val recordedTestHits = ConcurrentHashMap.newKeySet<Pair<Int, String>>()

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? {
    val directory = File(hitDirectory).takeIf { it.isDirectory } ?: return null
    val journal = lazy { File.createTempFile("hits-", ".log", directory) }
    val incomplete = directory.resolve("incomplete")
    return { id ->
        val owners = scopes.keys.sorted()
        val attributed = owners.ifEmpty { listOf("") }
        synchronized(journal) {
            attributed.forEach { owner ->
                if (recordedTestHits.add(id to owner)) {
                    try {
                        journal.value.appendText("$id\t$owner\t\n")
                    } catch (_: IOException) {
                        incomplete.createNewFile()
                    }
                }
            }
        }
    }
}
