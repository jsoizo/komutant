package com.jsoizo.mutation.compiler

import com.jsoizo.mutation.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrWhen

internal val logicalOperandOperator = MutantFinder(
    enabledByDefault = true,
    find = { expression -> (expression as? IrWhen)?.let(::logicalOperandMutants).orEmpty() },
)

private fun MutationContext.logicalOperandMutants(expression: IrWhen): List<Mutant> {
    val token = logicalTokenOffset(expression) ?: return emptyList()
    val range = rangeOf(expression) ?: return emptyList()
    val left = rangeOf(expression.leftOperand) ?: return emptyList()
    val right = rangeOf(expression.rightOperand) ?: return emptyList()

    fun operandText(operand: SourceRange, searchedForParenthesis: SourceRange) =
        if (findToken(searchedForParenthesis, "(") == null) textOf(operand) else "(${textOf(operand)})"

    val keepLeft = Mutant(MutatorName.LogicalOperator, range, operandText(left, SourceRange(range.start, left.start))) { current ->
        val operand = expression.rightOperand
        expression.rightOperand = if (expression.isAnd) or(select(), operand) else and(not(select()), operand)
        current
    }
    val keepRight = Mutant(MutatorName.LogicalOperator, range, operandText(right, SourceRange(token, right.start))) { current ->
        val operand = expression.leftOperand
        expression.leftOperand = if (expression.isAnd) or(operand, select()) else and(operand, not(select()))
        current
    }
    return listOfNotNull(
        keepLeft.takeUnless { breaksSmartCast(expression.rightOperand, outcome = expression.isAnd) },
        keepRight.takeUnless { breaksSmartCast(expression.leftOperand, outcome = expression.isAnd) },
    ).distinctBy { it.replacement }
}
