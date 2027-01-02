package com.jsoizo.komutant.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.junit.jupiter.api.io.TempDir

@UsesTestPlugin
class UnfamiliarShapeTest {
    @TempDir lateinit var directory: File

    @Test
    fun skipsOnlyMutationsThatDependOnAnUnfamiliarShape() {
        val program =
            compile(
                directory,
                operators =
                    listOf(
                        "boundary",
                        "condition",
                        "logical-operand",
                        "negation",
                        "elvis",
                        "safe-call",
                        "boolean-literal",
                    ),
                jvm =
                    """
                    fun and(x: String?, y: Int) = if (x != null && y > 0) x.length else 0
                    fun reshapedAnd(x: String?, y: Int) = if (x != null && y > 0) x.length else 0
                    fun reshapedOr(x: String?, y: Int) = if (x == null || y > 0) 0 else x.length
                    fun reshapedElvis(x: String?) = if (x?.isEmpty() ?: true) 0 else x.length
                    fun reshapedSafeCall(x: String?) = if (x?.isEmpty() == false) x.length else 0
                    fun reshapedInBranch(x: String?, y: Int) = if (x != null) (if (y == 0 && y != 1) x.length else 1) else 2
                    fun main() {
                        fun results(f: (String?, Int) -> Int) = listOf(f(null, 0), f(null, 1), f("abc", 0), f("abc", 1))
                        println("and " + results(::and))
                        println("reshapedAnd " + results(::reshapedAnd))
                        println("reshapedOr " + results(::reshapedOr))
                        println("reshapedElvis " + listOf(reshapedElvis(null), reshapedElvis("abc")))
                        println("reshapedSafeCall " + listOf(reshapedSafeCall(null), reshapedSafeCall("abc")))
                        println("reshapedInBranch " + results(::reshapedInBranch))
                    }
                    """
                        .trimIndent(),
                plugin = testPlugin(directory, ReshapedOperatorsRegistrar::class),
            )

        program.assertMutantOutputs(
            original =
                listOf(
                    "and [0, 0, 0, 3]",
                    "reshapedAnd [0, 0, 0, 3]",
                    "reshapedOr [0, 0, 3, 0]",
                    "reshapedElvis [0, 3]",
                    "reshapedSafeCall [0, 3]",
                    "reshapedInBranch [2, 2, 3, 1]",
                ),
            ("x != null && y > 0" to "false") to listOf("and [0, 0, 0, 0]"),
            ("x != null && y > 0" to "x != null") to listOf("and [0, 0, 3, 3]"),
            ("y > 0" to "y >= 0") to listOf("and [0, 0, 3, 3]"),
            ("y > 0" to "y >= 0") to listOf("reshapedAnd [0, 0, 3, 3]"),
            ("y > 0" to "y >= 0") to listOf("reshapedOr [0, 0, 0, 0]"),
            ("x != null" to "false") to listOf("reshapedInBranch [2, 2, 2, 2]"),
        )
        assertEquals(
            listOf(
                "Jvm.kt:2:43", // x != null && y > 0
                "Jvm.kt:3:42", // x == null || y > 0
                "Jvm.kt:4:37", // x?.isEmpty() ?: true
                "Jvm.kt:4:40", // isEmpty() after ?.
                "Jvm.kt:4:53", // true
                "Jvm.kt:5:40", // x?.isEmpty() == false
                "Jvm.kt:5:43", // isEmpty() after ?.
                "Jvm.kt:5:56", // false
                "Jvm.kt:6:48", // x != null
                "Jvm.kt:6:64", // y == 0 && y != 1
                "Jvm.kt:6:74", // y != 1
            ),
            program.skippedMutations,
        )
    }

