package org.xbery.artbeams.mcp.server

import java.math.BigDecimal

/**
 * Checks arguments against the schemas that [ToolInput] creates. It knows only the keywords used there and fails for any other one.
 * Reason: a general validator of JSON schemas would add several libraries to the application only for these few rules.
 * @author Radek Beran
 */
internal object ToolInputValidator {
    private val NO_CHECK = setOf("type", "description")

    fun findErrors(schema: Map<String, Any>, arguments: Map<String, Any?>): List<String> = findInValue("arguments", schema, arguments)

    private fun findInValue(path: String, schema: Map<*, *>, value: Any?): List<String> {
        val types = (schema["type"] as? List<*>) ?: listOf(schema["type"])
        if (types.none { isOfType(it as String, value) }) return listOf("$path must be ${types.joinToString(" or ")}")
        if (value == null) return emptyList()
        if (value is String && FORBIDDEN_CHARACTER.containsMatchIn(value)) return listOf("$path has a control character")
        return if (value is Map<*, *>) {
            findInObject(
                path,
                schema,
                value
            )
        } else {
            schema.flatMap { (keyword, rule) -> check(path, keyword as String, rule, value) }
        }
    }

    private fun findInObject(path: String, schema: Map<*, *>, value: Map<*, *>): List<String> {
        val properties = schema["properties"] as Map<*, *>
        val missing = (schema["required"] as List<*>).filter { it !in value }.map { "$path.$it is required" }
        return missing + value.flatMap { (name, item) ->
            (properties[name] as? Map<*, *>)?.let { findInValue("$path.$name", it, item) }
                ?: listOf("$path.${name.toString().take(MAX_NAME_LENGTH)} is not known")
        }
    }

    private fun check(path: String, keyword: String, rule: Any?, value: Any): List<String> {
        val error = when (keyword) {
            "minLength" -> "must not be empty".takeIf { (value as String).length < rule as Int }

            "maxLength" -> "can have at most $rule characters".takeIf { (value as String).length > rule as Int }

            "pattern" -> "must match $rule".takeUnless { Regex(rule as String).matches(value as String) }

            "enum" -> "must be one of ${(rule as List<*>).joinToString(", ")}".takeIf { value !in rule }

            "minimum" -> "must be at least $rule".takeIf { toDecimal(value) < toDecimal(rule) }

            "maximum" -> "can be at most $rule".takeIf { toDecimal(value) > toDecimal(rule) }

            // Reason: a number such as 1e-99999999 is short, but work with its decimal places takes minutes and much memory.
            // Only decimal places are compared, so the rule must be a power of ten.
            "multipleOf" -> "must be a multiple of $rule".takeIf { toDecimal(value).stripTrailingZeros().scale() > toDecimal(rule).scale() }

            "minItems" -> "must have at least $rule items".takeIf { (value as List<*>).size < rule as Int }

            "maxItems" -> "can have at most $rule items".takeIf { (value as List<*>).size > rule as Int }

            "items" -> return (value as List<*>)
                .take(
                    ToolInput.MAX_ITEMS
                ).flatMapIndexed { i, item -> findInValue("$path[$i]", rule as Map<*, *>, item) }

            else -> if (keyword in NO_CHECK) null else error("Keyword $keyword of the schema is not supported")
        }
        return listOfNotNull(error?.let { "$path $it" })
    }

    private fun isOfType(type: String, value: Any?): Boolean = when (type) {
        "null" -> value == null
        "string" -> value is String
        "boolean" -> value is Boolean
        "number" -> value is Number
        "integer" -> value is Number && toDecimal(value).stripTrailingZeros().scale() <= 0
        "array" -> value is List<*>
        "object" -> value is Map<*, *>
        else -> error("Type $type of the schema is not supported")
    }

    private fun toDecimal(value: Any?): BigDecimal = BigDecimal(value.toString())

    private const val MAX_NAME_LENGTH = 60

    /** Reason: XML does not allow these characters, one in the title of a public article would break the whole feed.xml. */
    private val FORBIDDEN_CHARACTER = Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]")
}
