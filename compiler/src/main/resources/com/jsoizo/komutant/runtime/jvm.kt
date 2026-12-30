package com.jsoizo.komutant.runtime

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Supplier

internal fun environment(name: String): String? = System.getProperty(name) ?: System.getenv(name)

private val recorded = ConcurrentHashMap.newKeySet<Int>()

internal fun recordHit(directory: String, id: Int) {
    if (recorded.add(id)) File(directory, id.toString()).createNewFile()
}

internal fun testHitRecorder(hitDirectory: String): ((Int) -> Unit)? {
    val directory = File(hitDirectory).resolveSibling("test-hits").takeIf { it.isDirectory } ?: return null
    val scope = try {
        Class.forName("com.jsoizo.komutant.runtime.TestHitListener")
            .asSubclass(Supplier::class.java).getConstructor().newInstance()
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: LinkageError) {
        null
    }
    val seen = ConcurrentHashMap.newKeySet<Pair<Int, String>>()
    val journal = lazy { File.createTempFile("hits-", ".log", directory) }
    val incomplete = directory.resolve("incomplete")
    return { id ->
        val owner = scope?.get() as? String ?: ""
        if (seen.add(id to owner)) {
            synchronized(journal) {
                try {
                    journal.value.appendText("$id\t$owner\t\n")
                } catch (_: IOException) {
                    incomplete.createNewFile()
                }
            }
        }
    }
}
