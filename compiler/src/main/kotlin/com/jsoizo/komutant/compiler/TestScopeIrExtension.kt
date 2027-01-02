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
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpressionBody
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.util.fileOrNull
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.isFakeOverride
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

private val sourceOrigins = setOf("DEFINED", "LOCAL_FUNCTION", "LOCAL_FUNCTION_FOR_LAMBDA")
private val jsFunction = FqName("kotlin.js.js")

/**
 * Wraps the functions of a test compilation so that the runtime knows which test classes or files are running. Every
 * wrapped function records its owners as Gradle test filter patterns, such as `sample.LimitsTest`, `sample.Outer*Inner`
 * or `sample.LimitsTestKt`. A function of a base class is also owned by the subclasses that inherit it, because a test
 * runner calls it on behalf of the subclass.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal class TestScopeIrExtension : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        val enter = runtimeFunction(pluginContext, "enterScope")
        val exit = runtimeFunction(pluginContext, "exitScope")
        val subclasses = moduleSubclasses(moduleFragment)
        for (file in moduleFragment.files) {
            file.acceptVoid(TestScopeVisitor(pluginContext, enter, exit, subclasses, facadeOwner(file)))
        }
    }

    // The replacement of referenceFunctions does not exist in Kotlin 2.3.10
    @Suppress("DEPRECATION")
    private fun runtimeFunction(pluginContext: IrPluginContext, name: String): IrSimpleFunctionSymbol {
        val symbol =
            pluginContext
                .referenceFunctions(
                    CallableId(FqName("com.jsoizo.komutant.runtime"), Name.identifier(name)),
                )
                .singleOrNull() ?: error("Komutant requires exactly one com.jsoizo.komutant.runtime.$name(String)")
        if (symbol.owner.parameters.singleOrNull()?.type != pluginContext.irBuiltIns.stringType) {
            error("Komutant requires com.jsoizo.komutant.runtime.$name(String)")
        }
        return symbol
    }
}

/** The named classes of the module that extend [key], directly or through other classes of the module. */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun moduleSubclasses(moduleFragment: IrModuleFragment): Map<IrClass, List<IrClass>> {
    val classes = buildList {
        for (file in moduleFragment.files) {
            file.acceptVoid(
                object : IrVisitorVoid() {
                    override fun visitElement(element: IrElement) {
                        if (element is IrClass && element.isTestClass()) add(element)
                        element.acceptChildrenVoid(this)
                    }
                },
            )
        }
    }
    val declared = classes.toSet()
    val subclasses = mutableMapOf<IrClass, MutableList<IrClass>>()
    for (subclass in classes) {
        val seen = mutableSetOf<IrClass>()
        val supertypes = ArrayDeque(subclass.superTypes.mapNotNull { it.classOrNull?.owner })
        while (supertypes.isNotEmpty()) {
            val superclass = supertypes.removeFirst()
            if (!seen.add(superclass)) continue
            if (superclass in declared) subclasses.getOrPut(superclass, ::mutableListOf).add(subclass)
            supertypes.addAll(superclass.superTypes.mapNotNull { it.classOrNull?.owner })
        }
    }
    return subclasses
}

