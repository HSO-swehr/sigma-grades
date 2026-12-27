package sigma.domain

import java.time.LocalDate
import java.time.LocalTime

/**
 * All information about a Pruefungsblock (requirements, section 4.1). Its Semester is not part of
 * it, because it follows from the Datum. Checks only what always holds, because stored events are
 * read with this type. The limits for input are in the `StammdatenRules`.
 */
data class PruefungsblockStammdaten(
    val datum: LocalDate,
    /** To the minute. */
    val beginn: LocalTime,
    /** In the order of the input. */
    val namen: List<String>,
    val pruefer: Set<Benutzerkennung>,
    val art: BewertungArt,
    val studiengaenge: Set<StudiengangId>,
) {
    init {
        require(beginn.second == 0 && beginn.nano == 0) { "The Beginn has seconds" }
        requireNamen(namen)
    }
}

/** What always holds for the names of a Pruefungsblock. The messages do not contain them. */
internal fun requireNamen(namen: List<String>) {
    require(namen.isNotEmpty()) { "There is no name" }
    require(namen.none { it.isBlank() }) { "A name is empty" }
    require(namen.distinct().size == namen.size) { "A name occurs twice" }
}
