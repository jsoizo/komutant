@file:OptIn(kotlin.wasm.ExperimentalWasmInterop::class, kotlin.wasm.unsafe.UnsafeWasmMemoryApi::class)

package com.jsoizo.komutant.runtime

import kotlin.wasm.WasmImport
import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.withScopedMemoryAllocator

@WasmImport("wasi_snapshot_preview1", "environ_sizes_get")
private external fun environSizesGet(count: Int, bufferSize: Int): Int

@WasmImport("wasi_snapshot_preview1", "environ_get")
private external fun environGet(entries: Int, buffer: Int): Int

@WasmImport("wasi_snapshot_preview1", "path_open")
private external fun pathOpen(
    directoryFd: Int,
    lookupFlags: Int,
    path: Int,
    pathLength: Int,
    openFlags: Int,
    baseRights: Long,
    inheritedRights: Long,
    fdFlags: Int,
    openedFd: Int,
): Int

@WasmImport("wasi_snapshot_preview1", "fd_close")
private external fun fdClose(fd: Int): Int

private val environmentVariables by lazy {
    withScopedMemoryAllocator { memory ->
        val count = memory.allocate(Int.SIZE_BYTES)
        val bufferSize = memory.allocate(Int.SIZE_BYTES)
        checkWasi("environ_sizes_get", environSizesGet(count.address.toInt(), bufferSize.address.toInt()))
        val size = count.loadInt()
        if (size == 0) return@withScopedMemoryAllocator emptyMap()
        val entries = memory.allocate(size * Int.SIZE_BYTES)
        val buffer = memory.allocate(bufferSize.loadInt())
        checkWasi("environ_get", environGet(entries.address.toInt(), buffer.address.toInt()))
        buildMap {
            for (index in 0 until size) {
                val entry = Pointer((entries + index * Int.SIZE_BYTES).loadInt().toUInt())
                var length = 0
                while ((entry + length).loadByte() != 0.toByte()) length++
                val setting = ByteArray(length) { (entry + it).loadByte() }.decodeToString()
                put(setting.substringBefore('='), setting.substringAfter('='))
            }
        }
    }
}

internal fun environment(name: String): String? = environmentVariables[name]

private const val CREATE = 1

internal fun recordHit(directory: String, id: Int) = withScopedMemoryAllocator { memory ->
    val name = id.toString().encodeToByteArray()
    val path = memory.allocate(name.size)
    for (index in name.indices) (path + index).storeByte(name[index])
    val openedFd = memory.allocate(Int.SIZE_BYTES)
    val status = pathOpen(
        directoryFd = directory.toInt(),
        lookupFlags = 0,
        path = path.address.toInt(),
        pathLength = name.size,
        openFlags = CREATE,
        baseRights = 0,
        inheritedRights = 0,
        fdFlags = 0,
        openedFd = openedFd.address.toInt(),
    )
    check(status == 0) { "Komutant WASI could not create hit $id (errno $status)" }
    val closeStatus = fdClose(openedFd.loadInt())
    check(closeStatus == 0) { "Komutant WASI could not close hit $id (errno $closeStatus)" }
}

private fun checkWasi(operation: String, status: Int) {
    check(status == 0) { "Komutant WASI $operation failed with errno $status" }
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = null
