package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBreakContinue
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.symbols.IrFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid

/** Removing an exit inside a call can let a non-Unit function fall through without a value on Native. */
internal fun MutationContext.losesRequiredExit(call: IrCall): Boolean {
    if (!call.containsExit()) return false
    val addsPath = call.neverCompletes(includeInlineCalls = true)
    val affected = if (addsPath) selfAndAncestorsOf(call).toSet() else emptySet()

    var child: IrElement = call
    for (parent in ancestorsOf(call)) {
        if (parent is IrReturn || (parent is IrFunction && parentOf(parent) !is IrFunctionExpression)) return false
        val following = parent.statements().after(child)
        if (addsPath && readsUninitializedVariable(following, affected)) return true
        if (parent is IrContainerExpression && leaveFunction(following)) return false
        if (parent is IrBlockBody) {
            val function = parentOf(parent) as? IrSimpleFunction
            if (function != null && !function.returnType.isUnit()) return following.none { it.neverCompletes() }
        }
        if (parent is IrLoop && parent.neverCompletes()) return false
        child = parent
    }
    return false
}

private fun List<IrStatement>.after(child: IrElement): List<IrStatement> = dropWhile { it !== child }.drop(1)

/**
 * Whether [statements] always end the function with a value. After a jump to a loop or a lambda around them, the
 * function can still end without one. The compiler also accepts a read of a variable without a value here, if the
 * removed call never completes.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.leaveFunction(statements: List<IrStatement>): Boolean {
    if (statements.none { it.neverCompletes() }) return false
    val elements = statements.flatMap { it.selfAndDescendants() }.toSet()
    return elements.none { element ->
        when (element) {
            is IrBreakContinue -> element.loop !in elements
            is IrReturn ->
                element.returnTargetSymbol.owner.let { it !in elements && parentOf(it) is IrFunctionExpression }
            is IrGetValue ->
                (element.symbol.owner as? IrVariable)?.let { it !in elements && it.needsAssignmentBeforeRead } == true
            else -> false
        }
    }
}

private fun IrCall.containsExit(): Boolean {
    var found = false
    val localFunctions = mutableSetOf<IrFunctionSymbol>()
    acceptChildrenVoid(
        object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                if (!found) element.acceptChildrenVoid(this)
            }

            override fun visitFunction(declaration: IrFunction) {
                localFunctions += declaration.symbol
                super.visitFunction(declaration)
                localFunctions -= declaration.symbol
            }

            override fun visitReturn(expression: IrReturn) {
                if (expression.returnTargetSymbol !in localFunctions) found = true
                visitElement(expression)
            }

            override fun visitExpression(expression: IrExpression) {
                if (expression.type.isNothing() || expression is IrLoop && expression.hasConstantTrueCondition()) {
                    found = true
                }
                super.visitExpression(expression)
            }
        },
    )
    return found
}

/** The loop in `run { while (true) { … } }` can also be the end of the function that calls `run`. */
internal fun MutationContext.canEndAfter(element: IrElement): Boolean {
    val function = ancestorsOf(element).firstOrNull { it is IrFunction } as? IrFunction ?: return true
    val needsResult = function !is IrConstructor && !function.returnType.isUnit()
    return !needsResult && (!isInlinedLambda(function) || canEndAfter(function))
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.isInlinedLambda(function: IrFunction): Boolean {
    val lambda = parentOf(function) as? IrFunctionExpression ?: return false
    return (parentOf(lambda) as? IrCall)?.symbol?.owner?.isInline == true
}
