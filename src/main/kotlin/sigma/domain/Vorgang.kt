package sigma.domain

/** Who carries out an action with which Rolle, and why. Applies to all events of the action. */
data class Vorgang(
    val kennung: Benutzerkennung,
    val rolle: Rolle,
    val begruendung: String,
) {
    init {
        require(begruendung.isNotBlank()) { "The Begründung is empty" }
    }

    /** Only the Kennung, because the Begründung can contain names or Bewertungen. */
    override fun toString() = "Vorgang(${kennung.value})"
}
