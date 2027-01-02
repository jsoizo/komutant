package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrWhen

internal fun MutationContext.isLeftOfNullOperator(expression: IrExpression): Boolean {
    val block = (parentOf(expression) as? IrVariable)?.let(::parentOf) ?: return false
    return (block.elvis() ?: block.safeCall())?.left === expression
}

/** Returns the `a ?: b` whose `b` is [expression]. */
internal fun MutationContext.elvisAround(expression: IrExpression): IrBlock? =
    elementsWithResultOf(expression).firstNotNullOfOrNull { it.elvis() }?.takeIf { expression === it.whenNull }?.block

internal fun MutationContext.logicalOperatorOf(branch: IrBranch): LogicalOperator? =
    (parentOf(branch) as? IrWhen)?.logicalOperator()

/** The elements whose result can be the value of [expression], stopping at `if`, `when`, `&&`, and `||`. */
private fun MutationContext.elementsWithResultOf(expression: IrExpression): Sequence<IrElement> = sequence {
    var current: IrElement = expression
    while (true) {
        val parent = parentOf(current) ?: break
        val carriesResult =
            when (parent) {
                is IrBranch -> parent.result === current
                is IrContainerExpression -> parent.statements.lastOrNull() === current
                is IrWhen -> parent.origin == null || parent.origin == IrStatementOrigin.ELVIS
                else -> false
            }
        if (!carriesResult) break
        yield(parent)
        current = parent
    }
}
