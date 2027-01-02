package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.backend.common.IrElementTransformerVoidWithContext
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.builders.IrBlockBuilder
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBoolean
import org.jetbrains.kotlin.ir.builders.irBreak
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irContinue
import org.jetbrains.kotlin.ir.builders.irEquals
import org.jetbrains.kotlin.ir.builders.irFalse
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irInt
import org.jetbrains.kotlin.ir.builders.irNotEquals
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.builders.irUnit
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBreak
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.util.defaultValueForType
import org.jetbrains.kotlin.ir.util.eraseTypeParameters
import org.jetbrains.kotlin.ir.util.implicitCastIfNeededTo
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid

internal class IdentifiedRewrite(val id: Int, val rewrite: Rewrite)

internal fun embedMutants(
    file: IrFile,
    rewrites: List<IdentifiedRewrite>,
    select: IrSimpleFunctionSymbol,
    selectBoundary: () -> IrSimpleFunctionSymbol,
    pluginContext: IrPluginContext,
) {
    val rewritesByTarget = rewrites.sortedBy { it.rewrite.storesTarget }.groupBy { it.rewrite.target }
    file.transformChildrenVoid(
        object : IrElementTransformerVoidWithContext() {
            override fun visitExpression(expression: IrExpression): IrExpression {
                expression.transformChildrenVoid()
                val targetRewrites = rewritesByTarget[expression] ?: return expression
                val owner = checkNotNull(currentScope).scope.scopeOwnerSymbol
                val builder = DeclarationIrBuilder(pluginContext, owner, expression.startOffset, expression.endOffset)
                return builder.irBlock(resultType = expression.type) {
                    +targetRewrites.fold(expression) { current, identified ->
                        RewriteBuilder(this, select, selectBoundary, identified.id).apply(identified.rewrite, current)
                    }
                }
            }
        },
    )
}

