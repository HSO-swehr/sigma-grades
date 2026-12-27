package sigma.domain

/**
 * User name for the login. Upper and lower case are the same, so it only contains lower case.
 *
 * It has an order for the same reason as a [Matrikelnummer].
 */
@JvmInline
value class Benutzerkennung private constructor(
    val value: String,
) : Comparable<Benutzerkennung> {
    override fun compareTo(other: Benutzerkennung): Int = value.compareTo(other.value)

    companion object {
        /** Returns `null` if the text is empty or contains spaces or invisible characters. */
        fun of(text: String): Benutzerkennung? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
                ?.takeIf { !it.hasInvisibleCharacters() }
                ?.let { Benutzerkennung(foldCase(it)) }
    }
}
