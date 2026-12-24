package sigma.application

import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer

/** Who carries out a use case. The Rolle was read for the current request (ADR 10). */
data class AngemeldeterBenutzer(
    val kennung: Benutzerkennung,
    val vorname: String,
    val nachname: String,
    val rolle: BenutzerRolle,
) {
    val matrikelnummer: Matrikelnummer? get() = (rolle as? BenutzerRolle.Student)?.matrikelnummer

    /** Only the Kennung, because logs must not contain names or Matrikelnummern. */
    override fun toString() = "AngemeldeterBenutzer(${kennung.value})"
}
