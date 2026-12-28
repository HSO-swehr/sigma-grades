package sigma.ports

import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockScope
import java.time.LocalDate
import java.time.LocalTime

/** Saves and loads Pruefungsbloecke as events. */
interface PruefungsblockRepository {
    /**
     * Computes the current state from the events. Returns `null` if there is no such
     * Pruefungsblock or it has been removed.
     */
    fun find(id: PruefungsblockId): PruefungsblockBewertungen?

    /**
     * Changes a Pruefungsblock, everything or nothing. [decide] receives the current state, or
     * `null` if the ID has no events, and returns the new events. A removed Pruefungsblock has a
     * state that says so. Nobody else can change the Pruefungsblock meanwhile, so [decide] is also
     * the place to check permissions that depend on the state.
     *
     * Returns the new state or the rejection of [decide].
     */
    fun change(
        id: PruefungsblockId,
        aenderungsvorgang: Aenderungsvorgang,
        decide: (PruefungsblockBewertungen?) -> ActionOutcome<List<PruefungsblockEvent>>,
    ): ActionOutcome<PruefungsblockBewertungen>

    /**
     * The ID of the Pruefungsblock with this Datum, this Beginn and exactly these [namen], or
     * `null` (requirements, section 4.1). The order of the names does not count, their upper and
     * lower case does. Reads the derived tables and does not wait for anybody, so two equal ones
     * can come into being at the same time (ADR 5). Of several, it is always the same one.
     */
    fun findSame(
        datum: LocalDate,
        beginn: LocalTime,
        namen: Set<String>,
    ): PruefungsblockId?

    /**
     * Reads the Katalog for the preview of an import, without waiting for anybody. The [scope]
     * shows that the Benutzer may see all Pruefungsbloecke (ADR 10).
     */
    fun reader(scope: PruefungsblockScope.All): KatalogReader

    /**
     * One Aenderungsvorgang over many Pruefungsbloecke, everything or nothing (user story U20).
     * Waits for other calls of this function and then locks the [ids] in ascending order, so nobody
     * else changes these Pruefungsbloecke meanwhile (ADR 5, ADR 7). [decide] reads the Katalog
     * under these locks and returns the new events of each Pruefungsblock, only for [ids]. All
     * events get the same time and the ID of the Aenderungsvorgang. Without events nothing is
     * written.
     *
     * Events that do not fit the state are an error, and so is a failure of [decide].
     */
    fun changeMany(
        aenderungsvorgang: Aenderungsvorgang,
        scope: PruefungsblockScope.All,
        ids: Set<PruefungsblockId>,
        decide: (KatalogReader) -> Map<PruefungsblockId, List<PruefungsblockEvent>>,
    )
}
