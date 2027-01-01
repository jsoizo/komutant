package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.util.isNullable

internal val booleanLiteralOperator = MutantFinder(
    find = { expression -> listOfNotNull((expression as? IrConst)?.let(::booleanLiteralMutant)) },
)

private fun MutationContext.booleanLiteralMutant(literal: IrConst): Mutant? {
    val value = literal.value as? Boolean ?: return null
    val range = source.rangeOf(literal) ?: return null
    // A reference to a `const val` is a constant with the range of the reference
    if (source.textOf(range) != "$value" || !isWrittenOperand(literal) || isPartOfRequiredCheck(literal, value)) return null

    return Mutant(MutatorName.BooleanLiteral, range, "${!value}") { current ->
        ir.irIfThenElse(literal.type, select(), if (value) ir.irFalse() else ir.irTrue(), current)
    }
}

private fun MutationContext.isWrittenOperand(literal: IrConst): Boolean = when (val parent = parentOf(literal)) {
    // A function can end with `while (true)` without a return, so leaving the loop is undefined behavior on Native
    is IrLoop -> parent.condition !== literal || literal.value == false
    is IrBranch -> {
        val operator = logicalOperatorOf(parent)
        when {
            parent.result === literal -> literal !== operator?.shortCircuitResult
            parent.condition === literal -> literal === operator?.left && !isConditionOfExhaustiveWhen(literal)
            else -> false
        }
    }
    is IrCall -> !isConditionOfExhaustiveWhen(parent)
    else -> true
}

private fun MutationContext.isConditionOfExhaustiveWhen(element: IrElement): Boolean {
    val parent = parentOf(element) ?: return false
    return when {
        parent is IrCall && parent.symbol == builtIns.booleanNotSymbol -> isConditionOfExhaustiveWhen(parent)
        parent is IrContainerExpression && parent.statements.lastOrNull() === element -> isConditionOfExhaustiveWhen(parent)
        parent is IrBranch -> {
            val conditional = parentOf(parent) as? IrWhen ?: return false
            when (conditional.origin) {
                IrStatementOrigin.OROR -> isConditionOfExhaustiveWhen(conditional) && conditional.logicalOperator()?.isAnd == false
                IrStatementOrigin.WHEN -> parent.condition === element && throwsWithoutMatch(conditional)
                else -> false
            }
        }
        else -> false
    }
}

private fun MutationContext.isPartOfRequiredCheck(literal: IrConst, value: Boolean): Boolean {
    val comparison = parentOf(literal) as? IrCall
    if (comparison?.origin == IrStatementOrigin.EQEQ || comparison?.origin == IrStatementOrigin.EXCLEQ) {
        val operand = comparison.arguments.first { it !== literal } ?: return false
        return listOf(true, false).any {
            if (operand.type.isNullable()) breaksIndirectSmartCast(comparison, it) else breaksSmartCast(comparison, it)
        }
    }
    val elvis = elvisAround(literal)
    return elvis != null && breaksSmartCast(elvis, !value)
}
