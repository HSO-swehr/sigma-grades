package sigma.ports

import sigma.domain.BenutzerSourceResult

/** Supplies the Benutzer for updating the Benutzerdatenbank. */
interface BenutzerSource {
    /** Valid Benutzer have different Kennungen and different Matrikelnummern. */
    fun read(): BenutzerSourceResult
}
