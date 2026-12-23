package sigma.ports

import sigma.domain.MatrikelnummerTaken
import sigma.domain.Person

/** Writes the Benutzerdatenbank. */
interface PersonRepository {
    /**
     * Adds the people, or updates them if their Kennung is known. All others stay unchanged.
     * Changes nothing if a Matrikelnummer already belongs to one of the others, and returns all
     * these cases.
     */
    fun addOrUpdate(people: List<Person>): List<MatrikelnummerTaken>
}
