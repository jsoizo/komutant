package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.MutationOperator
import com.jsoizo.komutant.contract.MutatorName
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.builders.IrBlockBuilder
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrTypeSystemContextImpl
import org.jetbrains.kotlin.ir.util.eraseTypeParameters
import org.jetbrains.kotlin.ir.util.implicitCastIfNeededTo
import org.jetbrains.kotlin.name.CallableId

internal class MutantFinder(
    /** Embed this finder after others on the same expression, so its temporary wraps their rewritten result. */
    val wrapsOthers: Boolean = false,
    val find: MutationContext.(IrExpression) -> List<Finding>,
)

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
    /** The expression inside the found one that [embed] rewrites, if it does not rewrite the found one. */
    val target: IrExpression? = null,
    val embed: MutationBuilder.(current: IrExpression) -> IrExpression,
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

internal class MutationBuilder(
    val ir: IrBlockBuilder,
    private val select: IrSimpleFunctionSymbol,
    private val id: Int,
) {
    fun select(): IrExpression = ir.irCall(select).apply { arguments[0] = ir.irInt(id) }

    @OptIn(UnsafeDuringIrConstructionAPI::class)
    fun moveArgumentsToTemporaries(call: IrCall): List<IrVariable?> = call.arguments.mapIndexed { index, argument ->
        val parameter = call.symbol.owner.parameters[index]
        val value = argument ?: return@mapIndexed null
        val temporary = if (parameter.kind == IrParameterKind.DispatchReceiver) {
            // A null receiver from Java must fail only in the call, after the next argument is evaluated.
            // With a default argument, the JVM passes the receiver to a static function and checks it first.
            // On the JVM, a protected function of another package is accessible only through the type of the subclass.
            ir.irTemporary(if (null in call.arguments) value else value.withoutNullCheck(), irType = value.type)
        } else {
            // The call converts each argument to the erased type of its parameter, so a wrong value fails at the same place
            ir.irTemporary(value, irType = parameter.type.eraseTypeParameters())
        }
        temporary.also { call.arguments[index] = ir.irGet(it) }
    }

    fun callInstead(
        call: IrCall,
        changedFunction: IrSimpleFunctionSymbol,
        current: IrExpression,
        omittedParameterIndex: Int? = null,
    ): IrExpression {
        val operands = moveArgumentsToTemporaries(call)
        val changedCall = ir.irCall(changedFunction, call.type).apply {
            operands.forEachIndexed { index, operand -> if (index != omittedParameterIndex) arguments[index] = operand?.let(ir::irGet) }
            call.typeArguments.forEachIndexed { index, type -> typeArguments[index] = type }
        }
        return ir.irIfThenElse(call.type, select(), changedCall, current)
    }

    fun useInstead(call: IrCall, index: Int, current: IrExpression): IrExpression {
        val operand = checkNotNull(moveArgumentsToTemporaries(call)[index])
        return ir.irIfThenElse(call.type, select(), ir.irGet(operand).implicitCastIfNeededTo(call.type), current)
    }
}

private fun IrExpression.withoutNullCheck(): IrExpression =
    if (this is IrTypeOperatorCall && operator == IrTypeOperator.IMPLICIT_NOTNULL) argument else this
