package sigma.application

import sigma.domain.hasInvisibleCharacters

/** The most characters that somebody can enter as a Begründung (user story U15). */
const val MAX_BEGRUENDUNG_LENGTH = 500

/** Every kind of space, tab and line break. */
private val SPACES = Regex("(?U)\\s+")

/**
 * The Begründung that somebody has [entered] for an action. It is stored forever, so there are
 * rules for it. They only hold for new input: an `Aenderungsvorgang` does not know them, because it
 * also belongs to the events that are already stored (ADR 5).
 */
class EnteredBegruendung(
    entered: String,
) {
    /** What is stored: one line, with a single space between two words. */
    val text: String = entered.replace(SPACES, " ").trim(' ')

    /** Why the [text] cannot be stored, or `null` if it can. */
    val error: BegruendungError? =
        when {
            text.isEmpty() -> BegruendungError.MISSING
            text.hasInvisibleCharacters() -> BegruendungError.INVISIBLE_CHARACTERS
            // Characters outside of the basic plane count once, although they are two [Char]s.
            text.codePointCount(0, text.length) > MAX_BEGRUENDUNG_LENGTH ->
                BegruendungError.TOO_LONG
            else -> null
        }

    /** Without the text, because it can contain names or Bewertungen. */
    override fun toString() = "EnteredBegruendung"
}

enum class BegruendungError {
    /** Spaces and line breaks alone are none. */
    MISSING,

    /** Also the character U+0000, which Postgres cannot store. */
    INVISIBLE_CHARACTERS,

    /** Longer than [MAX_BEGRUENDUNG_LENGTH]. It is never cut off. */
    TOO_LONG,
}
