package org.xbery.artbeams.mcp.server

import java.math.BigDecimal
import java.time.Instant
import java.time.format.DateTimeParseException

/** Error in arguments or data that the agent can correct. The message is sent to the agent. */
class ToolInputException(
    message: String,
    /** Other data for the correction, for example lines with mistakes. */
    val details: Map<String, Any?> = emptyMap(),
    /** Object that was changed although the call failed. The change is recorded for audit. */
    val changed: ChangedObject? = null
) : RuntimeException(message)

/**
 * Arguments of a tool as a JSON schema. Unknown arguments, wrong types and too long texts are refused before the tool runs.
 * @author Radek Beran
 */
class ToolInput(
    build: ToolInput.() -> Unit
) {
    private val properties = linkedMapOf<String, Map<String, Any>>()
    private val required = mutableListOf<String>()

    init {
        build()
    }

    fun string(
        name: String,
        description: String,
        maxLength: Int,
        required: Boolean = false,
        nullable: Boolean = false,
        pattern: String? = null,
        values: List<String>? = null
    ) = add(
        name,
        required,
        buildMap {
            putType("string", nullable)
            put("description", description)
            put("maxLength", maxLength)
            if (required) put("minLength", 1)
            pattern?.let { put("pattern", it) }
            values?.let { put("enum", it) }
        }
    )

    fun id(name: String, description: String) = string(name, description, MAX_ID_LENGTH, required = true)

    fun integer(name: String, description: String, minimum: Int, maximum: Int, required: Boolean = false, nullable: Boolean = false) = add(
        name,
        required,
        buildMap {
            putType("integer", nullable)
            put("description", description)
            put("minimum", minimum)
            put("maximum", maximum)
        }
    )

    fun price(name: String, description: String, required: Boolean = false, nullable: Boolean = false) = add(
        name,
        required,
        buildMap {
            putType("number", nullable)
            put("description", description)
            put("minimum", 0)
            put("maximum", MAX_PRICE)
            put("multipleOf", PRICE_STEP)
        }
    )

    fun boolean(name: String, description: String) = add(name, false, mapOf("type" to "boolean", "description" to description))

    fun time(name: String, description: String, nullable: Boolean = false) =
        string(name, "$description Time in ISO 8601 with a zone, for example 2026-12-31T08:00:00Z.", MAX_TIME_LENGTH, nullable = nullable)

    fun strings(name: String, description: String, maxLength: Int, maxItems: Int = MAX_ITEMS) = add(
        name,
        false,
        mapOf(
            "type" to "array",
            "description" to description,
            "items" to mapOf("type" to "string", "minLength" to 1, "maxLength" to maxLength),
            "maxItems" to maxItems
        )
    )

    fun objects(name: String, description: String, required: Boolean, item: ToolInput, maxItems: Int = MAX_ITEMS) = add(
        name,
        required,
        mapOf("type" to "array", "description" to description, "items" to item.schema(), "minItems" to 1, "maxItems" to maxItems)
    )

    fun page() {
        integer("offset", "Number of records to skip. Default 0.", 0, Int.MAX_VALUE / 2)
        integer("limit", "Maximum number of returned records. Default $DEFAULT_LIMIT.", 1, MAX_LIMIT)
    }

    fun schema(): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to properties.toMap(),
        "required" to required.toList(),
        "additionalProperties" to false
    )

    /** Mistakes in arguments, empty when they match [schema]. */
    fun findErrors(arguments: Map<String, Any?>): List<String> = ToolInputValidator.findErrors(schema(), arguments)

    private fun add(name: String, isRequired: Boolean, definition: Map<String, Any>) {
        check(properties.put(name, definition) == null) { "Argument $name is defined twice" }
        if (isRequired) required += name
    }

    private fun MutableMap<String, Any>.putType(type: String, nullable: Boolean) {
        put("type", if (nullable) listOf(type, "null") else type)
    }

    companion object {
        const val DEFAULT_LIMIT = 20
        const val MAX_LIMIT = 100
        const val MAX_ID_LENGTH = 40
        const val MAX_ITEMS = 50
        private const val MAX_TIME_LENGTH = 40
        private const val MAX_PRICE = 1_000_000
        private val PRICE_STEP = BigDecimal("0.01")
    }
}

/**
 * Arguments that passed the schema. An argument that is missing keeps the current value, null or an empty text clears it.
 * @author Radek Beran
 */
class ToolArguments(
    val values: Map<String, Any?>
) {
    fun has(name: String): Boolean = name in values

    fun string(name: String): String? = values[name] as? String

    fun requireString(name: String): String = string(name)?.takeIf { it.isNotBlank() } ?: throw ToolInputException("Argument $name must not be empty")

    fun string(name: String, current: String): String = if (has(name)) requireString(name) else current

    /** Text that can be empty. */
    fun text(name: String, current: String): String = if (has(name)) string(name).orEmpty() else current

    fun optional(name: String, current: String?): String? = if (has(name)) string(name)?.trim()?.ifEmpty { null } else current

    fun boolean(name: String, current: Boolean): Boolean = values[name] as? Boolean ?: current

    fun int(name: String, current: Int): Int = (values[name] as? Number)?.toInt() ?: current

    fun optionalInt(name: String, current: Int?): Int? = if (has(name)) (values[name] as? Number)?.toInt() else current

    fun optionalPrice(name: String, current: BigDecimal?): BigDecimal? =
        if (has(name)) (values[name] as? Number)?.let { BigDecimal(it.toString()) } else current

    fun optionalTime(name: String, current: Instant?): Instant? = if (has(
            name
        )
    ) {
        string(name)?.ifBlank { null }?.let { parseTime(name, it) }
    } else {
        current
    }

    fun strings(name: String, current: List<String>): List<String> =
        (values[name] as? List<*>)?.filterIsInstance<String>()?.distinct() ?: current

    @Suppress("UNCHECKED_CAST")
    fun objects(name: String): List<ToolArguments>? =
        (values[name] as? List<*>)?.filterIsInstance<Map<*, *>>()?.map { ToolArguments(it as Map<String, Any?>) }

    private fun parseTime(name: String, value: String): Instant = try {
        Instant.parse(value)
    } catch (_: DateTimeParseException) {
        throw ToolInputException("Argument $name must be a time in ISO 8601 with a zone, for example 2026-12-31T08:00:00Z")
    }
}
