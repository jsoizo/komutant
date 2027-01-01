package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen

/** `a && b` compiles to `if (a) b else false`, and `a || b` to `if (a) true else b`. */
internal val IrWhen.isLogical get() = origin == IrStatementOrigin.ANDAND || origin == IrStatementOrigin.OROR
internal val IrWhen.isAnd get() = origin == IrStatementOrigin.ANDAND

internal val IrWhen.leftOperandBranch get() = branches.first()

/** Kotlin gives the generated result constant the source range of an operand. */
internal val IrWhen.shortCircuitBranch get() = if (isAnd) branches.last() else leftOperandBranch
private val IrWhen.rightOperandBranch get() = if (isAnd) leftOperandBranch else branches[1]

internal var IrWhen.leftOperand: IrExpression
    get() = leftOperandBranch.condition
    set(value) { leftOperandBranch.condition = value }

internal var IrWhen.rightOperand: IrExpression
    get() = rightOperandBranch.result
    set(value) { rightOperandBranch.result = value }

/** Returns null for the `||` of `1, 2 ->` and the `&&` of a guard, which are not in the source. */
internal fun MutationContext.logicalTokenOffset(expression: IrWhen): Int? {
    if (!expression.isLogical) return null
    val left = conditionRange(expression.leftOperand) ?: return null
    val right = conditionRange(expression.rightOperand) ?: return null
    return findLogicalToken(expression, left, right)
}

private fun MutationContext.findLogicalToken(expression: IrWhen, left: SourceRange, right: SourceRange): Int? =
    source.findToken(SourceRange(left.end, right.start), if (expression.isAnd) "&&" else "||")?.start

/** The IR range of `1, 2` covers only `1`, so this joins the ranges of the operands. */
internal fun MutationContext.conditionRange(condition: IrExpression): SourceRange? {
    if (condition !is IrWhen || !condition.isLogical) return source.rangeOf(condition)
    val left = conditionRange(condition.leftOperand) ?: return null
    val right = conditionRange(condition.rightOperand) ?: return null
    val isWritten = findLogicalToken(condition, left, right) != null
    return if (isWritten) source.rangeOf(condition) else SourceRange(left.start, right.end)
}

internal fun MutationBuilder.and(left: IrExpression, right: IrExpression): IrExpression =
    ir.irIfThenElse(ir.context.irBuiltIns.booleanType, left, right, ir.irFalse())

internal fun MutationBuilder.or(left: IrExpression, right: IrExpression): IrExpression =
    ir.irIfThenElse(ir.context.irBuiltIns.booleanType, left, ir.irTrue(), right)

internal fun MutationBuilder.not(operand: IrExpression): IrExpression =
    ir.irCall(ir.context.irBuiltIns.booleanNotSymbol).apply { arguments[0] = operand }
