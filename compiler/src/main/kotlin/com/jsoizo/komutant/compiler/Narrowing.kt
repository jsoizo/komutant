package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.fir.declarations.FirContractDescriptionOwner
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.expressions.IrBlock
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrSetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.isBoolean
import org.jetbrains.kotlin.ir.types.isPrimitiveType
import org.jetbrains.kotlin.ir.util.isNullable

internal data class Narrowing(val value: ValuePath, val type: IrType?) {
    val excludesNull
        get() = type?.isNullable() != true

    fun implies(other: Narrowing) = value == other.value && (other.type == type || other.type == null && excludesNull)
}

internal fun MutationContext.conditionNarrowings(condition: IrExpression, outcome: Boolean): List<Narrowing> =
    narrowings(condition, outcome) + indirectNarrowings(condition, outcome)

internal fun MutationContext.narrowedValues(code: List<IrElement>): Set<ValuePath> =
    code
        .filterIsInstance<IrExpression>()
        .flatMap { conditionNarrowings(it, true) + conditionNarrowings(it, false) }
        .map { it.value }
        .toSet()

internal fun IrElement.assignmentNarrowings(): List<Narrowing> =
    selfAndDescendants().filterIsInstance<IrSetValue>().map { Narrowing(ValuePath(it.symbol), type = null) }.distinct()

internal fun MutationContext.narrowings(condition: IrExpression, outcome: Boolean): List<Narrowing> =
    when (condition) {
        is IrCall ->
            when {
                condition.symbol == builtIns.booleanNotSymbol ->
                    narrowings(checkNotNull(condition.arguments[0]), !outcome)
                condition.isEquality() -> {
                    val (left, right) = condition.arguments.map(::checkNotNull)
                    val notNull =
                        listOf(left to right, right to left)
                            .filter { (_, other) -> other.isKnownNotNull(outcome) }
                            .flatMap { (operand, _) -> narrowingsIfNotNull(operand) }
                    notNull +
                        condition.comparedToBoolean().flatMap { (operand, value) ->
                            narrowings(operand, outcome == value)
                        }
                }
                else -> emptyList()
            }
        is IrTypeOperatorCall ->
            when (condition.operator) {
                IrTypeOperator.INSTANCEOF -> if (outcome) typeNarrowings(condition) else emptyList()
                IrTypeOperator.NOT_INSTANCEOF -> if (outcome) emptyList() else typeNarrowings(condition)
                else -> emptyList()
            }
        is IrWhen ->
            condition
                .logicalOperator()
                ?.let {
                    combine(it, outcome, narrowings(it.left, outcome), narrowings(it.right, outcome))
                }
                .orEmpty()
        is IrBlock ->
            condition
                .elvis()
                ?.let { elvis ->
                    val fallback = elvis.whenNull as? IrConst
                    if (fallback != null && fallback.value != outcome) narrowingsIfNotNull(elvis.left) else emptyList()
                }
                .orEmpty()
        else -> emptyList()
    }

internal fun MutationContext.indirectNarrowings(condition: IrExpression, outcome: Boolean): List<Narrowing> =
    when {
        condition is IrGetValue ->
            condition
                .immutableInitializer()
                ?.let { narrowings(it, outcome) + indirectNarrowings(it, outcome) }
                .orEmpty()
        condition is IrCall && condition.symbol == builtIns.booleanNotSymbol ->
            indirectNarrowings(checkNotNull(condition.arguments[0]), !outcome)
        condition is IrCall && condition.isEquality() ->
            condition.comparedToBoolean().flatMap { (operand, value) -> indirectNarrowings(operand, outcome == value) }
        condition is IrCall -> contractNarrowings(condition)
        condition is IrBlock -> condition.safeCall()?.let { indirectNarrowings(it.whenNotNull, outcome) }.orEmpty()
        condition is IrWhen ->
            condition
                .logicalOperator()
                ?.let {
                    indirectNarrowings(it.left, outcome) + indirectNarrowings(it.right, outcome)
                }
                .orEmpty()
        else -> emptyList()
    }

