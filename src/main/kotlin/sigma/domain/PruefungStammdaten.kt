package sigma.domain

import java.time.LocalDate

/** All information about a Pruefung except its ID. */
data class PruefungStammdaten(
    val datum: LocalDate,
    val name: String,
    val pruefer: Set<Benutzerkennung>,
    val art: BewertungArt,
    val studiengaenge: Set<String>,
) {
    init {
        require(name.isNotBlank()) { "The name is empty" }
        require(studiengaenge.none { it.isBlank() }) { "A Studiengang is empty" }
    }
}
