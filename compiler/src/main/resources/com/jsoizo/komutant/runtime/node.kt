@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.jsoizo.komutant.runtime

internal fun environment(name: String): String? = js("process.env[name] == null ? null : process.env[name]")

internal fun recordHit(directory: String, id: Int): Unit =
    js("process.getBuiltinModule('node:fs').writeFileSync(directory + '/' + id, '')")

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = null
