package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable

/** An exhaustive `when` without `else` ends in a generated call that throws. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun MutationContext.throwsWithoutMatch(conditional: IrWhen): Boolean {
    val lastCall = conditional.branches.last().result as? IrCall ?: return false
    return lastCall.symbol == builtIns.noWhenBranchMatchedExceptionSymbol ||
        lastCall.symbol.owner.fqNameWhenAvailable?.asString() == "kotlin.internal.throwNoWhenBranchMatchedException"
}
