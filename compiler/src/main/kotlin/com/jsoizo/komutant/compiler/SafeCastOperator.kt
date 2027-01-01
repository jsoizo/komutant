package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall

internal val safeCastOperator = MutantFinder(
    find = { expression -> listOfNotNull((expression as? IrTypeOperatorCall)?.let(::safeCastMutant)) },
)

private fun MutationContext.safeCastMutant(cast: IrTypeOperatorCall): Mutant? {
    if (cast.operator != IrTypeOperator.SAFE_CAST || isLeftOfNullOperator(cast)) return null
    val range = source.rangeOf(cast) ?: return null
    return Mutant(MutatorName.SafeCast, range, "null", Rewrite.UseConstant(cast, constant = null, storesTarget = true))
}
