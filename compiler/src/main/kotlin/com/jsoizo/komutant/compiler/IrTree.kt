package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal fun MutationContext.ancestorsOf(element: IrElement): Sequence<IrElement> =
    generateSequence(parentOf(element), ::parentOf)

internal fun MutationContext.selfAndAncestorsOf(element: IrElement): Sequence<IrElement> =
    generateSequence(element, ::parentOf)

internal fun IrElement.selfAndDescendants(): List<IrElement> = buildList {
    acceptVoid(
        object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                add(element)
                element.acceptChildrenVoid(this)
            }
        },
    )
}

internal fun IrElement.statements(): List<IrStatement> =
    when (this) {
        is IrBlockBody -> statements
        is IrContainerExpression -> statements
        else -> emptyList()
    }
