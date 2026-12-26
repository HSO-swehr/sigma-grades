package sigma.ports

import sigma.domain.ActionOutcome
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.Vorgang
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
        vorgang: Vorgang,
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
}
