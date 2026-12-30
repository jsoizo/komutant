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

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) {
        val marker = checkNotNull(_wfopen("$directory/$id".wcstr, "w".wcstr))
        check(fclose(marker) == 0)
    }
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = null
