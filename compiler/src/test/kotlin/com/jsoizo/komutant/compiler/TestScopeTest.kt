package com.jsoizo.komutant.compiler

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class TestScopeTest {
    @Test
    fun recordsTheOwnersOfEverySourceFunction() {
        val directory = Files.createTempDirectory("test-scope").toFile()
        try {
            val lines =
                compileTestScope(
                    directory,
                    mainSource =
                        """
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
                        """
                            .trimIndent(),
                    testSource =
                        """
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

                        open class BaseTest {
                            open fun shared() = hit(21)
                            fun lambda() = run { hit(22) }
                        }
                        class ChildTest : BaseTest()
                        class OverridingTest : BaseTest() {
                            override fun shared() = hit(23)
                        }
                        open class BaseShape { init { run { hit(24) } } }
                        class ShapeChild : BaseShape()

                        val noScope = hit(16)
                        val accessorOutside = ScopeTest().accessor
                        val inherited = ChildTest().shared()
                        val inheritedLambda = ChildTest().lambda()
                        val overridden = OverridingTest().shared()
                        val inheritedInitializer = ShapeChild()
                        val inheritedFromAnotherPackage = external.ExternalTest().shared()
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
                        """
                            .trimIndent(),
                    additionalTestSources =
                        mapOf(
                            "ExternalTest.kt" to
                                """
                                package external

                                class ExternalTest : com.example.probe.BaseTest()
                                """
                                    .trimIndent(),
                        ),
                )
            val owners =
                lines.groupBy({ it.substringBefore('\t').toInt() }, { it.split('\t')[1] }).mapValues { (_, owners) ->
                    owners.toSet()
                }

            val facade = "com.example.probe.TopLevelTestKt"
            val scope = "com.example.probe.ScopeTest"
            val fromMain = setOf(facade, scope)
            assertEquals(setOf(facade), owners[1])
            assertEquals(setOf(facade, "com.example.probe.NestedJvmTest*Inner"), owners[2])
            assertEquals(setOf(facade, "com.example.probe.CompanionTest"), owners[3])
            assertEquals(setOf(""), owners[4])
            assertEquals(fromMain, owners[5])
            assertEquals(fromMain, owners[6])
            assertEquals(fromMain, owners[7])
            assertEquals(fromMain, owners[8])
            assertEquals(fromMain, owners[9])
            assertEquals(fromMain, owners[10])
            assertEquals(fromMain, owners[12])
            assertEquals(setOf(facade, "com.example.probe.KotestTest"), owners[13])
            assertEquals(fromMain, owners[14])
            assertEquals(fromMain, owners[15])
            assertEquals(setOf(""), owners[16])
            assertEquals(setOf(facade), owners[17])
            // An inherited function runs on behalf of the subclass, an overridden one does not.
            val baseAndChildren =
                setOf("com.example.probe.BaseTest", "com.example.probe.ChildTest", "external.ExternalTest")
            assertEquals(baseAndChildren, owners[21])
            assertEquals(baseAndChildren + "com.example.probe.OverridingTest", owners[22])
            assertEquals(setOf("com.example.probe.OverridingTest"), owners[23])
            assertEquals(setOf("com.example.probe.BaseShape", "com.example.probe.ShapeChild"), owners[24])
            assertEquals(setOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13, 14, 15, 16, 17, 21, 22, 23, 24), owners.keys)
        } finally {
            directory.deleteRecursively()
        }
    }
}
