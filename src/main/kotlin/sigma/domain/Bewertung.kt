package sigma.domain

import sigma.domain.BewertungArt.BENOTET
import sigma.domain.BewertungArt.UNBENOTET
import java.math.BigDecimal
import java.text.Normalizer

/** The Art der Bewertung of a Pruefungsblock. */
enum class BewertungArt {
    BENOTET,
    UNBENOTET,
}

/**
 * All possible Bewertungen, with the [arten] that allow them (requirements, section 5). The
 * [notation] is the one of the requirements. Stored events have names of their own for the
 * Bewertungen, so the notation can change without them.
 */
enum class Bewertung(
    val notation: String,
    vararg arten: BewertungArt,
) {
    NOTE_1_0("1,0", BENOTET),
    NOTE_1_3("1,3", BENOTET),
    NOTE_1_7("1,7", BENOTET),
    NOTE_2_0("2,0", BENOTET),
    NOTE_2_3("2,3", BENOTET),
    NOTE_2_7("2,7", BENOTET),
    NOTE_3_0("3,0", BENOTET),
    NOTE_3_3("3,3", BENOTET),
    NOTE_3_7("3,7", BENOTET),
    NOTE_4_0("4,0", BENOTET),
    NOTE_4_3("4,3", BENOTET),
    NOTE_4_7("4,7", BENOTET),
    NOTE_5_0("5,0", BENOTET),
    BESTANDEN("bestanden", UNBENOTET),
    NICHT_BESTANDEN("nicht bestanden", UNBENOTET),
    KRANK("krank", BENOTET, UNBENOTET),
    FEHLT("fehlt", BENOTET, UNBENOTET),
    TAEUSCHUNG("taeuschung", BENOTET, UNBENOTET),
    ;

    val arten: Set<BewertungArt> = arten.toSet()

    companion object {
        /** No notation of a Bewertung is longer. A longer text is not looked at. */
        private const val MAX_LENGTH = 20

        private val NUMBER = Regex("[0-9]+([.,][0-9]+)?")

        /** Every kind of space, also one that does not break a line. */
        private val SPACES = Regex("(?U)\\s+")

        private val BY_NOTATION = entries.associateBy { it.notation }

        /** The Noten by their value. Other Bewertungen are no numbers. */
        private val NOTEN =
            entries.mapNotNull { note -> number(note.notation)?.let { it to note } }

        /**
         * Reads a Bewertung as people write it, or returns `null` (user story U8):
         *
         * - Upper and lower case, spaces at the edges and further spaces between words do not
         *   count.
         * - `täuschung` is `taeuschung`.
         * - A number is the Note with the same value, with a comma or a dot: `1,3`, `1.3`, `2`
         *   and `1,30`. Nothing is rounded, so `1,34` is no Note.
         */
        fun of(text: String): Bewertung? {
            if (text.length > MAX_LENGTH) return null
            val words =
                Normalizer
                    .normalize(text, Normalizer.Form.NFC)
                    .lowercase()
                    .trim()
                    .replace(SPACES, " ")
                    .replace("täuschung", "taeuschung")
            val value = number(words) ?: return BY_NOTATION[words]
            return NOTEN.find { it.first.compareTo(value) == 0 }?.second
        }

        private fun number(text: String): BigDecimal? =
            text.takeIf(NUMBER::matches)?.replace(',', '.')?.toBigDecimal()
    }
}