private fun MutationContext.contractNarrowings(call: IrCall): List<Narrowing> {
    if (!call.canHaveContract()) return emptyList()
    val arguments =
        (call.arguments.filterNotNull() - call.unboxedArguments().toSet()).filterNot {
            it is IrTypeOperatorCall && it.isImplicit() && !it.type.isNullable()
        }
    val checked = arguments.mapNotNull { argument -> argument.stableValue()?.let { Narrowing(it, type = null) } }
    val conditions =
        arguments
            .filter { it.type.isBoolean() }
            .flatMap { argument ->
                listOf(true, false).flatMap { narrowings(argument, it) + indirectNarrowings(argument, it) }
            }
    return checked + conditions
}

internal fun IrCall.canHaveContract(): Boolean {
    // The compiler has no declaration for built-in checks such as `a == null` and `a!!`
    return when (val declaration = firDeclaration()) {
        is FirProperty -> false
        is FirContractDescriptionOwner -> declaration.contractDescription != null
        else -> true
    }
}

/** `x > 0` reads a smart-cast `x` of type `Int?` without an implicit cast. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrCall.unboxedArguments(): List<IrExpression> =
    symbol.owner.parameters.zip(arguments).mapNotNull { (parameter, argument) ->
        argument?.takeIf { parameter.type.isPrimitiveType() && !it.type.isPrimitiveType() }
    }

private fun combine(
    logical: LogicalOperator,
    outcome: Boolean,
    left: List<Narrowing>,
    right: List<Narrowing>,
): List<Narrowing> =
    if (logical.isAnd == outcome) {
        left + right
    } else {
        left.mapNotNull { narrowing ->
            when {
                right.any { it.implies(narrowing) } -> narrowing
                narrowing.excludesNull && right.any { it.value == narrowing.value && it.excludesNull } ->
                    narrowing.copy(type = null)
                else -> null
            }
        }
    }

private fun IrCall.isEquality() =
    arguments.size == 2 &&
        origin in
            setOf(
                IrStatementOrigin.EQEQ,
                IrStatementOrigin.EQEQEQ,
                IrStatementOrigin.EXCLEQ,
                IrStatementOrigin.EXCLEQEQ,
            )

private fun IrCall.comparedToBoolean(): List<Pair<IrExpression, Boolean>> {
    val (left, right) = arguments.map(::checkNotNull)
    return listOf(left to right, right to left).mapNotNull { (operand, other) ->
        ((other as? IrConst)?.value as? Boolean)?.let { operand to it }
    }
}

private fun IrExpression.isKnownNotNull(equal: Boolean) =
    if (equal) !type.isNullable() else this is IrConst && value == null

private fun MutationContext.typeNarrowings(
    check: IrTypeOperatorCall,
    nonNull: Boolean = !check.typeOperand.isNullable(),
): List<Narrowing> {
    val typeCheck = check.argument.stableValue()?.let { Narrowing(it, check.typeOperand) }
    return listOfNotNull(typeCheck) + if (nonNull) narrowingsIfNotNull(check.argument) else emptyList()
}

private fun MutationContext.narrowingsIfNotNull(expression: IrExpression): List<Narrowing> {
    val narrowedInside =
        when (expression) {
            is IrTypeOperatorCall ->
                when {
                    expression.operator == IrTypeOperator.SAFE_CAST -> typeNarrowings(expression, nonNull = true)
                    expression.isImplicit() -> narrowingsIfNotNull(expression.argument)
                    else -> emptyList()
                }
            is IrGetValue -> expression.immutableInitializer()?.let(::narrowingsIfNotNull).orEmpty()
            is IrBlock ->
                expression
                    .safeCall()
                    ?.let { narrowingsIfNotNull(it.left) + narrowingsIfNotNull(it.whenNotNull) }
                    .orEmpty()
            is IrCall -> if (expression.type.isNullable()) contractNarrowings(expression) else emptyList()
            else -> emptyList()
        }
    return narrowedInside + listOfNotNull(expression.stableValue()?.let { Narrowing(it, type = null) })
}