@OptIn(UnsafeDuringIrConstructionAPI::class)
private class TestScopeVisitor(
    private val pluginContext: IrPluginContext,
    private val enter: IrSimpleFunctionSymbol,
    private val exit: IrSimpleFunctionSymbol,
    private val subclasses: Map<IrClass, List<IrClass>>,
    private var owner: String?,
    private var ownerClass: IrClass? = null,
    private var member: IrSimpleFunction? = null,
    private var insideInline: Boolean = false,
) : IrVisitorVoid() {
    override fun visitElement(element: IrElement) {
        when (element) {
            is IrClass -> {
                val outerOwner = owner
                val outerClass = ownerClass
                val outerMember = member
                if (element.isTestClass()) {
                    ownerClass = element
                    owner = classOwner(element)
                    member = null
                }
                element.acceptChildrenVoid(this)
                owner = outerOwner
                ownerClass = outerClass
                member = outerMember
            }
            is IrFunction -> {
                val outerInline = insideInline
                val outerMember = member
                insideInline = insideInline || element.isInline
                val simple = element as? IrSimpleFunction
                val direct = simple != null && simple.parent === ownerClass
                if (direct) member = simple
                if (simple != null && !insideInline && wraps(simple)) {
                    val owners = ownersOf(simple, direct)
                    if (owners.isNotEmpty()) wrap(simple, owners)
                }
                element.acceptChildrenVoid(this)
                insideInline = outerInline
                member = outerMember
            }
            else -> element.acceptChildrenVoid(this)
        }
    }

    private fun wraps(function: IrSimpleFunction): Boolean =
        function.body != null &&
            !function.isFakeOverride &&
            !function.isTailrec &&
            function.correspondingPropertySymbol == null &&
            function.origin.name in sourceOrigins &&
            !function.isJavaScript()

    /**
     * The classes that can run [function]. A test runner calls an inherited function on behalf of the subclass, and a
     * constructor or initializer of a base class runs for every subclass.
     */
    private fun ownersOf(function: IrSimpleFunction, direct: Boolean): List<String> {
        val declaring = owner ?: return emptyList()
        val clazz = ownerClass ?: return listOf(declaring)
        val inherited = subclasses[clazz].orEmpty()
        val base = if (direct) function else member
        return (listOf(declaring) + inherited.filter { base == null || !overrides(it, base) }.mapNotNull(::classOwner))
            .distinct()
    }

    private fun overrides(subclass: IrClass, function: IrSimpleFunction): Boolean =
        subclass.declarations.filterIsInstance<IrSimpleFunction>().any { candidate ->
            !candidate.isFakeOverride && candidate.overriddenSymbols.any { it.owner === function }
        }

    private fun wrap(function: IrSimpleFunction, owners: List<String>) {
        val body = checkNotNull(function.body)
        val builder = DeclarationIrBuilder(pluginContext, function.symbol, function.startOffset, function.endOffset)
        val unit = pluginContext.irBuiltIns.unitType
        val statements =
            builder.irBlock(resultType = unit) {
                when (body) {
                    is IrBlockBody -> body.statements.forEach { +it }
                    is IrExpressionBody -> +irReturn(body.expression)
                    else -> error("Unsupported body of ${function.name}")
                }
            }
        function.body = builder.irBlockBody {
            owners.forEach { owner -> +irCall(enter).apply { arguments[0] = irString(owner) } }
            +irTry(
                unit,
                statements,
                emptyList(),
                builder.irBlock(resultType = unit) {
                    owners.forEach { owner -> +irCall(exit).apply { arguments[0] = irString(owner) } }
                },
            )
        }
    }
}

/**
 * Kotlin/Wasm compiles a call to `js` only as the single expression of a function body, so such a body must stay as it
 * is.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
private fun IrSimpleFunction.isJavaScript(): Boolean {
    val statement =
        when (val body = body) {
            is IrBlockBody -> body.statements.singleOrNull()
            is IrExpressionBody -> body.expression
            else -> null
        }
    val call = ((statement as? IrReturn)?.value ?: statement) as? IrCall
    return call?.symbol?.owner?.fqNameWhenAvailable == jsFunction
}

/**
 * A class that a test runner can name: a class declared in a file or in another class, but not a local or anonymous
 * one.
 */
private fun IrClass.isTestClass(): Boolean =
    !isCompanion && fqNameWhenAvailable != null && (parent is IrClass || parent is IrFile)

/** The pattern of the nearest named class, or null for local and anonymous classes. */
private fun classOwner(clazz: IrClass): String? {
    val fqName = clazz.fqNameWhenAvailable?.asString()?.takeIf { it.isNotEmpty() } ?: return null
    val packageName = clazz.fileOrNull?.packageFqName?.asString() ?: return null
    val nestedName =
        when {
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
    val identifier =
        name
            .map { if (it.isJavaIdentifierPart()) it else '_' }
            .joinToString("")
            .let { if (it.isEmpty() || !it.first().isJavaIdentifierStart()) "_$it" else it }
    return identifier.replaceFirstChar(Char::uppercaseChar) + "Kt"
}
