@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.jsoizo.komutant.runtime

internal fun environment(name: String): String? = js("process.env[name] == null ? null : process.env[name]")

private val scopes = mutableMapOf<String, Int>()
private val recordedTestHits = mutableSetOf<Pair<Int, String>>()

fun enterScope(owner: String) {
    scopes[owner] = (scopes[owner] ?: 0) + 1
}

fun exitScope(owner: String) {
    val count = scopes[owner] ?: return
    if (count <= 1) scopes.remove(owner) else scopes[owner] = count - 1
}

internal fun recordHit(directory: String, id: Int): Unit =
    js("process.getBuiltinModule('node:fs').writeFileSync(directory + '/' + id, '')")

private fun appendTestHit(directory: String, id: Int, owner: String): Unit =
    js("process.getBuiltinModule('node:fs').appendFileSync(directory + '/hits.log', id + '\\t' + owner + '\\t\\n')")

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.entries.filter { it.value > 0 }.map { it.key }.sorted()
    val attributed = owners.ifEmpty { listOf("") }
    attributed.forEach { owner ->
        if (recordedTestHits.add(id to owner)) appendTestHit(hitDirectory, id, owner)
    }
}
