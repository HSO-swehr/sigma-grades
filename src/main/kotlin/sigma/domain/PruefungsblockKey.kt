package sigma.domain

import java.time.LocalDate
import java.time.LocalTime

/**
 * What tells whether a Pruefungsblock exists already: the same Datum, the same Beginn and the same
 * names in any order (requirements, section 4.1). Pruefer, Art and Studiengaenge do not count.
 */
data class PruefungsblockKey(
    val datum: LocalDate,
    val beginn: LocalTime,
    val namen: Set<String>,
) {
    /** Without the names, which logs must not contain. */
    override fun toString() = "PruefungsblockKey($datum, $beginn)"
}

val PruefungsblockStammdaten.key: PruefungsblockKey
    get() = PruefungsblockKey(datum, beginn, namen.toSet())
