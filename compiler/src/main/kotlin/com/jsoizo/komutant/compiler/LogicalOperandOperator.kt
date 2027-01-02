package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal val logicalOperandOperator =
    MutantFinder(
        find = { expression -> logicalOperandMutants(expression) },
    )

private fun MutationContext.logicalOperandMutants(expression: IrExpression): List<Finding> {
    val operator = expression.logicalOperator() ?: return emptyList()
    val token = logicalTokenOffset(operator) ?: return emptyList()
    val range = source.rangeOf(expression) ?: return emptyList()
    val left = source.rangeOf(operator.left) ?: return emptyList()
    val right = source.rangeOf(operator.right) ?: return emptyList()

    fun operandText(operand: SourceRange, searchedForParenthesis: SourceRange) =
        if (source.findToken(searchedForParenthesis, "(") == null) source.textOf(operand)
        else "(${source.textOf(operand)})"

    val leftText = operandText(left, SourceRange(range.start, left.start))
    val rightText = operandText(right, SourceRange(token, right.start))
    val keepLeft =
        Mutant(MutatorName.LogicalOperator, range, leftText, Rewrite.OmitOperand(operator, omitsLeft = false))
    val keepRight =
        Mutant(MutatorName.LogicalOperator, range, rightText, Rewrite.OmitOperand(operator, omitsLeft = true))
    return listOf(keepLeft to operator.right, keepRight to operator.left)
        .flatMap { (mutant, omitted) ->
            undecidedIfUnfamiliar(expression) {
                listOf(mutant).filterNot { breaksSmartCast(omitted, outcome = operator.isAnd) }
            }
        }
        .distinctBy { (it as? Mutant)?.replacement }
}
