package com.jsoizo.komutant.compiler

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A coroutine can leave a scope on one thread and resume on another, so the scopes of every thread count. Otherwise a
 * hit is attributed to a suspended test instead of the test that resumed on its thread.
 */
class CoroutineScopeTest {
    @Test
    fun attributesAHitToEveryOpenScopeAndKeepsTheFullSuiteVerdict() {
        val directory = Files.createTempDirectory("coroutine-scope").toFile()
        try {
            val mainFile =
                directory.resolve("Main.kt").apply {
                    writeText(
                        """
                        package com.example.probe

                        import java.util.concurrent.ConcurrentLinkedQueue
                        import java.util.concurrent.CountDownLatch
                        import java.util.concurrent.Executor
                        import kotlin.coroutines.Continuation
                        import kotlin.coroutines.EmptyCoroutineContext
                        import kotlin.coroutines.resume
                        import kotlin.coroutines.startCoroutine

                        fun hit(id: Int): Boolean = com.jsoizo.komutant.runtime.select(id)

                        lateinit var resumeA: Continuation<Unit>
                        lateinit var resumeB: Continuation<Unit>
                        val aSuspended = CountDownLatch(1)
                        val bSuspended = CountDownLatch(1)
                        val failures = ConcurrentLinkedQueue<Throwable>()

                        fun start(block: suspend () -> Unit, done: CountDownLatch) = block.startCoroutine(
                            object : Continuation<Unit> {
                                override val context = EmptyCoroutineContext
                                override fun resumeWith(result: Result<Unit>) {
                                    result.onFailure(failures::add)
                                    done.countDown()
                                }
                            },
                        )

                        fun resume(continuation: Continuation<Unit>, executor: Executor) = executor.execute { continuation.resume(Unit) }
                        """
                            .trimIndent(),
                    )
                }
            val testFile =
                directory.resolve("Tests.kt").apply {
                    writeText(
                        """
                        package com.example.probe

                        import kotlin.coroutines.suspendCoroutine

                        class TestA {
                            suspend fun run() {
                                suspendCoroutine<Unit> {
                                    resumeA = it
                                    aSuspended.countDown()
                                }
                                hit(42)
                            }
                        }

                        class TestB {
                            suspend fun run() {
                                suspendCoroutine<Unit> {
                                    resumeB = it
                                    bSuspended.countDown()
                                }
                                check(!hit(42))
                            }
                        }
                        """
                            .trimIndent(),
                    )
                }
            val runnerFile =
                directory.resolve("Runner.kt").apply {
                    writeText(
                        """
                        package com.example.probe

                        import java.util.concurrent.CountDownLatch
                        import java.util.concurrent.Executors

                        fun main(args: Array<String>) {
                            val first = Executors.newSingleThreadExecutor()
                            val second = Executors.newSingleThreadExecutor()
                            val aDone = CountDownLatch(1)
                            val bDone = CountDownLatch(1)
                            first.execute { start({ TestA().run() }, aDone) }
                            aSuspended.await()
                            if (args.isEmpty() || "TestB" in args) {
                                second.execute { start({ TestB().run() }, bDone) }
                                bSuspended.await()
                                // TestB resumes on the thread that still holds the suspended scope of TestA.
                                resume(resumeB, first)
                                bDone.await()
                            }
                            resume(resumeA, first)
                            aDone.await()
                            first.shutdown()
                            second.shutdown()
                            failures.firstOrNull()?.let { throw it }
                        }
                        """
                            .trimIndent(),
                    )
                }

            val mainClasses = directory.resolve("main-classes")
            val testClasses = directory.resolve("test-classes")
            val runnerClasses = directory.resolve("runner-classes")
            compileModule(
                listOf(mainFile, runtimeSources.resolve("common.kt"), runtimeSources.resolve("jvm.kt")),
                listOf(testedStdlib),
                mainClasses,
            )
            compileModule(listOf(testFile), listOf(testedStdlib, mainClasses.path), testClasses, testScopeArguments())
            compileModule(listOf(runnerFile), listOf(testedStdlib, mainClasses.path, testClasses.path), runnerClasses)

            val classpath = listOf(runnerClasses, testClasses, mainClasses, File(testedStdlib))
            val journal = directory.resolve("journal").apply { mkdirs() }
            val baseline =
                runProgram(
                    classpath,
                    "com.example.probe.RunnerKt",
                    emptyList(),
                    mapOf(
                        "KOMUTANT_ID" to "0",
                        "KOMUTANT_HITS" to directory.resolve("hits").apply { mkdirs() }.path,
                        "KOMUTANT_TEST_HITS" to journal.path,
                    ),
                )
            assertEquals(0, baseline.exit, baseline.output)

            val owners = readJournal(journal, 42).map { it.split('\t')[1] }.toSet()
            assertEquals(setOf("com.example.probe.TestA", "com.example.probe.TestB"), owners)

            fun withMutant(tests: List<String>) =
                runProgram(
                    classpath,
                    "com.example.probe.RunnerKt",
                    tests,
                    mapOf(
                        "KOMUTANT_ID" to "42",
                        "KOMUTANT_HITS" to directory.resolve("mutant-hits").apply { mkdirs() }.path,
                    ),
                )
            val full = withMutant(listOf("TestA", "TestB"))
            val selected = withMutant(owners.map { it.substringAfterLast('.') })
            assertTrue(full.exit != 0, "TestB fails when mutant 42 is active")
            assertEquals(full.exit, selected.exit, "The selected tests must keep the verdict of the full suite")
        } finally {
            directory.deleteRecursively()
        }
    }
}
