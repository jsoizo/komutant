package com.jsoizo.komutant.report

import kotlin.test.assertFalse
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class SchemaField(val type: String, val required: Boolean)

internal fun schemaDefinitions(schemaText: String, rootName: String): Map<String, JsonObject> {
    val root = Json.parseToJsonElement(schemaText).jsonObject
    return root.getValue("\$defs").jsonObject.mapValues { it.value.jsonObject } + (rootName to root)
}

internal fun JsonObject.strings(name: String): Set<String> =
    get(name)?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet()

internal fun describedFields(definitions: Map<String, JsonObject>): Map<String, Map<String, SchemaField>> {
    fun JsonObject.jsonType(): String {
        val definition =
            get("\$ref")?.let { definitions.getValue(it.jsonPrimitive.content.substringAfterLast('/')) } ?: this
        return definition.getValue("type").jsonPrimitive.content
    }
    return definitions.mapValues { (_, definition) ->
        val required = definition.strings("required")
        definition.getValue("properties").jsonObject.mapValues { (name, field) ->
            SchemaField(field.jsonObject.jsonType(), name in required)
        }
    }
}

/**
 * The fields that at least one of the [variants] of a sealed type writes. A field is required if every variant always
 * writes it.
 */
internal fun writtenFields(vararg variants: SerialDescriptor): Map<String, SchemaField> {
    val fieldsByVariant = variants.map { it.writtenFields() }
    return fieldsByVariant
        .flatMap { it.keys }
        .distinct()
        .associateWith { name ->
            val fields = fieldsByVariant.map { it[name] }
            SchemaField(
                fields.mapNotNull { it?.type }.distinct().single(),
                required = fields.all { it?.required == true },
            )
        }
}

internal fun SerialDescriptor.writtenFields(): Map<String, SchemaField> =
    elementNames.withIndex().associate { (index, name) ->
        val field = getElementDescriptor(index)
        val required = !isElementOptional(index)
        assertFalse(required && field.isNullable, "$name would be written as null")
        name to SchemaField(field.jsonType(), required)
    }

private fun SerialDescriptor.jsonType(): String =
    when (kind) {
        PrimitiveKind.BOOLEAN -> "boolean"
        PrimitiveKind.INT,
        PrimitiveKind.LONG -> "integer"
        PrimitiveKind.STRING,
        SerialKind.ENUM -> "string"
        StructureKind.LIST -> "array"
        StructureKind.MAP,
        StructureKind.CLASS -> "object"
        else -> error("no JSON type for $kind")
    }
