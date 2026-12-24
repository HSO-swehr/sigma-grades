package sigma.domain

/** A person from the Benutzerverzeichnis. The [rolle] is `null` if it supplies none. */
data class Benutzer(
    val kennung: Benutzerkennung,
    val vorname: String,
    val nachname: String,
    val rolle: BenutzerRolle?,
) {
    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
    }

    /** Only the Kennung, because logs must not contain names or Matrikelnummern. */
    override fun toString() = "Benutzer(${kennung.value})"
}
