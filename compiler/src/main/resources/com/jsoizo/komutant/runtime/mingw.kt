@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jsoizo.komutant.runtime

import kotlinx.cinterop.toKString
import kotlinx.cinterop.wcstr
import platform.posix._wfopen
import platform.posix._wgetenv
import platform.posix.fclose
import kotlin.native.concurrent.ThreadLocal

internal fun environment(name: String): String? = _wgetenv(name.wcstr)?.toKString()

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
        val marker = checkNotNull(_wfopen("$directory/$id".wcstr, "w".wcstr))
        check(fclose(marker) == 0)
    }
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.entries.filter { it.value > 0 }.map { it.key }.sorted()
    val attributed = owners.ifEmpty { listOf("") }
    attributed.forEach { owner ->
        if (recordedTestHits.add(id to owner)) {
            val marker = checkNotNull(_wfopen("$hitDirectory/hits.log".wcstr, "a".wcstr))
            val line = "$id\t$owner\t\n"
            line.forEach { ch -> platform.posix.fputc(ch.code, marker) }
            check(fclose(marker) == 0)
        }
    }
}