/** The only code that changes the IR for a mutant. */
private class RewriteBuilder(
    private val ir: IrBlockBuilder,
    private val select: IrSimpleFunctionSymbol,
    private val selectBoundary: () -> IrSimpleFunctionSymbol,
    private val id: Int,
) {
    private val booleanType = ir.context.irBuiltIns.booleanType

    /** [current] is the target of [rewrite] after the earlier rewrites of the same target. */
    fun apply(rewrite: Rewrite, current: IrExpression): IrExpression =
        when (rewrite) {
            is Rewrite.ChangeCall -> changeCall(rewrite, current)
            is Rewrite.UseArgument -> useArgument(rewrite, current)
            is Rewrite.FixCondition -> fixed(current, rewrite.value)
            is Rewrite.OmitOperand -> current.also { omitOperand(rewrite.operator, rewrite.omitsLeft) }
            is Rewrite.Negate -> ir.irNotEquals(current, select())
            is Rewrite.UseConstant -> useConstant(rewrite, current)
            is Rewrite.OmitCall -> ir.irIfThenElse(current.type, select(), unusedValue(current.type), current)
            is Rewrite.ChangeJump -> {
                val loop = rewrite.target.loop
                ir.irIfThenElse(
                    current.type,
                    select(),
                    if (rewrite.target is IrBreak) ir.irContinue(loop) else ir.irBreak(loop),
                    current,
                )
            }
        }

    private fun select(): IrExpression = ir.irCall(select).apply { arguments[0] = ir.irInt(id) }

    private fun changeCall(rewrite: Rewrite.ChangeCall, current: IrExpression): IrExpression {
        val call = rewrite.target
        // By this origin, the JVM backend expects the operation as a direct child and casts it to IrCall
        rewrite.assignment.forEach { it.assignmentOrigin = null }
        val operands = moveArgumentsToTemporaries(call)
        val changedCall =
            ir.irCall(rewrite.function, call.type).apply {
                operands.forEachIndexed { index, operand ->
                    if (index != rewrite.omittedParameterIndex) arguments[index] = operand?.let(ir::irGet)
                }
                call.typeArguments.forEachIndexed { index, type -> typeArguments[index] = type }
            }
        val selected =
            if (rewrite.checksBoundaryDivergence) {
                ir.irCall(selectBoundary()).apply {
                    arguments[0] = ir.irInt(id)
                    val (left, right) = operands
                    arguments[1] = ir.irEquals(ir.irGet(checkNotNull(left)), ir.irGet(checkNotNull(right)))
                }
            } else select()
        return ir.irIfThenElse(call.type, selected, changedCall, current)
    }

    private fun useArgument(rewrite: Rewrite.UseArgument, current: IrExpression): IrExpression {
        val call = rewrite.target
        val operand = checkNotNull(moveArgumentsToTemporaries(call)[rewrite.index])
        return ir.irIfThenElse(call.type, select(), ir.irGet(operand).implicitCastIfNeededTo(call.type), current)
    }

    @OptIn(UnsafeDuringIrConstructionAPI::class)
    private fun moveArgumentsToTemporaries(call: IrCall): List<IrVariable?> =
        call.arguments.mapIndexed { index, argument ->
            val parameter = call.symbol.owner.parameters[index]
            val value = argument ?: return@mapIndexed null
            val temporary =
                if (parameter.kind == IrParameterKind.DispatchReceiver) {
                    // A null receiver from Java must fail only in the call, after the next argument is evaluated.
                    // With a default argument, the JVM passes the receiver to a static function and checks it first.
                    // On the JVM, a protected function of another package is accessible only through the type of the
                    // subclass.
                    ir.irTemporary(if (null in call.arguments) value else value.withoutNullCheck(), irType = value.type)
                } else {
                    // The call converts each argument to the erased type of its parameter, so a wrong value fails at
                    // the same place
                    ir.irTemporary(value, irType = parameter.type.eraseTypeParameters())
                }
            temporary.also { call.arguments[index] = ir.irGet(it) }
        }

    /** `a && b` no longer depends on an operand that is true, and `a || b` on one that is false. */
    private fun omitOperand(operator: LogicalOperator, omitsLeft: Boolean) {
        if (omitsLeft) {
            operator.left = fixed(operator.left, operator.isAnd)
        } else {
            val operand = operator.right
            operator.right = if (operator.isAnd) or(select(), operand) else and(not(select()), operand)
        }
    }

    private fun fixed(condition: IrExpression, value: Boolean): IrExpression =
        if (value) or(condition, select()) else and(condition, not(select()))

    private fun useConstant(rewrite: Rewrite.UseConstant, current: IrExpression): IrExpression {
        val original = if (rewrite.storesTarget) ir.irGet(ir.irTemporary(current)) else current
        val constant = rewrite.constant?.let(ir::irBoolean) ?: ir.irNull()
        return ir.irIfThenElse(current.type, select(), constant, original)
    }

    /**
     * The branches of `if (c) set.add(1) else set.remove(1)` have the type of the calls even where the result is
     * unused.
     */
    private fun unusedValue(type: IrType): IrExpression =
        if (type.isUnit()) ir.irUnit() else IrConstImpl.defaultValueForType(ir.startOffset, ir.endOffset, type)

    private fun and(left: IrExpression, right: IrExpression): IrExpression =
        ir.irIfThenElse(booleanType, left, right, ir.irFalse())

    private fun or(left: IrExpression, right: IrExpression): IrExpression =
        ir.irIfThenElse(booleanType, left, ir.irTrue(), right)

    private fun not(operand: IrExpression): IrExpression =
        ir.irCall(ir.context.irBuiltIns.booleanNotSymbol).apply { arguments[0] = operand }
}

private fun IrExpression.withoutNullCheck(): IrExpression =
    if (this is IrTypeOperatorCall && operator == IrTypeOperator.IMPLICIT_NOTNULL) argument else this
