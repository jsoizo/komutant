package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal val elvisOperator =
    MutantFinder(
        find = { expression -> listOfNotNull(elvisMutant(expression)) },
    )

private fun MutationContext.elvisMutant(expression: IrExpression): Mutant? {
    val elvis = expression.elvis() ?: return null
    val range = source.rangeOf(expression) ?: return null
    val right = source.textAfterToken(range.copy(start = elvis.left.endOffset), "?:") ?: return null
    return Mutant(MutatorName.LogicalOperator, range, right, Rewrite.FixCondition(elvis.nullCheck, value = true))
}
