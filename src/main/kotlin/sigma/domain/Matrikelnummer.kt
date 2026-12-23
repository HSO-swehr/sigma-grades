package sigma.domain

/**
 * Consists of digits without a leading zero, so that every number has only one notation: Excel drops
 * leading zeros in cells with numbers.
 */
@JvmInline
value class Matrikelnummer private constructor(
    val value: String,
) {
    companion object {
        private val FORMAT = Regex("[1-9][0-9]*")

        /** Ignores spaces around the number. Returns `null` if the text is not valid. */
        fun of(text: String): Matrikelnummer? =
            text.trim().takeIf(FORMAT::matches)?.let(::Matrikelnummer)
    }
}
