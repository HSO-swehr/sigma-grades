package sigma.domain

import java.time.LocalDate

/** What a student sees of a Pruefungsblock after its Abschluss: the own [bewertung]. */
data class EigeneBewertung(
    /** All names of the Pruefungsblock, in the order of the input. */
    val namen: List<String>,
    val datum: LocalDate,
    val bewertung: Bewertung,
) {
    init {
        requireNamen(namen)
    }

    /** Without the data, because logs must not contain Bewertungen or names. */
    override fun toString() = "EigeneBewertung"
}
