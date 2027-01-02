package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.util.isSubtypeOf

private val binaryChanges =
    listOf(
        ArithmeticChange(IrStatementOrigin.PLUS, "+", "plus", "-", "minus"),
        ArithmeticChange(IrStatementOrigin.MINUS, "-", "minus", "+", "plus"),
        ArithmeticChange(IrStatementOrigin.MUL, "*", "times", "/", "div"),
        ArithmeticChange(IrStatementOrigin.DIV, "/", "div", "*", "times"),
        ArithmeticChange(IrStatementOrigin.PERC, "%", "rem", "*", "times"),
    )

internal val arithmeticOperator =
    MutantFinder(
        find = { expression ->
            listOfNotNull((expression as? IrCall)?.let { binaryMutant(it) ?: unaryMinusMutant(it) })
        },
    )

private fun MutationContext.binaryMutant(call: IrCall): Mutant? {
    val change = binaryChanges.changeOf(call) ?: return null
    val changedFunction = counterpartOf(call, change.changedFunction) ?: return null
    val range = source.rangeOf(call) ?: return null
    val replacement =
        source.replaceToken(range, betweenOperands(call), change.token, change.changedToken) ?: return null
    return Mutant(MutatorName.ArithmeticOperator, range, replacement, Rewrite.ChangeCall(call, changedFunction))
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.unaryMinusMutant(call: IrCall): Mutant? {
    val function = call.symbol.owner
    if (function.name.asString() != "unaryMinus") return null
    val operand = call.operatorReceiver() ?: return null
    // Kotlin folds `-1` but not `-1L`, so both are treated as literals
    if (operand is IrConst) return null
    val index = call.arguments.indexOf(operand)
    val hasResultType = operand.type.isSubtypeOf(call.type, typeSystem)
    val isWidened = function.parent in listOf(builtIns.byteClass.owner, builtIns.shortClass.owner)
    val widening = if (isWidened) counterpartOf(call, "unaryPlus") else null
    if (!hasResultType && widening == null) return null

    val range = source.rangeOf(call) ?: return null
    val replacement = source.replaceToken(range, SourceRange(range.start, range.start + 1), "-", "") ?: return null
    val rewrite = if (widening != null) Rewrite.ChangeCall(call, widening) else Rewrite.UseArgument(call, index)
    return Mutant(MutatorName.ArithmeticOperator, range, replacement.trimStart(), rewrite)
}
