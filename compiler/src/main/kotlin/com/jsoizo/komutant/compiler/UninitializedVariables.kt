package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrSetField
import org.jetbrains.kotlin.ir.expressions.IrSetValue
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI

/** A read of a `lateinit` variable compiles without an assignment before it. */
internal val IrVariable.needsAssignmentBeforeRead: Boolean
    get() = initializer == null && !isLateinit

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun MutationContext.readsUninitializedVariable(
    statements: List<IrStatement>,
    affected: Set<IrElement>,
): Boolean {
    val elements = statements.flatMap { it.selfAndDescendants() }.toSet()
    return elements.filterIsInstance<IrGetValue>().any { read ->
        val variable = read.symbol.owner as? IrVariable
        variable != null &&
            variable !in elements &&
            variable.needsAssignmentBeforeRead &&
            !isAssignedBefore(read, variable, affected)
    }
}

private fun MutationContext.isAssignedBefore(
    read: IrGetValue,
    variable: IrVariable,
    affected: Set<IrElement>,
): Boolean {
    var child: IrElement = read
    for (parent in ancestorsOf(read)) {
        val preceding = parent.statements().takeWhile { it !== child }
        if (preceding.any { it !in affected && it.assignsOnCompletion(variable) }) return true
        child = parent
    }
    return false
}

private fun IrStatement.assignsOnCompletion(variable: IrVariable): Boolean =
    when (this) {
        is IrSetValue -> symbol == variable.symbol
        is IrContainerExpression -> statements.any { it.assignsOnCompletion(variable) }
        is IrWhen ->
            branches.last() is IrElseBranch &&
                branches.all { it.result.neverCompletes() || it.result.assignsOnCompletion(variable) }
        else -> false
    }

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrCall.initializesOuterVariable(): Boolean {
    val elements = selfAndDescendants().toSet()
    return elements.any { element ->
        when (element) {
            is IrSetValue ->
                (element.symbol.owner as? IrVariable)?.let { it !in elements && it.needsAssignmentBeforeRead } == true
            is IrSetField -> element.symbol.owner.let { it !in elements && it.isFinal }
            else -> false
        }
    }
}
