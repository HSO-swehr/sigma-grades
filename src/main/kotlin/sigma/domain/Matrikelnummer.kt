package sigma.domain

/**
 * Consists of digits without a leading zero, so that every number has only one notation: Excel drops
 * leading zeros in cells with numbers.
 *
 * It has an order, because a set or a map needs one to stay fast with keys that share a hash code.
 * Such Matrikelnummern are easy to compute, and requests can contain thousands of them.
 */
@JvmInline
value class Matrikelnummer private constructor(
    val value: String,
) : Comparable<Matrikelnummer> {
    /** The order of the numbers: without leading zeros, the longer one is the greater one. */
    override fun compareTo(other: Matrikelnummer): Int =
        compareValuesBy(this, other, { it.value.length }, { it.value })

    companion object {
        private val FORMAT = Regex("[1-9][0-9]*")

        /** Ignores spaces around the number. Returns `null` if the text is not valid. */
        fun of(text: String): Matrikelnummer? =
            text.trim().takeIf(FORMAT::matches)?.let(::Matrikelnummer)
    }
}
