package sigma.application

private val BETWEEN_WORDS = Regex("[\\s\\p{Z}\\p{Cc},]+")

/**
 * The words of a search. Spaces, commas and control characters separate them, also the character
 * U+0000, which Postgres cannot read. Empty if the [text] contains nothing else.
 */
internal fun words(text: String): List<String> =
    text.split(BETWEEN_WORDS).filter { it.isNotEmpty() }
