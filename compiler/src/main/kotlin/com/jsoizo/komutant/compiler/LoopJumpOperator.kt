package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBreak
import org.jetbrains.kotlin.ir.expressions.IrBreakContinue
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrContinue
import org.jetbrains.kotlin.ir.expressions.IrDoWhileLoop
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetObjectValue
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrSetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrStringConcatenation
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.isMarkedNullable

internal val loopJumpOperator =
    MutantFinder(
        find = { expression ->
            listOfNotNull(
                when (expression) {
                    is IrBreak -> breakMutant(expression)
                    is IrContinue -> continueMutant(expression)
                    else -> null
                },
            )
        },
    )

private fun MutationContext.breakMutant(jump: IrBreak): Mutant? {
    val loop = jump.loop
    if (loop is IrDoWhileLoop && isRequiredBy(jump, loop.condition.selfAndDescendants(), checkNotNull(loop.body)))
        return null
    return jumpMutant(jump, "break", "continue")
}

private fun MutationContext.continueMutant(jump: IrContinue): Mutant? {
    val loop = jump.loop
    // The compiler requires no `return` after an endless loop, and ending without one is undefined behavior on Native
    if (loop.neverCompletes() && !canEndAfter(loop)) return null
    val skipped = if (loop.hasConstantTrueCondition()) checkNotNull(loop.body) else loop.condition
    if (isRequiredBy(jump, codeAfter(loop), skipped)) return null
    return jumpMutant(jump, "continue", "break")
}

private fun MutationContext.jumpMutant(
    jump: IrBreakContinue,
    keyword: String,
    changedKeyword: String,
): Mutant? {
    val range = source.rangeOf(jump) ?: return null
    val replacement = source.replaceToken(range, range, keyword, changedKeyword) ?: return null
    return Mutant(MutatorName.LoopJump, range, replacement, Rewrite.ChangeJump(jump))
}

private fun MutationContext.codeAfter(loop: IrLoop): List<IrElement> =
    selfAndAncestorsOf(loop)
        .takeWhile { it !is IrClass && it !is IrFile }
        .last()
        .selfAndDescendants()
        .filter { it.startOffset >= loop.endOffset }

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.isRequiredBy(jump: IrBreakContinue, code: List<IrElement>, skipped: IrElement): Boolean {
    if (!skipsRequiredCode) return false
    val skippedElements = skipped.selfAndDescendants()
    val declaredLater =
        skippedElements.filterIsInstance<IrVariable>().filter { it.startOffset > jump.startOffset }.map { it.symbol }
    val assigned = skippedElements.filterIsInstance<IrSetValue>().map { it.symbol }.toSet()
    val uninitialized =
        assigned.filterTo(declaredLater.toMutableSet()) { (it.owner as? IrVariable)?.needsAssignmentBeforeRead == true }
    // Without an assignment, the later code does not matter, so an unfamiliar shape in it must not stop the mutation
    val narrowedByAssignment =
        if (assigned.isEmpty()) emptyList() else assigned.map { ValuePath(it) } - narrowedValues(code)
    val narrowed = checkedValues(skipped) + narrowedByAssignment
    fun IrExpression.isNarrowed() = stableValue(followMutableCopies = true) in narrowed

    return code.any { element ->
        when (element) {
            is IrGetValue -> element.symbol in uninitialized
            is IrTypeOperatorCall -> element.operator == IrTypeOperator.IMPLICIT_CAST && element.argument.isNarrowed()
            // The operands of a primitive comparison have no IMPLICIT_CAST
            is IrCall ->
                element.arguments.withIndex().any { (index, argument) ->
                    argument != null &&
                        argument.type.isMarkedNullable() &&
                        !element.symbol.owner.parameters[index].type.isMarkedNullable() &&
                        argument.isNarrowed()
                }
            else -> false
        }
    }
}

private fun MutationContext.checkedValues(code: IrElement): Set<ValuePath> =
    generateSequence(setOf(code)) { level ->
            level
                .flatMap(::possibleChecks)
                .mapNotNull { (it as? IrGetValue)?.immutableInitializer() }
                .toSet()
                .ifEmpty { null }
        }
        .flatten()
        .flatMap(::possibleChecks)
        .mapNotNull { (it as? IrExpression)?.stableValue(followMutableCopies = true) }
        .toSet()

private fun MutationContext.possibleChecks(code: IrElement): List<IrElement> {
    val elements = code.selfAndDescendants()
    return elements - elements.flatMap(::valuesOnlyRead).toSet()
}

private fun MutationContext.valuesOnlyRead(element: IrElement): List<IrElement> =
    when {
            element is IrStringConcatenation -> element.arguments
            element is IrCall &&
                element.origin != IrStatementOrigin.GET_PROPERTY &&
                element.symbol != builtIns.booleanNotSymbol &&
                !element.canHaveContract() -> element.arguments.filterNotNull()
            else -> emptyList()
        }
        .filter { it.isRead() }
        .flatMap { it.selfAndDescendants() }

private fun IrExpression.isRead(): Boolean =
    when (this) {
        is IrGetValue,
        is IrGetObjectValue -> true
        is IrCall ->
            origin == IrStatementOrigin.GET_PROPERTY && !canHaveContract() && arguments.all { it?.isRead() == true }
        else -> false
    }
