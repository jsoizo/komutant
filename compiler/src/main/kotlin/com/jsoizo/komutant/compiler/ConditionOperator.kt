package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen

internal val conditionOperator = MutantFinder(
    find = { expression ->
        listOf(false, true).flatMap { fixed ->
            undecidedIfUnfamiliar(expression) { listOfNotNull(conditionMutant(expression, fixed)) }
        }
    },
)

private fun MutationContext.conditionMutant(condition: IrExpression, fixed: Boolean): Mutant? {
    val branch = parentOf(condition) as? IrBranch ?: return null
    if (branch is IrElseBranch || branch.condition !== condition) return null
    val conditional = parentOf(branch) as? IrWhen ?: return null
    val canBeFixed = when (conditional.origin) {
        IrStatementOrigin.IF -> !fixed || branch !== conditional.branches.last()
        IrStatementOrigin.WHEN -> !fixed && !throwsWithoutMatch(conditional)
        else -> false
    }
    val isUnchanged = (condition as? IrConst)?.value == fixed
    if (!canBeFixed || isUnchanged || breaksSmartCast(condition, fixed)) return null

    val range = conditionRange(condition) ?: return null
    return Mutant(MutatorName.ConditionalExpression, range, fixed.toString()) { current ->
        if (fixed) or(current, select()) else and(current, not(select()))
    }
}