    @Test
    fun keepsMutationsNextToAnUnfamiliarShape() {
        val program =
            compile(
                directory,
                operators = listOf("condition", "boolean-literal", "loop-jump"),
                jvm =
                    """
                    fun same(value: Boolean) = value
                    fun nullable(value: Boolean): Boolean? = value
                    fun reshapedArgument(y: Int) = same(true) && y > 0
                    fun reshapedBranchLiteral(c: Boolean, y: Int) = (if (c) true else false) && y > 0
                    fun reshapedElvisArgument() = nullable(true) ?: false
                    fun reshapedCheck(x: String?, y: Int): Int {
                        if (x == null) return 0
                        return if (y > 0 && y < 9) 1 else 2
                    }
                    fun reshapedLoop(y: Int): List<Int> {
                        val seen = mutableListOf<Int>()
                        for (i in listOf(1, 2, 3)) {
                            if (i == 2) continue
                            seen.add(i)
                        }
                        return if (y > 0 && y < 9) seen else emptyList()
                    }
                    fun reshapedWhen(a: Boolean?) = when (a) {
                        true, null -> 1
                        false -> 2
                    }
                    fun main() {
                        println("argument " + reshapedArgument(1))
                        println("branch " + listOf(reshapedBranchLiteral(true, 1), reshapedBranchLiteral(false, 1)))
                        println("elvisArg " + reshapedElvisArgument())
                        println("check " + listOf(reshapedCheck(null, 1), reshapedCheck("abc", 1)))
                        println("loop " + reshapedLoop(1))
                        println("when " + listOf("a", null, "").map { reshapedWhen(it?.isNotEmpty()) })
                    }
                    """
                        .trimIndent(),
                plugin = testPlugin(directory, ReshapedOperatorsRegistrar::class),
            )

        program.assertMutantOutputs(
            original =
                listOf(
                    "argument true",
                    "branch [true, false]",
                    "elvisArg true",
                    "check [0, 1]",
                    "loop [1, 3]",
                    "when [1, 1, 2]",
                ),
            ("true" to "false") to listOf("argument false"),
            ("c" to "false") to listOf("branch [false, false]"),
            ("c" to "true") to listOf("branch [true, true]"),
            ("true" to "false") to listOf("branch [false, false]"),
            ("false" to "true") to listOf("branch [true, true]"),
            ("true" to "false") to listOf("elvisArg false"),
            ("x == null" to "false") to listOf("check [1, 1]"),
            ("i == 2" to "false") to listOf("loop [1, 2, 3]"),
            ("continue" to "break") to listOf("loop [1]"),
            ("true" to "false") to listOf("branch [false, false]"),
            ("false" to "true") to listOf("branch [true, true]"),
        )
        assertEquals(
            listOf(
                "Jvm.kt:5:49", // false in `?: false`
                "Jvm.kt:8:16", // y > 0 && y < 9
                "Jvm.kt:16:16", // y > 0 && y < 9
                "Jvm.kt:19:5", // The `true` in `true, null`
            ),
            program.skippedMutations,
        )
    }

    @Test
    fun recordsEveryLineOfASkippedMutation() {
        compile(
            directory,
            operators = listOf("condition", "logical-operand", "elvis"),
            jvm =
                """
                fun reshapedAnd(x: String?, y: Int, z: Int) =
                    if (
                        x != null &&
                            y > 0 &&
                            z > 0
                    ) x.length else 0
                fun reshapedElvis(x: Int?) =
                    x
                        ?: 0
                """
                    .trimIndent(),
            plugin = testPlugin(directory, ReshapedOperatorsRegistrar::class),
        )

        val skipped =
            Json.parseToJsonElement(directory.resolve("manifest.json").readText())
                .jsonObject
                .getValue("skippedMutations")
                .jsonArray
                .map { it.jsonObject }
        assertEquals(
            listOf(
                "3" to "5", // x != null && y > 0 && z > 0
                "3" to "4", // x != null && y > 0
                "8" to "9", // x ?: 0
            ),
            skipped.map { it.text("line") to it["endLine"]?.jsonPrimitive?.content },
        )
    }
}

class ReshapedOperatorsRegistrar : TestOperatorsRegistrar(previousPlugin = reshapeOperators, nextPlugin = forgetOrigins)

/** Compiles the operators in functions named `reshaped…` to other structures with the same behavior. */
private val reshapeOperators = transformReshapedFunctions { ir ->
    object : IrElementTransformerVoid() {
        override fun visitWhen(expression: IrWhen): IrExpression {
            expression.transformChildrenVoid()
            if (expression.origin == IrStatementOrigin.ANDAND || expression.origin == IrStatementOrigin.OROR) {
                ir.invert(expression)
            }
            return expression
        }

        override fun visitBlock(expression: IrBlock): IrExpression {
            expression.transformChildrenVoid()
            when (expression.origin) {
                IrStatementOrigin.ELVIS ->
                    expression.statements +=
                        ir.irBlock(resultType = expression.type) {
                            +expression.statements.removeAt(expression.statements.lastIndex)
                        }
                IrStatementOrigin.SAFE_CALL -> ir.invert(expression.statements.last() as IrWhen)
            }
            return expression
        }
    }
}

/** The JVM backend rejects a `&&` or `||` with another structure. */
private val forgetOrigins = transformReshapedFunctions {
    object : IrElementTransformerVoid() {
        override fun visitWhen(expression: IrWhen): IrExpression {
            expression.transformChildrenVoid()
            return expression.apply { origin = null }
        }
    }
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun transformReshapedFunctions(transformer: (DeclarationIrBuilder) -> IrElementTransformerVoid) =
    object : IrGenerationExtension {
        override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
            moduleFragment.files
                .flatMap { it.declarations }
                .filterIsInstance<IrSimpleFunction>()
                .filter { it.name.asString().startsWith("reshaped") }
                .forEach { it.transformChildrenVoid(transformer(DeclarationIrBuilder(pluginContext, it.symbol))) }
        }
    }

private fun DeclarationIrBuilder.invert(conditional: IrWhen) {
    val (first, last) = conditional.branches.toList()
    val negated = irCall(context.irBuiltIns.booleanNotSymbol).apply { arguments[0] = first.condition }
    conditional.branches.clear()
    conditional.branches += listOf(irBranch(negated, last.result), irElseBranch(first.result))
}
