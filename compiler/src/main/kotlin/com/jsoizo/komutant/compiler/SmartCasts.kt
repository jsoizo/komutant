package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.expressions.IrBranch
import org.jetbrains.kotlin.ir.expressions.IrBreak
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrMemberAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrSetValue
import org.jetbrains.kotlin.ir.expressions.IrStringConcatenation
import org.jetbrains.kotlin.ir.expressions.IrThrow
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.IrSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.getClass
import org.jetbrains.kotlin.ir.types.isMarkedNullable
import org.jetbrains.kotlin.ir.types.isPrimitiveType
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isSubtypeOf
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.name.StandardClassIds

internal fun MutationContext.breaksSmartCast(condition: IrExpression, outcome: Boolean): Boolean =
    breaksAny(conditionNarrowings(condition, outcome), condition, outcome)

internal fun MutationContext.breaksIndirectSmartCast(condition: IrExpression, outcome: Boolean): Boolean =
    breaksAny(indirectNarrowings(condition, outcome), condition, outcome)

internal fun MutationContext.breaksSmartCastByRemoving(call: IrCall): Boolean {
    if (!skipsRequiredCode || !call.neverCompletes(includeInlineCalls = true)) return false
    var child: IrElement = call
    for (parent in ancestorsOf(call)) {
        if (parent is IrClass || (parent is IrFunction && parentOf(parent) !is IrFunctionExpression)) break
        if (
            parent is IrBranch &&
                parent.result === child &&
                parent.result.neverCompletes(includeInlineCalls = true) &&
                !parent.result.neverCompletes(omitting = call, includeInlineCalls = true)
        ) {
            val conditional = parentOf(parent) as? IrWhen ?: break
            val otherBranches = conditional.branches.filterNot { it === parent }
            val narrowed =
                conditionNarrowings(parent.condition, false) +
                    otherBranches.flatMap { conditionNarrowings(it.condition, true) }
            val assigned = otherBranches.flatMap { it.result.assignmentNarrowings() }
            if ((narrowed + assigned).any { runsCastAfter(it, conditional) }) return true
        }
        child = parent
    }
    return false
}

private fun MutationContext.breaksAny(narrowings: List<Narrowing>, condition: IrExpression, outcome: Boolean): Boolean =
    skipsRequiredCode && narrowings.any { runsCast(it, condition, outcome) }

private fun MutationContext.runsCast(narrowing: Narrowing, expression: IrExpression, outcome: Boolean): Boolean {
    val parent = parentOf(expression)
    if (parent is IrCall && parent.symbol == builtIns.booleanNotSymbol) return runsCast(narrowing, parent, !outcome)
    if (parent is IrLoop && parent.condition === expression && outcome) return hasCast(narrowing, parent.body)

    val conditional = (parent as? IrBranch)?.let(::parentOf) as? IrWhen
    val operator = conditional?.logicalOperator()
    return when {
        parent !is IrBranch || conditional == null -> runsCastAfter(narrowing, expression)
        operator != null -> {
            val evaluatesRight = operator.left === expression && outcome == operator.isAnd
            val narrowedAgain = evaluatesRight && narrowings(operator.right, outcome).any { it.implies(narrowing) }
            (evaluatesRight && hasCast(narrowing, operator.right)) ||
                (!narrowedAgain && runsCast(narrowing, conditional, outcome))
        }
        parent.condition !== expression -> runsCastAfter(narrowing, expression)
        else -> {
            val later = conditional.branches.drop(conditional.branches.indexOf(parent) + 1)
            val runsInBranch = if (outcome) hasCast(narrowing, parent.result) else hasCast(narrowing, later)
            val skipped = if (outcome) later.map { it.result } else listOf(parent.result)
            val run = if (outcome) listOf(parent.result) else later.map { it.result }
            val changesWhatFollows =
                skipped.any { it.neverCompletes(includeInlineCalls = true) || it.assigns(narrowing.value.root) } ||
                    run.any { it.leavesLoop() }
            runsInBranch || (changesWhatFollows && runsCastAfter(narrowing, conditional))
        }
    }
}

