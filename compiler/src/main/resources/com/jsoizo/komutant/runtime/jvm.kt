package com.jsoizo.komutant.runtime

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal fun environment(name: String): String? = System.getProperty(name) ?: System.getenv(name)

private val recorded = ConcurrentHashMap.newKeySet<Int>()
private val scopes = ThreadLocal.withInitial { mutableMapOf<String, Int>() }

fun enterScope(owner: String) {
    val active = scopes.get()
    active[owner] = (active[owner] ?: 0) + 1
}

fun exitScope(owner: String) {
    val active = scopes.get()
    val count = active[owner] ?: return
    if (count <= 1) active.remove(owner) else active[owner] = count - 1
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
        val owners = scopes.get().entries.filter { it.value > 0 }.map { it.key }.sorted()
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
