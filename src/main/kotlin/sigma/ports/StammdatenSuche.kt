package sigma.ports

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung

/**
 * Finds what can be selected for the Stammdaten of a Pruefung. Every one of the words must occur,
 * upper and lower case are the same. The results are sorted and do not contain those in `without`.
 */
interface StammdatenSuche {
    /** Searches in Vorname, Nachname and Kennung of all active Benutzer with the Rolle Pruefer. */
    fun pruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ): List<Benutzer>

    /** Searches in the Studiengaenge of the Benutzerdatenbank and of all existing Pruefungen. */
    fun studiengaenge(
        words: List<String>,
        without: Set<String>,
        limit: Int,
    ): List<String>
}
