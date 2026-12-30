package org.xbery.artbeams.mcp.server

import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.cfg.DateTimeFeature
import tools.jackson.databind.json.JsonMapper

/**
 * JSON of the MCP server: only maps, lists and simple values.
 * Reason of the own mapper: the common one describes each Kotlin class by reflection, which needs megabytes of memory.
 * @author Radek Beran
 */
internal object McpJson {
    private val mapper: JsonMapper = JsonMapper
        .builder()
        .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .build()

    fun read(json: ByteArray): JsonNode = mapper.readTree(json)

    fun read(json: String): JsonNode = mapper.readTree(json)

    fun write(value: Any): String = mapper.writeValueAsString(value)

    /** Value of a node as a map, a list or a simple value. */
    fun toValue(node: JsonNode): Any? = mapper.treeToValue(node, Any::class.java)
}
