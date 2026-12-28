package sigma.domain

/**
 * Who carries out an action with which Rolle, and why. It is stored with every event of the action,
 * because the Eventlog must show this for each change (requirements, section 3).
 */
// Q: should be named Aenderungsprotokoll
data class Vorgang(
    val kennung: Benutzerkennung,
    val rolle: BenutzerRolle,
    val begruendung: String,
) {
    init {
        require(begruendung.isNotBlank()) { "The Begründung is empty" }
    }

    /** Only the Kennung, because the Begründung can contain names or Bewertungen. */
    override fun toString() = "Vorgang(${kennung.value})"
}
