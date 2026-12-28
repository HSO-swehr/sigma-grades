package sigma.ports

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer

/**
 * The Benutzerverzeichnis: all people whom the university knows (ADR 8). It cannot return all of
 * them, because not every source is able to.
 *
 * People who have left the university must be missing, because the configuration could give them
 * the Rolle Pruefungsamt. The only exception are students, who may still see their Bewertungen.
 */
interface BenutzerDirectory {
    fun find(kennung: Benutzerkennung): Benutzer?

    /**
     * Looks up many Kennungen at once, each with the result of [find]. The result only contains
     * the Kennungen that are known.
     */
    fun findMany(kennungen: Set<Benutzerkennung>): Map<Benutzerkennung, Benutzer>

    /** Finds many students at once. The result only contains the Matrikelnummern that are known. */
    fun findStudenten(matrikelnummern: Set<Matrikelnummer>): Map<Matrikelnummer, Benutzer>

    /**
     * Finds Pruefer, sorted by name and without those in [without]. Every one of the [words] must
     * occur in Vorname, Nachname or Kennung, upper and lower case are the same.
     */
    fun searchPruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ): List<Benutzer>

    /**
     * Finds students, sorted by name, also those who have left the university. Every one of the
     * [words] must occur in Vorname, Nachname or Matrikelnummer. Whether other spellings of a name
     * are found depends on the source (ADR 8).
     */
    fun searchStudenten(
        words: List<String>,
        limit: Int,
    ): List<Benutzer>
}
