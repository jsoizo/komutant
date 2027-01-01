package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen

/** An expression has the origin of `?:`, `?.`, `&&`, or `||`, but not the structure that the supported Kotlin versions give it. */
internal class UnfamiliarShapeException(origin: IrStatementOrigin?) : Exception("Unfamiliar IR for $origin")

/** `a ?: b` and `a?.b` compile to `{ val tmp = a; when { tmp == null -> b or null; else -> … } }`. */
internal class NullOperator(
    val block: IrBlock,
    val left: IrExpression,
    val nullCheck: IrExpression,
    val whenNull: IrExpression,
    val whenNotNull: IrExpression,
)

internal fun IrElement.elvis(): NullOperator? = nullOperator(IrStatementOrigin.ELVIS)

internal fun IrElement.safeCall(): NullOperator? = nullOperator(IrStatementOrigin.SAFE_CALL)

private fun IrElement.nullOperator(origin: IrStatementOrigin): NullOperator? {
    if (this !is IrBlock || this.origin != origin) return null
    val variable = statements.firstOrNull() as? IrVariable
    val left = variable?.initializer ?: throw UnfamiliarShapeException(origin)
    val (nullBranch, elseBranch) = statements.drop(1).singleOrNull()?.ifAndElse() ?: throw UnfamiliarShapeException(origin)
    if (!nullBranch.condition.isNullCheckOf(variable)) throw UnfamiliarShapeException(origin)
    return NullOperator(this, left, nullBranch.condition, nullBranch.result, elseBranch.result)
}

internal fun MutationContext.isLeftOfNullOperator(expression: IrExpression): Boolean {
    val block = (parentOf(expression) as? IrVariable)?.let(::parentOf) ?: return false
    return (block.elvis() ?: block.safeCall())?.left === expression
}

/** Returns the `a ?: b` whose `b` is [expression], or whose `a` is a call with [expression] as an operand. */
internal fun MutationContext.elvisAround(expression: IrExpression): IrBlock? =
    elementsWithResultOf(parentOf(expression) as? IrFunctionAccessExpression ?: expression).firstNotNullOfOrNull { it.elvis() }
        ?.takeIf { expression === it.whenNull || parentOf(expression) === it.left }?.block

/** `a && b` compiles to `if (a) b else false`, and `a || b` to `if (a) true else b`. */
internal class LogicalOperator(
    val expression: IrWhen,
    val isAnd: Boolean,
    private val leftBranch: IrBranch,
    private val elseBranch: IrBranch,
) {
    private val rightBranch get() = if (isAnd) leftBranch else elseBranch

    /** Kotlin gives this constant the source range of an operand. */
    val shortCircuitResult: IrExpression get() = (if (isAnd) elseBranch else leftBranch).result

    var left: IrExpression
        get() = leftBranch.condition
        set(value) { leftBranch.condition = value }

    var right: IrExpression
        get() = rightBranch.result
        set(value) { rightBranch.result = value }
}

internal val IrWhen.isLogical get() = origin == IrStatementOrigin.ANDAND || origin == IrStatementOrigin.OROR

internal fun IrElement.logicalOperator(): LogicalOperator? {
    if (this !is IrWhen || !isLogical) return null
    val isAnd = origin == IrStatementOrigin.ANDAND
    val (leftBranch, elseBranch) = ifAndElse() ?: throw UnfamiliarShapeException(origin)
    return LogicalOperator(this, isAnd, leftBranch, elseBranch).also {
        if (!it.shortCircuitResult.isConstant(!isAnd)) throw UnfamiliarShapeException(origin)
    }
}

internal fun MutationContext.logicalOperatorAround(expression: IrExpression): LogicalOperator? =
    elementsWithResultOf(expression).firstNotNullOfOrNull { it.logicalOperator() }

/** The elements whose result can be the value of [expression]. */
private fun MutationContext.elementsWithResultOf(expression: IrExpression): Sequence<IrElement> =
    ancestorsOf(expression)
        .takeWhile { it !is IrFunctionAccessExpression && it !is IrReturn && it !is IrFunction }

private fun IrStatement.ifAndElse(): List<IrBranch>? =
    (this as? IrWhen)?.branches?.takeIf { it.size == 2 && it.last().condition.isConstant(true) }

private fun IrExpression.isNullCheckOf(variable: IrVariable): Boolean =
    this is IrCall && origin == IrStatementOrigin.EQEQ && arguments.size == 2 &&
        (arguments[0] as? IrGetValue)?.symbol == variable.symbol && arguments[1]?.isConstant(null) == true

private fun IrExpression.isConstant(value: Any?): Boolean = this is IrConst && this.value == value
