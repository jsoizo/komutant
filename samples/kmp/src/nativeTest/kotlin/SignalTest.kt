@file:OptIn(ObsoleteWorkersApi::class)

package sample

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.test.Test
import kotlin.test.assertEquals

private const val THREADS = 8

class SignalTest {
    @Test
    fun twoBarsAreNotAStrongSignalOnAnyThread() {
        val ready = AtomicInt(0)
        val workers = List(THREADS) { Worker.start() }
        val results = workers.map { worker ->
            worker.execute(TransferMode.SAFE, { ready }) { started ->
                var count = started.incrementAndGet()
                while (count < THREADS) count = started.value
                isStrongSignal(2)
            }
        }
        assertEquals(List(THREADS) { false }, results.map { it.result })
        workers.forEach { it.requestTermination().result }
    }
}
