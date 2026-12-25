package org.xbery.artbeams.search.repository

/**
 * Matches Czech words regardless of their form, e.g. "migréna" also finds "migréně" and "spánek" finds "spánku" and "spánkové".
 *
 * Reason: PostgreSQL has no Czech stemmer and Heroku Postgres does not allow a custom dictionary. Removing the usual endings
 * is not a full linguistic solution (e.g. "kniha" does not find "knize"), but it needs no dictionary and no DB extension.
 * All words here are normalized by [SearchNormalization], so endings have no diacritics.
 * @author Radek Beran
 */
internal object CzechWordForms {
    private const val MIN_STEM_LENGTH = 3

    /** A stem of this length is specific enough to find also derived words ("migren" - "migrenozni"). */
    private const val MIN_PREFIX_LENGTH = 5
    private const val MAX_WORDS = 8

    /** Endings of adjectives derived from nouns (spánek - spánkový). The noun must stay long enough ("nový" is not "n" + "ový"). */
    private val DERIVED_ENDINGS = "oveho ovemu ovych ovymi ovem ovym ovou ova ove ovi ovo ovy".split(" ")
    private const val MIN_DERIVED_STEM_LENGTH = 4

    /** From the longest one, so the whole ending is removed. */
    private val ENDINGS = "eho emu iho imu ami emi imi ymi ach ech ich ych am em im um ym ou a e i o u y".split(" ")
    private val ANY_ENDING = (DERIVED_ENDINGS + ENDINGS).joinToString("|", "(", ")?")

    private val WORD_SEPARATOR = Regex("[^\\p{L}\\p{N}]+")

    /** Vowel "e" that is only in some forms: spánek - spánku, týden - týdnu. */
    private val FLEETING_VOWEL = Regex("^(.*[^aeiouy])e([kcn])$")
    private val PLACE_OF_FLEETING_VOWEL = Regex("^(.*[^aeiouy])([kcn])$")

    /**
     * Words of the normalized query. Short words (prepositions, conjunctions) are used only when there is nothing longer.
     */
    fun words(normalizedQuery: String): List<String> {
        val words = normalizedQuery.split(WORD_SEPARATOR).filter { it.isNotEmpty() }.distinct()
        return words.filter { it.length >= MIN_STEM_LENGTH }.ifEmpty { words }.take(MAX_WORDS)
    }

    /** PostgreSQL regular expression that matches exactly the given word. */
    fun exactPattern(word: String): String = "\\m$word\\M"

    /**
     * PostgreSQL regular expression that matches forms of the given word. The word contains only letters and digits, see [words].
     */
    fun formsPattern(word: String): String {
        if (word.length < MIN_STEM_LENGTH || word.any { it.isDigit() }) {
            return exactPattern(word)
        }
        return stems(word).joinToString("|", "\\m(", ")") { stem ->
            // Reason: A short stem is the start of many unrelated words ("hlav" - "hlavni"), so only known endings are allowed.
            if (stem.length >= MIN_PREFIX_LENGTH) stem else "$stem$ANY_ENDING\\M"
        }
    }

    private fun stems(word: String): List<String> {
        val stem = removeEnding(word, DERIVED_ENDINGS, MIN_DERIVED_STEM_LENGTH)
            ?: removeEnding(word, ENDINGS, MIN_STEM_LENGTH)
            ?: word
        val otherStem = FLEETING_VOWEL.replace(stem, "$1$2").takeIf { it != stem }
            ?: PLACE_OF_FLEETING_VOWEL.replace(stem, "$1e$2")
        return listOf(stem, otherStem).filter { it.length >= MIN_STEM_LENGTH }.distinct()
    }

    private fun removeEnding(word: String, endings: List<String>, minStemLength: Int): String? = endings
        .firstOrNull { word.endsWith(it) && word.length - it.length >= minStemLength }
        ?.let { word.removeSuffix(it) }
}
