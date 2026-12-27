package sigma.ports

import sigma.domain.EigeneBewertung
import sigma.domain.EigeneBewertungenScope
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockSummary
import sigma.domain.Semester

/** Reads the derived tables for lists (ADR 6). Every function takes the scope of `Rechte`. */
interface PruefungsblockQueries {
    /** Those within the [scope] whose Datum is in the [semester], by Datum, Beginn and names. */
    fun list(
        scope: PruefungsblockScope,
        semester: Semester,
    ): List<PruefungsblockSummary>

    /**
     * The valid Bewertungen of the student of the [scope], by Datum, Beginn and names of their
     * Pruefungsblock. Only those after the Abschluss (requirements, section 4.4).
     */
    fun eigeneBewertungen(scope: EigeneBewertungenScope): List<EigeneBewertung>
}
