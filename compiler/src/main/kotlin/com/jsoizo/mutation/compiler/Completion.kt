package com.jsoizo.mutation.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBreak
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrTry
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal fun IrElement.neverCompletes(): Boolean = when (this) {
    is IrLoop -> hasConstantTrueCondition() && selfAndDescendants().none { it is IrBreak && it.loop == this }
    is IrContainerExpression -> statements.any { it.neverCompletes() }
    is IrTypeOperatorCall -> argument.neverCompletes()
    is IrVariable -> initializer?.neverCompletes() == true
    is IrWhen -> branches.last() is IrElseBranch && branches.all { it.result.neverCompletes() }
    is IrTry -> finallyExpression?.neverCompletes() == true ||
        tryResult.neverCompletes() && catches.all { it.result.neverCompletes() }
    is IrExpression -> type.isNothing()
    else -> false
}

internal fun IrLoop.hasConstantTrueCondition(): Boolean = (condition as? IrConst)?.value == true

internal fun IrElement.selfAndDescendants(): List<IrElement> = buildList {
    acceptVoid(object : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            add(element)
            element.acceptChildrenVoid(this)
        }
    })
}
