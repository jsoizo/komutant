package com.jsoizo.komutant.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

class BooleanReturnMutationTest {
    @TempDir lateinit var directory: File

    @Test
    fun mutatesComputedFunctionResultsButNotExcludedResults() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        import kotlin.contracts.ExperimentalContracts
                        import kotlin.contracts.contract

                        const val ENABLED = true
                        fun expression(a: Boolean): Boolean = !a
                        fun explicit(a: Boolean): Boolean { return a && true }
                        fun branches(a: Boolean): Boolean { if (a) return a else return !a }
                        fun local(a: Boolean): Boolean {
                            fun nested() = a
                            return nested()
                        }
                        fun constantReference(): Boolean = ENABLED
                        fun nullable(value: Boolean?): Boolean? = value
                        fun literal(): Boolean = true
                        fun integer(): Int = 1
                        fun never(): Boolean = error("never")
                        fun lambda() = { x: Boolean -> x }
                        fun anonymous() = fun(x: Boolean): Boolean { return x }
                        val property = true
                        val initialized: Boolean = 1 < 2
                        val getter: Boolean get() = property
                        tailrec fun tailrecResult(a: Boolean): Boolean = if (a) true else tailrecResult(true)
                        @OptIn(ExperimentalContracts::class)
                        fun withContract(a: Any?): Boolean {
                            contract { returns(true) implies (a is String) }
                            return a is String
                        }
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf(
                "!a" to "true",
                "!a" to "false",
                "a && true" to "true",
                "a && true" to "false",
                "a" to "true",
                "a" to "false",
                "!a" to "true",
                "!a" to "false",
                "a" to "true",
                "a" to "false",
                "nested()" to "true",
                "nested()" to "false",
                "ENABLED" to "false",
            ),
            manifest.changes(),
        )
        assertEquals(setOf("BooleanReturn"), manifest.map { it.text("mutatorName") }.toSet())
        assertEquals(
            listOf(5, 5, 6, 6, 7, 7, 7, 7, 9, 9, 10, 10, 12),
            manifest.map { it.text("line").toInt() },
        )
    }

    @Test
    fun replacesAConstantReferenceOnlyWithTheOtherValue() {
        val program =
            compile(
                directory,
                operators = listOf("boolean-return"),
                jvm =
                    """
                    const val ENABLED = true
                    object Flags { const val DEBUG = false }
                    fun enabled(): Boolean = ENABLED
                    fun debug(): Boolean { return Flags.DEBUG }
                    fun main() { println(enabled()); println(debug()) }
                    """
                        .trimIndent(),
            )

        assertEquals(listOf("ENABLED" to "false", "Flags.DEBUG" to "true"), program.manifest.changes())
        assertEquals(
            listOf(listOf("false", "false"), listOf("true", "true")),
            program.manifest.map { program.run(it.id).output },
        )
    }

    @Test
    fun isEnabledByDefaultAndCanBeExcluded() {
        val source = "fun enabled(value: Boolean): Boolean = value"
        val default = compile(directory.resolve("default").apply { mkdirs() }, jvm = source).manifest
        val excluded =
            compile(
                    directory.resolve("excluded").apply { mkdirs() },
                    excludedOperators = listOf("boolean-return"),
                    jvm = source,
                )
                .manifest

        assertEquals(
            listOf("true", "false"),
            default.filter { it.text("mutatorName") == "BooleanReturn" }.map { it.text("replacement") },
        )
        assertEquals(emptyList(), excluded.filter { it.text("mutatorName") == "BooleanReturn" })
    }

    @Test
    fun supportsMemberExtensionInlineSuspendAndOperatorFunctions() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        class BooleanMethods {
                            fun member(value: Boolean): Boolean = value
                            inline fun inline(value: Boolean): Boolean = value
                            suspend fun suspended(value: Boolean): Boolean = value
                            operator fun invoke(value: Boolean): Boolean = value
                        }
                        fun Boolean.extension(): Boolean = this
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf("value", "value", "value", "value", "this").flatMap { original ->
                listOf(original to "true", original to "false")
            },
            manifest.changes(),
        )
    }

    @Test
    fun evaluatesReturnedExpressionOnceAndDoesNotSelectWhenItThrows() {
        val program =
            compile(
                directory,
                operators = listOf("boolean-return"),
                jvm =
                    """
                    var evaluations = 0
                    fun computed(): Boolean = evaluate()
                    fun evaluate(): Boolean { evaluations++; return true }
                    fun fail(): Boolean { throw IllegalStateException("boom") }
                    fun throwing(): Boolean = fail()
                    fun main() {
                        try { println("value ${'$'}{computed()}") } finally { println("evaluations ${'$'}evaluations") }
                        try { throwing() } catch (failure: IllegalStateException) { println(failure.message) }
                    }
                    """
                        .trimIndent(),
            )

        assertEquals(listOf("value true", "evaluations 1", "boom"), program.run(null).output)
        val baseline = program.run(0)
        assertEquals(listOf("value true", "evaluations 1", "boom"), baseline.output)
        val returnMutants = program.manifest.filter { it.text("original") == "evaluate()" }
        assertEquals(2, returnMutants.size)
        assertEquals(returnMutants.map { it.id }.toSet(), baseline.hits)
        returnMutants.forEach { mutant ->
            assertEquals(
                listOf("value ${mutant.text("replacement")}", "evaluations 1", "boom"),
                program.run(mutant.id).output,
            )
        }
        val throwingMutants = program.manifest.filter { it.text("original") == "fail()" }
        assertEquals(2, throwingMutants.size)
        throwingMutants.forEach { mutant ->
            val run = program.run(mutant.id)
            assertEquals(baseline.output, run.output)
            assertEquals(emptySet(), run.hits)
        }
    }

    @Test
    fun preservesTailrecExecutionAndDoesNotDuplicateBooleanLiterals() {
        val tailrec =
            compile(
                directory.resolve("tailrec").apply { mkdirs() },
                operators = listOf("boolean-return"),
                jvm =
                    """
                    tailrec fun countDown(remaining: Int): Boolean = if (remaining == 0) true else countDown(remaining - 1)
                    fun main() { println(countDown(200_000)) }
                    """
                        .trimIndent(),
            )
        assertEquals(emptyList(), tailrec.manifest)
        assertEquals(listOf("true"), tailrec.run(0).output)

        val literals =
            compile(
                    directory.resolve("literals").apply { mkdirs() },
                    operators = listOf("boolean-literal", "boolean-return"),
                    jvm = "fun choose(value: Boolean): Boolean = if (value) true else value",
                )
                .manifest
        assertEquals(1, literals.count { it.text("original") == "true" && it.text("mutatorName") == "BooleanLiteral" })
        assertEquals(
            2,
            literals.count {
                it.text("original") == "if (value) true else value" && it.text("mutatorName") == "BooleanReturn"
            },
        )
    }

    @Test
    fun mutatesResultsContainingLambdasAndSkipsLambdaReturns() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        fun anyPositive(xs: List<Int>): Boolean = xs.any { it > 0 }
                        fun viaRun(a: Int): Boolean = run { a > 0 }
                        fun labeled(): Boolean = run { return@run true }
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf(
                "xs.any { it > 0 }" to "true",
                "xs.any { it > 0 }" to "false",
                "run { a > 0 }" to "true",
                "run { a > 0 }" to "false",
                "run { return@run true }" to "true",
                "run { return@run true }" to "false",
            ),
            manifest.changes(),
        )
    }

    @Test
    fun mutatesReturnsToNamedFunctionsInsideInlineLambdas() {
        val program =
            compile(
                directory,
                operators = listOf("boolean-return"),
                jvm =
                    """
                    fun nested(value: Boolean): Boolean = run {
                        fun inner(): Boolean = !value
                        inner()
                    }
                    fun nonLocal(value: Boolean): Boolean {
                        run { return value }
                    }
                    fun main() {
                        println(nested(true))
                        println(nonLocal(true))
                    }
                    """
                        .trimIndent(),
            )

        assertEquals(listOf("false", "true"), program.run(0).output)
        val nested = program.manifest.filter { it.text("original") == "!value" }
        val nonLocal = program.manifest.filter { it.text("original") == "value" }
        assertEquals(listOf("true", "false"), nested.map { it.text("replacement") })
        assertEquals(listOf("true", "false"), nonLocal.map { it.text("replacement") })
        for (mutant in nested) {
            assertEquals(listOf(mutant.text("replacement"), "true"), program.run(mutant.id).output)
        }
        for (mutant in nonLocal) {
            assertEquals(listOf("false", mutant.text("replacement")), program.run(mutant.id).output)
        }
    }

    @Test
    fun mutatesReturnedExpressionsContainingWrittenLocalFunctions() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        fun outer(flag: Boolean, value: Boolean): Boolean = if (flag) {
                            fun inner(): Boolean = value
                            inner()
                        } else {
                            value
                        }
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf(
                "if (flag) {\n    fun inner(): Boolean = value\n    inner()\n} else {\n    value\n}" to "true",
                "if (flag) {\n    fun inner(): Boolean = value\n    inner()\n} else {\n    value\n}" to "false",
                "value" to "true",
                "value" to "false",
            ),
            manifest.changes(),
        )
    }

    @Test
    fun skipsFalseLiteralsAndNullableResultsWithNonNullExpressions() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        fun literalFalse(): Boolean = false
                        fun nullableResult(value: Boolean): Boolean? = value
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(emptyList(), manifest.changes())
    }

    @Test
    fun doesNotConfuseStringContentWithLabeledReturns() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    jvm =
                        """
                        fun hasMarker(): Boolean = "return@run".isNotEmpty()
                        fun labeled(): Boolean = run { return@run hasMarker() }
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf(
                """"return@run".isNotEmpty()""" to "true",
                """"return@run".isNotEmpty()""" to "false",
                "run { return@run hasMarker() }" to "true",
                "run { return@run hasMarker() }" to "false",
            ),
            manifest.changes(),
        )
    }

    @Test
    @UsesTestPlugin
    fun keepsContractReturnsWhenRequiredCodeSkippingIsDisabled() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("boolean-return"),
                    plugin = testPlugin(directory.resolve("plugin"), RequiredCodeRegistrar::class),
                    jvm =
                        """
                        import kotlin.contracts.ExperimentalContracts
                        import kotlin.contracts.contract

                        @OptIn(ExperimentalContracts::class)
                        fun isText(value: Any?): Boolean {
                            contract { returns(true) implies (value is String) }
                            return value is String
                        }
                        """
                            .trimIndent(),
                )
                .manifest

        assertEquals(
            listOf("value is String" to "true", "value is String" to "false"),
            manifest.changes(),
        )
    }

    @Test
    fun selectedOperatorsHaveStableEmbeddingOrderRegardlessOfInputOrder() {
        val source =
            """
            fun check(value: Int): Boolean = value < 0
            fun main() {
                println("below ${'$'}{check(-1)}")
                println("at ${'$'}{check(0)}")
                println("above ${'$'}{check(1)}")
            }
            """
                .trimIndent()
        val forward =
            compile(
                directory.resolve("forward").apply { mkdirs() },
                operators = listOf("boundary", "boolean-return"),
                jvm = source,
            )
        val reverse =
            compile(
                directory.resolve("reverse").apply { mkdirs() },
                operators = listOf("boolean-return", "boundary"),
                jvm = source,
            )

        assertEquals(forward.manifest.map { it - "id" }, reverse.manifest.map { it - "id" })
        for (program in listOf(forward, reverse)) {
            program.assertMutantOutputs(
                listOf("below true", "at false", "above false"),
                ("value < 0" to "value <= 0") to listOf("at true"),
                ("value < 0" to "true") to listOf("at true", "above true"),
                ("value < 0" to "false") to listOf("below false"),
            )
        }
    }
}
