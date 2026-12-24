package sigma.domain

/** What has happened to a Pruefung (architecture, section 5.2.2). */
sealed class PruefungEvent {
    /** Only the type, because logs must not contain Bewertungen, names or Matrikelnummern. */
    final override fun toString(): String = javaClass.simpleName
}

data class PruefungAngelegt(
    val stammdaten: PruefungStammdaten,
) : PruefungEvent()

data class PruefungStammdatenGeaendert(
    val alt: PruefungStammdaten,
    val neu: PruefungStammdaten,
) : PruefungEvent() {
    init {
        require(alt.id == neu.id) { "The ID is different" }
        require(alt != neu) { "The Stammdaten are the same" }
    }
}

data class PruefungEntfernt(
    val stammdaten: PruefungStammdaten,
) : PruefungEvent()

data class BewertungEingetragen(
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
) : PruefungEvent()

data class BewertungGeaendert(
    val matrikelnummer: Matrikelnummer,
    val alt: Bewertung,
    val neu: Bewertung,
) : PruefungEvent() {
    init {
        require(alt != neu) { "The Bewertung is the same" }
    }
}

data class BewertungGeloescht(
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
) : PruefungEvent()

/** The name comes from the uploaded file and differs from the Benutzerverzeichnis (ADR 12). */
data class AbweichenderNameBestaetigt(
    val matrikelnummer: Matrikelnummer,
    val vorname: String,
    val nachname: String,
) : PruefungEvent() {
    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
    }
}

data class PruefungAbgeschlossen(
    val anzahlBewertungen: Int,
) : PruefungEvent() {
    init {
        require(anzahlBewertungen > 0) { "There is no Bewertung" }
    }
}

data object PruefungAbschlussAufgehoben : PruefungEvent()
