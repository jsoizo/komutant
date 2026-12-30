package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.contracts.description.KtCallsEffectDeclaration
import org.jetbrains.kotlin.contracts.description.isDefinitelyVisited
import org.jetbrains.kotlin.fir.backend.FirMetadataSource
import org.jetbrains.kotlin.fir.contracts.FirResolvedContractDescription
import org.jetbrains.kotlin.fir.declarations.FirContractDescriptionOwner
import org.jetbrains.kotlin.fir.lazy.AbstractFir2IrLazyDeclaration
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrBreak
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrContainerExpression
import org.jetbrains.kotlin.ir.expressions.IrElseBranch
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrLoop
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrTry
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.IrWhen
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.isNothing
import org.jetbrains.kotlin.ir.util.resolveFakeOverride
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid

internal fun IrElement.neverCompletes(omitting: IrElement? = null, includeInlineCalls: Boolean = false): Boolean {
    fun exits(element: IrElement?): Boolean {
        if (element === omitting) return false
        return when (element) {
            is IrLoop -> element.hasConstantTrueCondition() &&
                element.selfAndDescendants().none { it is IrBreak && it.loop == element }
            is IrBlockBody -> element.statements.any(::exits)
            is IrContainerExpression -> element.statements.any(::exits)
            is IrTypeOperatorCall -> exits(element.argument)
            is IrVariable -> exits(element.initializer)
            is IrWhen -> element.branches.last() is IrElseBranch && element.branches.all { exits(it.result) }
            is IrTry -> exits(element.finallyExpression) || exits(element.tryResult) && element.catches.all { exits(it.result) }
            is IrCall -> element.type.isNothing() || includeInlineCalls &&
                (element.arguments.any(::exits) || element.requiredInlineLambdas().any { lambda ->
                    val body = lambda.function.body ?: return@any false
                    exits(body) && body.selfAndDescendants().none {
                        it is IrReturn && it.returnTargetSymbol == lambda.function.symbol && !exits(it.value)
                    }
                })
            is IrExpression -> element.type.isNothing()
            else -> false
        }
    }
    return exits(this)
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrCall.requiredInlineLambdas(): List<IrFunctionExpression> {
    val function = symbol.owner
    if (!function.isInline || arguments.none { it is IrFunctionExpression }) return emptyList()
    val contract = (firDeclaration() as? FirContractDescriptionOwner)?.contractDescription as? FirResolvedContractDescription
        ?: return emptyList()
    val parameters = function.parameters.filter { it.kind == IrParameterKind.Regular }
    return contract.effects.mapNotNull { effect ->
        val calls = effect.effect as? KtCallsEffectDeclaration<*, *> ?: return@mapNotNull null
        val parameter = parameters.getOrNull(calls.valueParameterReference.parameterIndex) ?: return@mapNotNull null
        if (!calls.kind.isDefinitelyVisited() || parameter.isNoinline || parameter.isCrossinline) return@mapNotNull null
        arguments[parameter.indexInParameters] as? IrFunctionExpression
    }
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrCall.firDeclaration() = symbol.owner.firDeclaration()

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrSimpleFunction.firDeclaration() = let { function ->
    // The declaration that a library class inherits has no contract of its own
    val target = function.resolveFakeOverride() ?: function
    (target as? AbstractFir2IrLazyDeclaration<*>)?.fir ?: (target.metadata as? FirMetadataSource.Function)?.fir
}

internal fun IrLoop.hasConstantTrueCondition(): Boolean = (condition as? IrConst)?.value == true

internal fun IrElement.selfAndDescendants(): List<IrElement> = buildList {
    acceptVoid(object : IrVisitorVoid() {
        override fun visitElement(element: IrElement) {
            add(element)
            element.acceptChildrenVoid(this)
        }
    })
}
