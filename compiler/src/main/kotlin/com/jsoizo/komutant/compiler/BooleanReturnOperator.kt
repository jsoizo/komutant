package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.fir.declarations.FirContractDescriptionOwner
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.isBoolean

internal val booleanReturnOperator = MutantFinder(
    enabledByDefault = true,
    wrapsOthers = true,
    find = { expression -> booleanReturnMutants(expression).orEmpty() },
)

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.booleanReturnMutants(expression: IrExpression): List<Mutant>? {
    val parent = parentOf(expression) as? IrReturn ?: return null
    val function = parent.returnTargetSymbol.owner as? IrSimpleFunction ?: return null
    if (function.correspondingPropertySymbol != null || function.isTailrec) return null
    if (!function.returnType.isBoolean() || !expression.type.isBoolean()) return null

    val range = rangeOf(expression) ?: return null
    val original = textOf(range)
    if (original == "true" || original == "false") return null
    if (hasLambdaAncestor(expression)) return null
    if (skipsRequiredCode && function.declaresContract()) return null

    return listOf(true, false).map { replacement ->
        Mutant(MutatorName.BooleanReturn, range, replacement.toString()) { current ->
            val result = ir.irTemporary(current)
            ir.irIfThenElse(current.type, select(), if (replacement) ir.irTrue() else ir.irFalse(), ir.irGet(result))
        }
    }
}

private fun MutationContext.hasLambdaAncestor(expression: IrExpression): Boolean =
    generateSequence(parentOf(expression), ::parentOf).any { it is IrFunctionExpression }

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrSimpleFunction.declaresContract(): Boolean =
    (firDeclaration() as? FirContractDescriptionOwner)?.contractDescription != null