private fun MutationContext.runsCastAfter(narrowing: Narrowing, element: IrElement): Boolean {
    val parent = parentOf(element) ?: return false
    if (parent is IrFunction || parent is IrClass || parent is IrReturn || parent is IrThrow) return false
    val runs =
        when (parent) {
            is IrBranch ->
                parent.condition === element &&
                    (hasCast(narrowing, parent.result) || hasCast(narrowing, laterBranches(parent)))
            is IrWhen -> false
            is IrLoop -> parent.condition === element && hasCast(narrowing, parent.body)
            else -> parent.children().dropWhile { it !== element }.drop(1).any { hasCast(narrowing, it) }
        }
    return runs || runsCastAfter(narrowing, parent)
}

private fun MutationContext.laterBranches(branch: IrBranch): List<IrBranch> =
    (parentOf(branch) as? IrWhen)?.branches.orEmpty().dropWhile { it !== branch }.drop(1)

private fun IrElement.children(): List<IrElement> = buildList {
    acceptChildrenVoid(
        object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                add(element)
            }
        },
    )
}

private fun IrElement.leavesLoop(): Boolean = this is IrBreak || children().any { it.leavesLoop() }

private fun IrElement.assigns(variable: IrSymbol): Boolean =
    (this is IrSetValue && symbol == variable) || children().any { it.assigns(variable) }

private fun MutationContext.hasCast(narrowing: Narrowing, branches: List<IrBranch>): Boolean {
    val branch = branches.firstOrNull() ?: return false
    fun narrowsAgain(outcome: Boolean) = narrowings(branch.condition, outcome).any { it.implies(narrowing) }
    // Without a cast, the condition does not matter, so an unfamiliar shape in it must not stop the mutation
    return hasCast(narrowing, branch.condition) ||
        (hasCast(narrowing, branch.result) && !narrowsAgain(true)) ||
        (hasCast(narrowing, branches.drop(1)) && !narrowsAgain(false))
}

private fun MutationContext.hasCast(narrowing: Narrowing, element: IrElement?): Boolean {
    var found = false
    element?.acceptVoid(
        object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                if (!found) element.acceptChildrenVoid(this)
            }

            override fun visitWhen(expression: IrWhen) {
                found = found || hasCast(narrowing, expression.branches)
            }

            override fun visitTypeOperator(expression: IrTypeOperatorCall) {
                // `null is T` is false, so the implicit cast to `Any` in a later type check cannot fail
                val isSafeCheck =
                    narrowing.type == null &&
                        isCast(expression.argument, narrowing) &&
                        expression.operator in setOf(IrTypeOperator.INSTANCEOF, IrTypeOperator.NOT_INSTANCEOF)
                if (isSafeCheck) return
                found = found || isCast(expression, narrowing)
                super.visitTypeOperator(expression)
            }

            override fun visitCall(expression: IrCall) {
                found = found || expression.unboxedArguments().any { it.stableValue() == narrowing.value }
                super.visitCall(expression)
            }
        },
    )
    return found
}

/** In `"<$x>"` or `f(x)` with a parameter of type `String?`, the implicit cast of a null `x` cannot fail. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun MutationContext.isPassedAsNullable(cast: IrTypeOperatorCall): Boolean {
    // Casts to these types unbox the value
    if (cast.typeOperand.isPrimitiveType() || cast.typeOperand.getClass()?.isValue == true) return false
    return when (val user = parentOf(cast)) {
        // Kotlin/Native 2.3 crashes if the first value is null
        is IrStringConcatenation -> user.arguments.first() !== cast
        is IrMemberAccessExpression<*> -> {
            val parameter = (user.symbol.owner as? IrFunction)?.parameters?.getOrNull(user.arguments.indexOf(cast))
            // Java code can reject `null` even if its parameter type allows it
            parameter?.type?.let {
                it.isMarkedNullable() && !it.hasAnnotation(StandardClassIds.Annotations.FlexibleNullability)
            } == true
        }
        is IrReturn -> (user.returnTargetSymbol.owner as? IrFunction)?.returnType?.isMarkedNullable() == true
        else -> false
    }
}

private fun MutationContext.isCast(expression: IrExpression, narrowing: Narrowing): Boolean {
    if (
        expression !is IrTypeOperatorCall ||
            expression.operator != IrTypeOperator.IMPLICIT_CAST ||
            expression.argument.stableValue() != narrowing.value
    )
        return false
    val onlyExcludesNull =
        expression.argument.type.makeNotNull().isSubtypeOf(expression.typeOperand.makeNotNull(), typeSystem)
    if (!onlyExcludesNull) return true
    return narrowing.excludesNull && !(narrowing.type == null && isPassedAsNullable(expression))
}
