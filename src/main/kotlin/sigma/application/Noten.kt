package sigma.application

import sigma.domain.EigeneBewertung
import sigma.domain.Semester
import sigma.ports.PruefungsblockQueries

/** Shows students their own Bewertungen (user story U11). */
class Noten(
    private val queries: PruefungsblockQueries,
) {
    /**
     * All of them at once, with the newest Semester first. Returns `null` if the Benutzer is no
     * student. An empty list does not tell whether a Bewertung waits for the Abschluss.
     */
    fun find(benutzer: AngemeldeterBenutzer): List<SemesterNoten>? {
        val scope = Rechte.eigeneBewertungen(benutzer) ?: return null
        return queries
            .eigeneBewertungen(scope)
            .groupBy { Semester.containing(it.datum) }
            .map { (semester, bewertungen) -> SemesterNoten(semester, bewertungen) }
            .sortedByDescending { it.semester }
    }
}

/** The own Bewertungen in a [semester], at least one, by Datum, Beginn and names. */
class SemesterNoten(
    val semester: Semester,
    val bewertungen: List<EigeneBewertung>,
)
