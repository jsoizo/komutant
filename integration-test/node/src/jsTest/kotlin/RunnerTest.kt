package sample

import kotlin.test.Test

@OptIn(ExperimentalStdlibApi::class)
@Suppress("DEPRECATION")
@kotlin.js.EagerInitialization
val initialized = check(!failsOnLoad(1)) { "Module initialization failed" }

class RunnerTest {
    @Test
    fun exitAfterTests() {
        if (failsOnExit(2)) {
            js("process.once('beforeExit', () => process.on('exit', () => { process.exitCode = 71; }))")
        }
    }
}
