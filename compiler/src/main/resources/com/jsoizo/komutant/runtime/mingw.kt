@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.jsoizo.komutant.runtime

import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicReference
import kotlin.native.concurrent.ThreadLocal
import kotlinx.cinterop.toKString
import kotlinx.cinterop.wcstr
import platform.posix._wfopen
import platform.posix._wgetenv
import platform.posix.fclose
import platform.posix.fputs
import platform.posix.getpid

internal fun environment(name: String): String? = _wgetenv(name.wcstr)?.toKString()

@ThreadLocal private val recorded = mutableSetOf<Int>()

// Shared by every thread, because a coroutine can leave a scope on one thread and resume on another.
private val scopes = AtomicReference(mapOf<String, Int>())

@ThreadLocal private val recordedTestHits = mutableSetOf<Pair<Int, String>>()

private val threadCount = AtomicInt(0)

@ThreadLocal private val threadNumber = threadCount.incrementAndGet()

public fun enterScope(owner: String) {
    while (true) {
        val active = scopes.value
        if (scopes.compareAndSet(active, active + (owner to (active[owner] ?: 0) + 1))) return
    }
}

public fun exitScope(owner: String) {
    while (true) {
        val active = scopes.value
        val count = active[owner] ?: return
        val remaining = if (count <= 1) active - owner else active + (owner to count - 1)
        if (scopes.compareAndSet(active, remaining)) return
    }
}

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) createMarker("$directory/$id")
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.value.keys.sorted()
    val attributed = owners.ifEmpty { listOf("") }
    attributed.forEach { owner ->
        if (recordedTestHits.add(id to owner)) {
            val journal = "$hitDirectory/hits-${getpid()}-$threadNumber.log"
            if (!append(journal, "$id\t$owner\t\n")) createMarker("$hitDirectory/incomplete")
        }
    }
}

private fun createMarker(path: String) {
    val marker = checkNotNull(_wfopen(path.wcstr, "w".wcstr))
    check(fclose(marker) == 0)
}

private fun append(path: String, line: String): Boolean {
    val file = _wfopen(path.wcstr, "a".wcstr) ?: return false
    val written = fputs(line, file) >= 0
    return fclose(file) == 0 && written
}
