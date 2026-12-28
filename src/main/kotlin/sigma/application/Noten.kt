package sigma.application

import sigma.domain.EigeneBewertung
import sigma.ports.PruefungsblockQueries

/** Shows students their own Bewertungen (user story U11). */
class Noten(
    private val queries: PruefungsblockQueries,
) {
    /**
     * All of them at once, by Semester and then by Datum, Beginn and names. Returns `null` if the
     * Benutzer is no student. An empty list does not tell whether a Bewertung waits for the
     * Abschluss.
     */
    fun find(benutzer: AngemeldeterBenutzer): List<SemesterBewertungen<EigeneBewertung>>? {
        val scope = Rechte.eigeneBewertungen(benutzer) ?: return null
        return bySemester(queries.eigeneBewertungen(scope)) { it.datum }
    }
}
