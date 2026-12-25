package org.xbery.artbeams.common.repository.keyvalue

import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Stores key-value pairs.
 * @author Radek Beran
 */
abstract class CachedKeyValueRepository {
    protected val logger: Logger = LoggerFactory.getLogger(this::class.java)
    protected var mapOpt: Map<String, String>? = null

    open fun reloadEntries(): Map<String, String> {
        logger.info("Loading entries")
        val entries = findAllEntries()
        val map = entries.toMap()
        mapOpt = map
        return map
    }

    open fun getEntries(): Map<String, String> = mapOpt ?: reloadEntries()

    /** Entries that are already in memory. Never loads them, so it also works without the database. */
    // Reason: must be open, a final method would read the empty field of the Spring proxy.
    open fun getLoadedEntries(): Map<String, String> = mapOpt.orEmpty()

    protected abstract fun findAllEntries(): Map<String, String>
}
