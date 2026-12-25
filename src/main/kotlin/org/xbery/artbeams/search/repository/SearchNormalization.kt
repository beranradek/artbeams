package org.xbery.artbeams.search.repository

import org.jooq.Field
import org.jooq.impl.DSL

/**
 * Removes diacritics and differences in case, so "spanek" matches "Spánek".
 *
 * Reason: The same table of characters is used for the query and in SQL. The `unaccent` extension would be shorter, but its
 * schema differs (Heroku uses heroku_ext). The search index is small, so an index for the expression is not needed.
 * @author Radek Beran
 */
internal object SearchNormalization {
    private const val ACCENTED = "áäčďéěëíľĺňóôöřŕšťúůüýžÁÄČĎÉĚËÍĽĹŇÓÔÖŘŔŠŤÚŮÜÝŽ"
    private const val PLAIN = "aacdeeeillnooorrstuuuyzaacdeeeillnooorrstuuuyz"

    fun normalize(text: String): String = text
        .trim()
        .map { char -> ACCENTED.indexOf(char).let { if (it >= 0) PLAIN[it] else char } }
        .joinToString("")
        .lowercase()

    fun normalize(field: Field<String?>): Field<String?> = DSL.lower(DSL.translate(field, ACCENTED, PLAIN))
}
