package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.ir.builders.irIfThenElse
import org.jetbrains.kotlin.ir.builders.irTrue
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal fun MutationBuilder.treatAsNull(nullCheck: IrExpression): IrExpression =
    ir.irIfThenElse(ir.context.irBuiltIns.booleanType, nullCheck, ir.irTrue(), select())
