package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.MutationOperator
import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrTypeSystemContextImpl
import org.jetbrains.kotlin.name.CallableId

internal class MutantFinder(val find: MutationContext.(IrExpression) -> List<Finding>)

internal val MutationOperator.finder: MutantFinder
    get() = when (this) {
        MutationOperator.BOUNDARY -> boundaryOperator
        MutationOperator.CONDITION -> conditionOperator
        MutationOperator.LOGICAL_OPERAND -> logicalOperandOperator
        MutationOperator.NEGATION -> negationOperator
        MutationOperator.ELVIS -> elvisOperator
        MutationOperator.SAFE_CALL -> safeCallOperator
        MutationOperator.SAFE_CAST -> safeCastOperator
        MutationOperator.CALL_REMOVAL -> callRemovalOperator
        MutationOperator.BOOLEAN_LITERAL -> booleanLiteralOperator
        MutationOperator.ARITHMETIC -> arithmeticOperator
        MutationOperator.INCREMENT -> incrementOperator
        MutationOperator.RANGE -> rangeOperator
        MutationOperator.LOOP_JUMP -> loopJumpOperator
        MutationOperator.COPY_ARGUMENT -> copyArgumentOperator
        MutationOperator.BOOLEAN_RETURN -> booleanReturnOperator
    }

internal sealed interface Finding

internal class Mutant(
    val mutatorName: MutatorName,
    val range: SourceRange,
    val replacement: String,
    val rewrite: Rewrite,
) : Finding

/** A mutation of [expression] that is left out because an unfamiliar shape prevents deciding or applying it. */
internal class Undecided(val expression: IrExpression) : Finding

internal fun undecidedIfUnfamiliar(expression: IrExpression, find: () -> List<Finding>): List<Finding> =
    try {
        find()
    } catch (_: UnfamiliarShapeException) {
        listOf(Undecided(expression))
    }

internal class MutationContext(
    val source: SourceText,
    val builtIns: IrBuiltIns,
    private val parents: Map<IrElement, IrElement>,
    val functionsNamed: (CallableId) -> Collection<IrSimpleFunctionSymbol>,
    val skipsRequiredCode: Boolean,
    val excludedCalls: List<Regex>,
) {
    val typeSystem = IrTypeSystemContextImpl(builtIns)

    fun parentOf(element: IrElement): IrElement? = parents[element]
}

internal fun IrCall.operatorReceiver(): IrExpression? =
    argumentOf(IrParameterKind.ExtensionReceiver) ?: argumentOf(IrParameterKind.DispatchReceiver)

internal fun IrCall.operatorArgument(): IrExpression? = argumentOf(IrParameterKind.Regular)

internal fun betweenOperands(call: IrCall): SourceRange =
    SourceRange(checkNotNull(call.operatorReceiver()).endOffset, checkNotNull(call.operatorArgument()).startOffset)

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrCall.argumentOf(kind: IrParameterKind): IrExpression? =
    symbol.owner.parameters.singleOrNull { it.kind == kind }?.let { arguments[it] }
