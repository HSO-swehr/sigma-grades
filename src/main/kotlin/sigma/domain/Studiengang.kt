package sigma.domain

/** An entry of the fixed list of all Studiengaenge, for example "Angewandte Informatik". */
data class Studiengang(
    val id: StudiengangId,
    val name: String,
) {
    init {
        require(name.isNotBlank()) { "The name of the Studiengang is empty" }
    }
}

/**
 * The ID of a Studiengang. Students and Pruefungsbloecke only refer to it, so they stay readable if
 * the Studiengang is removed from the list. It was in the list when it was entered.
 *
 * It never ends with a digit, because the digits at the end of `AI-B3` are the Fachsemester of a
 * student.
 */
@JvmInline
value class StudiengangId private constructor(
    val value: String,
) {
    companion object {
        /** Ignores spaces around the text. Returns `null` if it is not valid. */
        fun of(text: String): StudiengangId? =
            text
                .trim()
                .takeIf { it.isNotEmpty() && !it.hasInvisibleCharacters() }
                ?.takeIf { it.last() !in '0'..'9' }
                ?.let(::StudiengangId)
    }
}
