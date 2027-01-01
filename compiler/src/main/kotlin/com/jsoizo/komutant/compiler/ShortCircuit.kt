package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.expressions.IrExpression

/** Returns null for the `||` of `1, 2 ->` and the `&&` of a guard, which are not in the source. */
internal fun MutationContext.logicalTokenOffset(operator: LogicalOperator): Int? {
    val left = conditionRange(operator.left) ?: return null
    val right = conditionRange(operator.right) ?: return null
    return findLogicalToken(operator, left, right)
}

private fun MutationContext.findLogicalToken(operator: LogicalOperator, left: SourceRange, right: SourceRange): Int? =
    source.findToken(SourceRange(left.end, right.start), if (operator.isAnd) "&&" else "||")?.start

/** The IR range of `1, 2` covers only `1`, so this joins the ranges of the operands. */
internal fun MutationContext.conditionRange(condition: IrExpression): SourceRange? {
    val operator = condition.logicalOperator() ?: return source.rangeOf(condition)
    val left = conditionRange(operator.left) ?: return null
    val right = conditionRange(operator.right) ?: return null
    val isWritten = findLogicalToken(operator, left, right) != null
    return if (isWritten) source.rangeOf(condition) else SourceRange(left.start, right.end)
}
