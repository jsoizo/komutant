package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetField
import org.jetbrains.kotlin.ir.expressions.IrGetObjectValue
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.symbols.IrSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI

/** A value that code reads through stable properties, such as `a.b.c`. */
internal data class ValuePath(val root: IrSymbol, val properties: List<IrSymbol> = emptyList()) {
    operator fun plus(property: IrSymbol) = copy(properties = properties + property)
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrGetValue.immutableInitializer(): IrExpression? =
    (symbol.owner as? IrVariable)?.takeUnless { it.isVar }?.initializer

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrExpression.stableValue(followMutableCopies: Boolean = false): ValuePath? =
    when (this) {
        is IrGetValue ->
            immutableInitializer()
                ?.takeUnless { !followMutableCopies && isCopyOfVariable(it) }
                ?.stableValue(followMutableCopies) ?: ValuePath(symbol)
        is IrGetField -> receiver?.stableValue(followMutableCopies)?.plus(symbol) ?: ValuePath(symbol)
        is IrGetObjectValue -> ValuePath(symbol)
        is IrTypeOperatorCall -> if (isImplicit()) argument.stableValue(followMutableCopies) else null
        is IrCall ->
            symbol.owner.correspondingPropertySymbol
                ?.takeIf { origin == IrStatementOrigin.GET_PROPERTY }
                ?.let { property ->
                    if (arguments.isEmpty()) ValuePath(property)
                    else arguments.singleOrNull()?.stableValue(followMutableCopies)?.plus(property)
                }
        else -> null
    }

/** After `val y = x`, a `var x` can change, but the subject of `when (x)` stands for `x` itself. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrGetValue.isCopyOfVariable(initializer: IrExpression): Boolean =
    symbol.owner.origin.name != "IR_TEMPORARY_VARIABLE" &&
        ((initializer as? IrGetValue)?.symbol?.owner as? IrVariable)?.isVar == true

internal fun IrTypeOperatorCall.isImplicit() = operator.name.startsWith("IMPLICIT_")
