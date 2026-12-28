package sigma.ports

import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockKey
import java.time.LocalDate

/**
 * What an import needs to know about the stored Pruefungsbloecke (user story U20). Both functions
 * ask the database a fixed number of times, however many Pruefungsbloecke a list names.
 */
interface KatalogReader {
    /**
     * The states of those [ids] that have events, computed from the events. A removed
     * Pruefungsblock has a state that says so.
     */
    fun load(ids: Set<PruefungsblockId>): Map<PruefungsblockId, PruefungsblockBewertungen>

    /**
     * Datum, Beginn and names of all Pruefungsbloecke on these days, without removed ones. Reads
     * the derived tables like `findSame`, and compares nothing: equal names are those of
     * [PruefungsblockKey].
     */
    fun withDatum(daten: Set<LocalDate>): Map<PruefungsblockId, PruefungsblockKey>

    /** The number of all Pruefungsbloecke, without removed ones. */
    fun count(): Int
}
