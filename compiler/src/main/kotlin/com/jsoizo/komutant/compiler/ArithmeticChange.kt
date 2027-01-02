package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI

internal class ArithmeticChange(
    val origin: IrStatementOrigin,
    val token: String,
    val function: String,
    val changedToken: String,
    val changedFunction: String,
)

/** The origin alone is not enough, because a call of `plusAssign` also has the origin of `+=`. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun List<ArithmeticChange>.changeOf(call: IrCall): ArithmeticChange? = firstOrNull {
    it.origin == call.origin && it.function == call.symbol.owner.name.asString()
}
