package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrCatch
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrTry
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrWhen

internal fun IrElement.coercedToUnit(): IrExpression? =
    (this as? IrTypeOperatorCall)?.takeIf { it.operator == IrTypeOperator.IMPLICIT_COERCION_TO_UNIT }?.argument

internal fun MutationContext.isValueUnused(element: IrElement): Boolean =
    when (val parent = parentOf(element)) {
        is IrBlockBody -> true
        is IrTypeOperatorCall -> parent.coercedToUnit() != null
        is IrContainerExpression -> parent.statements.last() !== element || isValueUnused(parent)
        is IrLoop -> parent.body === element
        is IrTry -> parent.finallyExpression === element || isValueUnused(parent)
        is IrCatch -> isValueUnused(parent)
        is IrBranch -> parent.result === element && isValueUnused(parent)
        // Other origins are parts of `?.`, `?:`, `&&`, and `||`
        is IrWhen -> parent.origin in setOf(IrStatementOrigin.IF, IrStatementOrigin.WHEN) && isValueUnused(parent)
        else -> false
    }
