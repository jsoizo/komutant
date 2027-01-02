package com.jsoizo.komutant.compiler

import com.jsoizo.komutant.MutationOperator

internal val MutationOperator.finder: MutantFinder
    get() =
        when (this) {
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
