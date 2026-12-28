package sigma.domain

import java.time.LocalDate

/** What the Pruefungsamt sees of a [bewertung] in the Uebersicht pro Person. */
data class StudentBewertung(
    /** The ID of the Pruefungsblock. */
    val id: PruefungsblockId,
    /** All names of the Pruefungsblock, in the order of the input. */
    val namen: List<String>,
    val datum: LocalDate,
    val zustand: ZustandPruefungsblock,
    val bewertung: Bewertung,
) {
    init {
        requireNamen(namen)
    }

    /** Only the ID, because logs must not contain Bewertungen or names. */
    override fun toString() = "StudentBewertung($id)"
}
