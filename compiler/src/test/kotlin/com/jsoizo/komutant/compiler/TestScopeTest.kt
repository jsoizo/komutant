package com.jsoizo.komutant.compiler

import java.nio.file.Files
import kotlin.test.assertContains
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class TestScopeTest {
    @Test
    fun recordsTheOwnerOfEverySourceFunction() {
        val directory = Files.createTempDirectory("test-scope").toFile()
        try {
            val lines = compileTestScope(
                directory,
                mainSource = """
                    package com.example.probe

                    import kotlin.coroutines.Continuation
                    import kotlin.coroutines.EmptyCoroutineContext
                    import kotlin.coroutines.startCoroutine

                    fun hit(id: Int) = com.jsoizo.komutant.runtime.select(id)

                    fun runSuspend(block: suspend () -> Unit) = block.startCoroutine(
                        object : Continuation<Unit> {
                            override val context = EmptyCoroutineContext
                            override fun resumeWith(result: Result<Unit>) = Unit
                        },
                    )
                """.trimIndent(),
                testSource = """
                    package com.example.probe

                    class NestedJvmTest {
                        class Inner {
                            fun method() = hit(2)
                        }
                    }

                    class CompanionTest {
                        companion object {
                            fun companionMethod() = hit(3)
                        }
                    }

                    open class KotestShape(block: () -> Unit) { init { block() } }
                    class KotestTest : KotestShape({ hit(13) })

                    class ScopeTest {
                        val accessor: Boolean get() = hit(4)
                        fun expression() = hit(5)
                        fun block() { hit(6) }
                        fun lambda() = run { hit(7) }
                        fun local() {
                            fun localFunction() = hit(8)
                            localFunction()
                        }
                        fun useInline() = inlineCall { hit(9) }
                        suspend fun suspending() = hit(10)
                        fun localClass() {
                            class Local {
                                fun method() = hit(14)
                            }
                            Local().method()
                        }
                        fun anonymous() {
                            val anonymous = object {
                                fun method() = hit(15)
                            }
                            anonymous.method()
                        }
                        fun inlineWithLambda() = inlineCall {
                            val block = { hit(12) }
                            block()
                        }
                        fun thrower(): Unit = throw IllegalStateException()
                        inline fun inlineCall(block: () -> Unit) = block()
                        tailrec fun repeated(n: Int): Int = if (n <= 0) n else repeated(n - 1)
                    }

                    val noScope = hit(16)
                    val accessorOutside = ScopeTest().accessor
                    fun topLevel() = hit(1)

                    fun main() {
                        topLevel()
                        NestedJvmTest.Inner().method()
                        CompanionTest.companionMethod()
                        val scope = ScopeTest()
                        scope.expression()
                        scope.block()
                        scope.lambda()
                        scope.local()
                        scope.useInline()
                        scope.localClass()
                        scope.anonymous()
                        scope.inlineWithLambda()
                        scope.repeated(2)
                        runSuspend { scope.suspending() }
                        KotestTest()
                        try { scope.thrower() } catch (_: IllegalStateException) {}
                        hit(17)
                    }
                """.trimIndent(),
            )

            val facade = "com.example.probe.TopLevelTestKt"
            val scope = "com.example.probe.ScopeTest"
            assertContains(lines, "1\t$facade\t")
            assertContains(lines, "2\tcom.example.probe.NestedJvmTest*Inner\t")
            assertContains(lines, "3\tcom.example.probe.CompanionTest\t")
            assertContains(lines, "4\t\t")
            assertContains(lines, "5\t$scope\t")
            assertContains(lines, "6\t$scope\t")
            assertContains(lines, "7\t$scope\t")
            assertContains(lines, "8\t$scope\t")
            assertContains(lines, "9\t$scope\t")
            assertContains(lines, "10\t$scope\t")
            assertContains(lines, "12\t$scope\t")
            assertContains(lines, "13\tcom.example.probe.KotestTest\t")
            assertContains(lines, "14\t$scope\t")
            assertContains(lines, "15\t$scope\t")
            assertContains(lines, "16\t\t")
            assertContains(lines, "17\t$facade\t")
            assertEquals(emptyList(), lines.filter { it.startsWith("17\t") && it != "17\t$facade\t" })
        } finally {
            directory.deleteRecursively()
        }
    }
}
