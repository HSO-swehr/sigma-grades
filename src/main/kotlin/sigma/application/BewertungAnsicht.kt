package sigma.application

import sigma.domain.Benutzer
import sigma.domain.Bewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockBewertungen
import java.text.Collator
import java.util.Locale

/** A stored Bewertung with the name of its student, as the pages show it. */
data class BewertungAnsicht(
    val matrikelnummer: Matrikelnummer,
    /** `null` if the student is missing in the Benutzerverzeichnis. */
    val name: PersonName?,
    val bewertung: Bewertung,
) {
    /** Without the data, because logs must not contain Bewertungen, names or Matrikelnummern. */
    override fun toString() = "BewertungAnsicht"
}

/**
 * The [bewertungen] with the names of the [studenten], sorted by Nachname, Vorname and
 * Matrikelnummer. Those who are missing in the Benutzerverzeichnis come last.
 */
fun ansichten(
    bewertungen: Map<Matrikelnummer, Bewertung>,
    studenten: Map<Matrikelnummer, Benutzer>,
): List<BewertungAnsicht> {
    // Sorts like German text: ä is next to a and not after z.
    val german = Collator.getInstance(Locale.GERMAN)
    return bewertungen
        .map { (matrikelnummer, bewertung) ->
            BewertungAnsicht(matrikelnummer, studenten[matrikelnummer]?.name, bewertung)
        }.sortedWith(
            compareBy<BewertungAnsicht> { it.name == null }
                .thenBy(german) { it.name?.nachname.orEmpty() }
                .thenBy(german) { it.name?.vorname.orEmpty() }
                .thenBy { it.matrikelnummer.value.toBigInteger() },
        )
}

/** Only the values, without the events that have set them. */
val PruefungsblockBewertungen.werte: Map<Matrikelnummer, Bewertung>
    get() = bewertungen.mapValues { it.value.bewertung }
