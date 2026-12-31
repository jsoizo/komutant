@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.jsoizo.komutant.runtime

import kotlin.concurrent.atomics.AtomicReference
import kotlinx.cinterop.toKString
import kotlinx.cinterop.wcstr
import platform.posix._wfopen
import platform.posix._wgetenv
import platform.posix.fclose
import kotlin.native.concurrent.ThreadLocal

internal fun environment(name: String): String? = _wgetenv(name.wcstr)?.toKString()

@ThreadLocal
private val recorded = mutableSetOf<Int>()

// Shared by every thread, because a coroutine can leave a scope on one thread and resume on another.
private val scopes = AtomicReference(mapOf<String, Int>())

@ThreadLocal
private val recordedTestHits = mutableSetOf<Pair<Int, String>>()

public fun enterScope(owner: String) {
    while (true) {
        val active = scopes.load()
        if (scopes.compareAndSet(active, active + (owner to (active[owner] ?: 0) + 1))) return
    }
}

public fun exitScope(owner: String) {
    while (true) {
        val active = scopes.load()
        val count = active[owner] ?: return
        val remaining = if (count <= 1) active - owner else active + (owner to count - 1)
        if (scopes.compareAndSet(active, remaining)) return
    }
}

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) {
        val marker = checkNotNull(_wfopen("$directory/$id".wcstr, "w".wcstr))
        check(fclose(marker) == 0)
    }
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.load().keys.sorted()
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
