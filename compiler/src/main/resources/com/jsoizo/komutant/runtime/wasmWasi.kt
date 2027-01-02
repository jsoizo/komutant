@file:OptIn(kotlin.wasm.ExperimentalWasmInterop::class, kotlin.wasm.unsafe.UnsafeWasmMemoryApi::class)

package com.jsoizo.komutant.runtime

import kotlin.wasm.WasmImport
import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.withScopedMemoryAllocator

@WasmImport("wasi_snapshot_preview1", "environ_sizes_get")
private external fun environSizesGet(count: Int, bufferSize: Int): Int

@WasmImport("wasi_snapshot_preview1", "environ_get") private external fun environGet(entries: Int, buffer: Int): Int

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

@WasmImport("wasi_snapshot_preview1", "fd_close") private external fun fdClose(fd: Int): Int

@WasmImport("wasi_snapshot_preview1", "fd_write")
private external fun fdWrite(fd: Int, iovs: Int, iovsLength: Int, written: Int): Int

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
private const val APPEND = 1
private const val FD_WRITE = 64L

internal fun recordHit(directory: String, id: Int) = withScopedMemoryAllocator { memory ->
    val name = id.toString().encodeToByteArray()
    val path = memory.allocate(name.size)
    for (index in name.indices) (path + index).storeByte(name[index])
    val openedFd = memory.allocate(Int.SIZE_BYTES)
    val status =
        pathOpen(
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

private val scopes = mutableMapOf<String, Int>()
private val recordedTestHits = mutableSetOf<Pair<Int, String>>()

public fun enterScope(owner: String) {
    scopes[owner] = (scopes[owner] ?: 0) + 1
}

public fun exitScope(owner: String) {
    val count = scopes[owner] ?: return
    if (count <= 1) scopes.remove(owner) else scopes[owner] = count - 1
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? = { id ->
    val owners = scopes.keys.sorted()
    val attributed = owners.ifEmpty { listOf("") }
    attributed.forEach { owner ->
        if (recordedTestHits.add(id to owner)) {
            withScopedMemoryAllocator { memory ->
                val name = "hits.log".encodeToByteArray()
                val path = memory.allocate(name.size)
                for (index in name.indices) (path + index).storeByte(name[index])
                val openedFd = memory.allocate(Int.SIZE_BYTES)
                val openStatus =
                    pathOpen(
                        directoryFd = hitDirectory.toInt(),
                        lookupFlags = 0,
                        path = path.address.toInt(),
                        pathLength = name.size,
                        openFlags = CREATE,
                        baseRights = FD_WRITE,
                        inheritedRights = 0,
                        fdFlags = APPEND,
                        openedFd = openedFd.address.toInt(),
                    )
                checkWasi("path_open hits.log", openStatus)

                val line = "$id\t$owner\t\n".encodeToByteArray()
                val iovec = memory.allocate(8)
                val data = memory.allocate(line.size)
                for (index in line.indices) (data + index).storeByte(line[index])
                iovec.storeInt(data.address.toInt())
                (iovec + Int.SIZE_BYTES).storeInt(line.size)
                val written = memory.allocate(Int.SIZE_BYTES)
                val writeStatus = fdWrite(openedFd.loadInt(), iovec.address.toInt(), 1, written.address.toInt())
                check(writeStatus == 0 && written.loadInt() == line.size) {
                    "Komutant WASI fd_write hits.log failed (errno $writeStatus)"
                }
                val closeStatus = fdClose(openedFd.loadInt())
                checkWasi("fd_close hits.log", closeStatus)
            }
        }
    }
}
