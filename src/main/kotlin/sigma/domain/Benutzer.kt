package sigma.domain

/** A person from the Benutzerverzeichnis. The [rolle] is `null` if it supplies none. */
data class Benutzer(
    val kennung: Benutzerkennung,
    val vorname: String,
    val nachname: String,
    val rolle: BenutzerRolle?,
) {
    val name: PersonName get() = PersonName(vorname, nachname)

    /** Only students have one. */
    val matrikelnummer: Matrikelnummer? get() = (rolle as? BenutzerRolle.Student)?.matrikelnummer

    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
    }

    /** Only the Kennung, because logs must not contain names or Matrikelnummern. */
    override fun toString() = "Benutzer(${kennung.value})"
}

/** Vorname and Nachname, from a file or from the Benutzerverzeichnis. */
data class PersonName(
    val vorname: String,
    val nachname: String,
) {
    /** Without the name, because logs must not contain it. */
    override fun toString() = "PersonName"
}
