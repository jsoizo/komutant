package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.junit.jupiter.api.io.TempDir

class EmbeddedMutantsTest {
    @TempDir lateinit var directory: File

    @Test
    fun leavesOutOnlyExcludedOperators() {
        val manifest =
            compile(
                    directory,
                    excludedOperators = listOf("arithmetic", "boolean-return"),
                    jvm = "fun f(a: Int, b: Int) = a + b < 0",
                )
                .manifest

        assertEquals(listOf("a + b < 0" to "a + b <= 0"), manifest.changes())
    }

    @Test
    fun leavesOutExcludedOperatorsFromTheSelectedOnes() {
        val manifest =
            compile(
                    directory,
                    operators = listOf("arithmetic", "boundary"),
                    excludedOperators = listOf("arithmetic"),
                    jvm = "fun f(a: Int, b: Int) = a + b < 0 || a == b",
                )
                .manifest

        assertEquals(listOf("a + b < 0" to "a + b <= 0"), manifest.changes())
    }

    @Test
    @UsesTestPlugin
    fun selectsEachOfSeveralMutantsOnOneExpression() {
        val program =
            compile(
                directory,
                jvm =
                    """
                    fun less(name: String, a: () -> Int, b: () -> Int): String = name + (a() < b())
                    fun main() {
                        val evaluated = mutableListOf<String>()
                        fun seen(name: String, value: Int): Int { evaluated += name; return value }
                        println(less("below ", { seen("a", 1) }, { seen("b", 2) }))
                        println(less("equal ", { seen("c", 2) }, { seen("d", 2) }))
                        println(less("above ", { seen("e", 3) }, { seen("f", 2) }))
                        println("evaluated " + evaluated.joinToString(""))
                    }
                    """
                        .trimIndent(),
                plugin = testPlugin(directory, SeveralMutantsRegistrar::class),
            )

        fun output(below: Boolean, equal: Boolean, above: Boolean) =
            listOf("below $below", "equal $equal", "above $above", "evaluated abcdef")

        assertEquals(output(below = true, equal = false, above = false), program.run(mutationId = 0).output)
        assertEquals(
            listOf(
                "b() < a()" to output(below = false, equal = false, above = true),
                "a() <= b()" to output(below = true, equal = true, above = false),
                "false" to output(below = false, equal = false, above = false),
            ),
            program.manifest.map { it.text("replacement") to program.run(it.id).output },
        )
    }

    @Test
    @UsesTestPlugin
    fun wrapsTheResultOfMutantsWithALaterSourceRange() {
        val program =
            compile(
                directory,
                jvm =
                    """
                    fun check(value: Int): Boolean = value < 0
                    fun main() {
                        println("below " + check(-1))
                        println("at " + check(0))
                        println("above " + check(1))
                    }
                    """
                        .trimIndent(),
                plugin = testPlugin(directory, LaterRangeRegistrar::class),
            )

        program.assertMutantOutputs(
            listOf("below true", "at false", "above false"),
            ("value < 0" to "true") to listOf("at true", "above true"),
            ("value < 0" to "false") to listOf("below false"),
            ("< 0" to "<= 0") to listOf("at true"),
        )
    }
}

private val swapOperands =
    lessOperator("b() < a()") { call ->
        Rewrite.ChangeCall(call, builtIns.greaterFunByOperandType.getValue(builtIns.intClass))
    }

private val alwaysFalse =
    lessOperator("false") { call -> Rewrite.UseConstant(call, constant = false, storesTarget = false) }

private fun lessOperator(replacement: String, rewrite: MutationContext.(call: IrCall) -> Rewrite) =
    MutantFinder { expression ->
        if (expression is IrCall && expression.origin == IrStatementOrigin.LT) {
            listOf(
                Mutant(
                    MutatorName.EqualityOperator,
                    checkNotNull(source.rangeOf(expression)),
                    replacement,
                    rewrite(expression),
                ),
            )
        } else {
            emptyList()
        }
    }

class SeveralMutantsRegistrar : TestOperatorsRegistrar(listOf(swapOperands, boundaryOperator, alwaysFalse))

private val boundaryWithoutLeftOperand = MutantFinder { expression ->
    boundaryOperator.find(this, expression).filterIsInstance<Mutant>().map {
        val left = "value "
        Mutant(
            it.mutatorName,
            it.range.copy(start = it.range.start + left.length),
            it.replacement.removePrefix(left),
            it.rewrite,
        )
    }
}

class LaterRangeRegistrar : TestOperatorsRegistrar(listOf(boundaryWithoutLeftOperand, booleanReturnOperator))
