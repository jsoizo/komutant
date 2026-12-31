@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jsoizo.komutant.runtime

import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.getenv
import kotlin.native.concurrent.ThreadLocal

internal fun environment(name: String): String? = getenv(name)?.toKString()

@ThreadLocal
private val recorded = mutableSetOf<Int>()

@ThreadLocal
private val scopes = mutableMapOf<String, Int>()

@ThreadLocal
private val recordedTestHits = mutableSetOf<Pair<Int, String>>()

fun enterScope(owner: String) {
    scopes[owner] = (scopes[owner] ?: 0) + 1
}

fun exitScope(owner: String) {
    val count = scopes[owner] ?: return
    if (count <= 1) scopes.remove(owner) else scopes[owner] = count - 1
}

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) {
        val marker = checkNotNull(fopen("$directory/$id", "w"))
        check(fclose(marker) == 0)
    }
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.entries.filter { it.value > 0 }.map { it.key }.sorted()
    val attributed = owners.ifEmpty { listOf("") }
    attributed.forEach { owner ->
        if (recordedTestHits.add(id to owner)) {
            val marker = checkNotNull(fopen("$hitDirectory/hits.log", "a"))
            val line = "$id\t$owner\t\n"
            marker.let { file ->
                line.forEach { ch -> platform.posix.fputc(ch.code, file) }
                check(fclose(file) == 0)
            }
        }
    }
}
