package sigma.domain

/** What has happened to a Pruefungsblock (architecture, section 5.2.2). */
sealed class PruefungsblockEvent {
    /** Only the type, because logs must not contain Bewertungen, names or Matrikelnummern. */
    final override fun toString(): String = javaClass.simpleName
}

data class PruefungsblockAngelegt(
    val stammdaten: PruefungsblockStammdaten,
) : PruefungsblockEvent()

data class PruefungsblockStammdatenGeaendert(
    val alt: PruefungsblockStammdaten,
    val neu: PruefungsblockStammdaten,
) : PruefungsblockEvent() {
    init {
        require(alt != neu) { "The Stammdaten are the same" }
    }
}

/** The last event of a Pruefungsblock: it stays removed (ADR 6). */
data class PruefungsblockEntfernt(
    val stammdaten: PruefungsblockStammdaten,
) : PruefungsblockEvent()

data class BewertungEingetragen(
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
) : PruefungsblockEvent()

data class BewertungGeaendert(
    val matrikelnummer: Matrikelnummer,
    val alt: Bewertung,
    val neu: Bewertung,
) : PruefungsblockEvent() {
    init {
        require(alt != neu) { "The Bewertung is the same" }
    }
}

data class BewertungGeloescht(
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
) : PruefungsblockEvent()

/** The name comes from the uploaded file and differs from the Benutzerverzeichnis (ADR 12). */
data class AbweichenderNameBestaetigt(
    val matrikelnummer: Matrikelnummer,
    val vorname: String,
    val nachname: String,
) : PruefungsblockEvent() {
    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
    }
}

data class PruefungsblockAbgeschlossen(
    val anzahlBewertungen: Int,
) : PruefungsblockEvent() {
    init {
        require(anzahlBewertungen > 0) { "There is no Bewertung" }
    }
}

data object PruefungsblockAbschlussAufgehoben : PruefungsblockEvent()
