package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal val logicalOperandOperator = MutantFinder(
    find = { expression -> logicalOperandMutants(expression) },
)

private fun MutationContext.logicalOperandMutants(expression: IrExpression): List<Finding> {
    val operator = expression.logicalOperator() ?: return emptyList()
    val token = logicalTokenOffset(operator) ?: return emptyList()
    val range = source.rangeOf(expression) ?: return emptyList()
    val left = source.rangeOf(operator.left) ?: return emptyList()
    val right = source.rangeOf(operator.right) ?: return emptyList()

    fun operandText(operand: SourceRange, searchedForParenthesis: SourceRange) =
        if (source.findToken(searchedForParenthesis, "(") == null) source.textOf(operand) else "(${source.textOf(operand)})"

    val keepLeft = Mutant(MutatorName.LogicalOperator, range, operandText(left, SourceRange(range.start, left.start))) { current ->
        val operand = operator.right
        operator.right = if (operator.isAnd) or(select(), operand) else and(not(select()), operand)
        current
    }
    val keepRight = Mutant(MutatorName.LogicalOperator, range, operandText(right, SourceRange(token, right.start))) { current ->
        val operand = operator.left
        operator.left = if (operator.isAnd) or(operand, select()) else and(operand, not(select()))
        current
    }
    return listOf(keepLeft to operator.right, keepRight to operator.left).flatMap { (mutant, omitted) ->
        undecidedIfUnfamiliar(expression) { listOf(mutant).filterNot { breaksSmartCast(omitted, outcome = operator.isAnd) } }
    }.distinctBy { (it as? Mutant)?.replacement }
}
