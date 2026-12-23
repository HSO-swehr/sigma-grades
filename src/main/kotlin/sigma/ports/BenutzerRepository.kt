package sigma.ports

import sigma.domain.Benutzer
import sigma.domain.MatrikelnummerTaken

/** Writes the Benutzerdatenbank. */
interface BenutzerRepository {
    /**
     * Adds the Benutzer, or updates them if their Kennung is known. All others stay unchanged.
     * Changes nothing if a Matrikelnummer already belongs to one of the others, and returns all
     * these cases.
     */
    fun addOrUpdate(benutzer: List<Benutzer>): List<MatrikelnummerTaken>
}
