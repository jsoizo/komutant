package com.jsoizo.komutant.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTry
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrExpressionBody
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.isFakeOverride
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

private val sourceOrigins = setOf("DEFINED", "LOCAL_FUNCTION", "LOCAL_FUNCTION_FOR_LAMBDA")

/**
 * Wraps the functions of a test compilation so that the runtime knows which test class or file is running.
 * Every wrapped function records its owner as a Gradle test filter pattern, such as `sample.LimitsTest`,
 * `sample.Outer*Inner` or `sample.LimitsTestKt`.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal class TestScopeIrExtension : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val enter = runtimeFunction(pluginContext, "enterScope")
        val exit = runtimeFunction(pluginContext, "exitScope")
        for (file in moduleFragment.files) {
            file.acceptVoid(TestScopeVisitor(pluginContext, enter, exit, file, facadeOwner(file)))
        }
    }

    private fun runtimeFunction(pluginContext: IrPluginContext, name: String): IrSimpleFunctionSymbol {
        val symbol = pluginContext.referenceFunctions(
            CallableId(FqName("com.jsoizo.komutant.runtime"), Name.identifier(name)),
        ).singleOrNull() ?: error("Komutant requires exactly one com.jsoizo.komutant.runtime.$name(String)")
        if (symbol.owner.parameters.singleOrNull()?.type != pluginContext.irBuiltIns.stringType) {
            error("Komutant requires com.jsoizo.komutant.runtime.$name(String)")
        }
        return symbol
    }
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private class TestScopeVisitor(
    private val pluginContext: IrPluginContext,
    private val enter: IrSimpleFunctionSymbol,
    private val exit: IrSimpleFunctionSymbol,
    private val file: IrFile,
    private var owner: String?,
    private var insideInline: Boolean = false,
) : IrVisitorVoid() {
    override fun visitElement(element: IrElement) {
        when (element) {
            is IrClass -> {
                val outer = owner
                if (!element.isCompanion) owner = classOwner(element, file) ?: owner
                element.acceptChildrenVoid(this)
                owner = outer
            }
            is IrFunction -> {
                val outer = insideInline
                insideInline = insideInline || element.isInline
                val scope = owner
                val simple = element as? IrSimpleFunction
                if (simple != null && scope != null && !insideInline && wraps(simple)) wrap(simple, scope)
                element.acceptChildrenVoid(this)
                insideInline = outer
            }
            else -> element.acceptChildrenVoid(this)
        }
    }

    private fun wraps(function: IrSimpleFunction): Boolean =
        function.body != null &&
        !function.isFakeOverride &&
        !function.isTailrec &&
        function.correspondingPropertySymbol == null &&
        function.origin.name in sourceOrigins

    private fun wrap(function: IrSimpleFunction, owner: String) {
        val body = checkNotNull(function.body)
        val builder = DeclarationIrBuilder(pluginContext, function.symbol, function.startOffset, function.endOffset)
        val unit = pluginContext.irBuiltIns.unitType
        val statements = builder.irBlock(resultType = unit) {
            when (body) {
                is IrBlockBody -> body.statements.forEach { +it }
                is IrExpressionBody -> +irReturn(body.expression)
                else -> error("Unsupported body of ${function.name}")
            }
        }
        function.body = builder.irBlockBody {
            +irCall(enter).apply { arguments[0] = irString(owner) }
            +irTry(unit, statements, emptyList(), irCall(exit).apply { arguments[0] = irString(owner) })
        }
    }
}

/** The pattern of the nearest named class, or null for local and anonymous classes. */
private fun classOwner(clazz: IrClass, file: IrFile): String? {
    val fqName = clazz.fqNameWhenAvailable?.asString()?.takeIf { it.isNotEmpty() } ?: return null
    val packageName = file.packageFqName.asString()
    val nestedName = when {
        packageName.isEmpty() -> fqName
        fqName.startsWith("$packageName.") -> fqName.removePrefix("$packageName.")
        else -> return null
    }
    val pattern = nestedName.replace('.', '*')
    return if (packageName.isEmpty()) pattern else "$packageName.$pattern"
}

/** The pattern of the file class that holds the top-level functions of [file], or null without a package. */
private fun facadeOwner(file: IrFile): String? {
    val packageName = file.packageFqName.asString()
    if (packageName.isEmpty()) return null
    return "$packageName.${facadeName(file)}"
}

/** The name of the file class, as the Kotlin/JVM and Kotlin/Native backends derive it from the file name. */
private fun facadeName(file: IrFile): String {
    val name = file.fileEntry.name.substringAfterLast('/').substringBefore('#').removeSuffix(".kt")
    val identifier = name.map { if (it.isJavaIdentifierPart()) it else '_' }.joinToString("")
        .let { if (it.isEmpty() || !it.first().isJavaIdentifierStart()) "_$it" else it }
    return identifier.replaceFirstChar(Char::uppercaseChar) + "Kt"
}
