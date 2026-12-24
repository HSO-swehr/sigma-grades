package sigma.domain

import java.time.LocalDate

/** All information about a Pruefung (requirements, section 4.1). Its [id] never changes. */
data class PruefungStammdaten(
    val id: PruefungId,
    val datum: LocalDate,
    val name: String,
    val pruefer: Set<Benutzerkennung>,
    val art: BewertungArt,
    val studiengaenge: Set<StudiengangId>,
) {
    init {
        require(name.isNotBlank()) { "The name is empty" }
    }
}
