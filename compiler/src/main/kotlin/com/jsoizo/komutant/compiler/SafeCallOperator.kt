package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal val safeCallOperator =
    MutantFinder(
        find = { expression -> listOfNotNull(safeCallMutant(expression)) },
    )

private fun MutationContext.safeCallMutant(expression: IrExpression): Mutant? {
    val safeCall = expression.safeCall() ?: return null
    if (isLeftOfNullOperator(expression)) return null
    val range = source.rangeOf(expression) ?: return null
    return Mutant(MutatorName.OptionalChaining, range, "null", Rewrite.FixCondition(safeCall.nullCheck, value = true))
}
