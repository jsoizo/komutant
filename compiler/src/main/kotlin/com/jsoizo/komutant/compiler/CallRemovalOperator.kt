package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.builders.IrBuilder
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irUnit
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.util.allOverridden
import org.jetbrains.kotlin.ir.util.defaultValueForType
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.isBoxedArray
import org.jetbrains.kotlin.ir.util.isPrimitiveArray
import org.jetbrains.kotlin.ir.util.isUnsignedArray

/** The function that each notation calls. The `set` in `list[0] += 1` has the origin of `+=`, so it does not match. */
private val assignmentFunctions = mapOf(
    IrStatementOrigin.EQ to "set",
    IrStatementOrigin.PLUSEQ to "plusAssign",
    IrStatementOrigin.MINUSEQ to "minusAssign",
    IrStatementOrigin.MULTEQ to "timesAssign",
    IrStatementOrigin.DIVEQ to "divAssign",
    IrStatementOrigin.PERCEQ to "remAssign",
)

internal val callRemovalOperator = MutantFinder(
    find = { expression -> listOfNotNull(callRemovalMutant(expression)) },
)

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.callRemovalMutant(expression: IrExpression): Mutant? {
    if (parentOf(expression)?.coercedToUnit() != null) return null
    val call = (expression.coercedToUnit() ?: expression) as? IrCall ?: return null
    if (!call.isWrittenCall() || call.symbol.owner.isArrayMember()) return null
    if (call.type.isNothing() || !isValueUnused(expression) || call.initializesOuterVariable()) return null
    if (expression.type.isValueClass() || losesRequiredExit(call) ||
        breaksSmartCastByRemoving(call) || isExcluded(call.symbol.owner)
    ) return null
    val range = source.rangeOf(call) ?: return null

    return Mutant(MutatorName.CallRemoval, range, "Unit") { current ->
        ir.irIfThenElse(expression.type, select(), ir.unusedValue(expression.type), current)
    }
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrCall.isWrittenCall(): Boolean = when (origin) {
    null, IrStatementOrigin.INVOKE -> true
    else -> symbol.owner.name.asString() == assignmentFunctions[origin]
}

private fun MutationContext.isExcluded(function: IrSimpleFunction): Boolean {
    val names = function.allOverridden(includeSelf = true).mapNotNull { it.fqNameWhenAvailable?.asString() }
    return excludedCalls.any { pattern -> names.any(pattern::matches) }
}

private fun IrFunction.isArrayMember(): Boolean =
    dispatchReceiverParameter?.type?.run { isBoxedArray || isPrimitiveArray() || isUnsignedArray() } == true

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrType.isValueClass(): Boolean = classOrNull?.owner?.isValue == true

/** The branches of `if (c) set.add(1) else set.remove(1)` have the type of the calls even where the result is unused. */
private fun IrBuilder.unusedValue(type: IrType): IrExpression =
    if (type.isUnit()) irUnit() else IrConstImpl.defaultValueForType(startOffset, endOffset, type)
