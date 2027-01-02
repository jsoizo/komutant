package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.expressions.IrBreakContinue
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol

/** How a mutant changes the IR. A kind that changes more than [target] names the other nodes. */
internal sealed interface Rewrite {
    /** The expression rewritten for the mutant, either replaced or updated in place by [OmitOperand]. */
    val target: IrExpression

    /**
     * Whether the target moves to a temporary. This comes last, because the target can read temporaries of other
     * rewrites.
     */
    val storesTarget: Boolean
        get() = false

    /**
     * Calls [function], without one of the arguments if [omittedParameterIndex] is set. Moves the arguments of [target]
     * to temporaries.
     */
    class ChangeCall(
        override val target: IrCall,
        val function: IrSimpleFunctionSymbol,
        val omittedParameterIndex: Int? = null,
        /** The elements of `a += b` or `a++` around the call, which lose their origin. */
        val assignment: List<IrElement> = emptyList(),
        val checksBoundaryDivergence: Boolean = false,
    ) : Rewrite

    /** Uses an argument instead of the result. Moves the arguments of [target] to temporaries. */
    class UseArgument(override val target: IrCall, val index: Int) : Rewrite

    /** Makes the condition [value] after evaluating it. */
    class FixCondition(override val target: IrExpression, val value: Boolean) : Rewrite

    /** Makes `a && b` or `a || b` depend on one operand. Changes the other operand of [operator]. */
    class OmitOperand(val operator: LogicalOperator, val omitsLeft: Boolean) : Rewrite {
        override val target
            get() = operator.expression
    }

    class Negate(override val target: IrExpression) : Rewrite

    /** Uses [constant], where null is the literal `null`. */
    class UseConstant(
        override val target: IrExpression,
        val constant: Boolean?,
        override val storesTarget: Boolean,
    ) : Rewrite

    /** Skips a call whose value is unused. */
    class OmitCall(override val target: IrExpression) : Rewrite

    /** Swaps `break` and `continue`. */
    class ChangeJump(override val target: IrBreakContinue) : Rewrite
}
