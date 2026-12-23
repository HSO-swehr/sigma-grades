package sigma.ports

import sigma.domain.PersonSourceResult

/** Supplies the people for updating the Benutzerdatenbank. */
interface PersonSource {
    /** Valid people have different Kennungen and different Matrikelnummern. */
    fun read(): PersonSourceResult
}
