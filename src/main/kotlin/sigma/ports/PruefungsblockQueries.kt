package sigma.ports

import sigma.domain.EigeneBewertung
import sigma.domain.EigeneBewertungenScope
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockScope
import sigma.domain.PruefungsblockSummary
import sigma.domain.StudentBewertung

/** Reads the derived tables for lists (ADR 6). Every function takes the scope of `Rechte`. */
interface PruefungsblockQueries {
    /** Those within the [scope] that the [filter] lets through, by Datum, Beginn and names. */
    fun list(
        scope: PruefungsblockScope,
        filter: PruefungsblockFilter,
    ): List<PruefungsblockSummary>

    /**
     * The valid Bewertungen of the student of the [scope], by Datum, Beginn and names of their
     * Pruefungsblock. Only those after the Abschluss (requirements, section 4.4).
     */
    fun eigeneBewertungen(scope: EigeneBewertungenScope): List<EigeneBewertung>

    /**
     * The valid Bewertungen for the [matrikelnummer] in all Pruefungsbloecke, in the same order.
     * Also those before the Abschluss, so this is not for students.
     */
    fun studentBewertungen(
        scope: PruefungsblockScope.All,
        matrikelnummer: Matrikelnummer,
    ): List<StudentBewertung>
}
