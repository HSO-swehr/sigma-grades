package sigma.ports

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung

/** Reads the Benutzerdatenbank. */
fun interface BenutzerDirectory {
    fun find(kennung: Benutzerkennung): Benutzer?
}
