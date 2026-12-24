package sigma.ports

import sigma.domain.ActionOutcome
import sigma.domain.PruefungBewertungen
import sigma.domain.PruefungEvent
import sigma.domain.PruefungId
import sigma.domain.Vorgang

/** Saves and loads Pruefungen as events. */
interface PruefungRepository {
    /** Computes the current state from the events. Returns `null` if there is no such Pruefung. */
    fun find(id: PruefungId): PruefungBewertungen?

    /**
     * Changes a Pruefung, everything or nothing. [decide] receives the current state, or `null` if
     * there is no such Pruefung, and returns the new events. Nobody else can change the Pruefung
     * meanwhile, so [decide] is also the place to check permissions that depend on the state.
     *
     * Returns the new state, which is `null` after the Pruefung has been removed, or the rejection
     * of [decide].
     */
    fun change(
        id: PruefungId,
        vorgang: Vorgang,
        decide: (PruefungBewertungen?) -> ActionOutcome<List<PruefungEvent>>,
    ): ActionOutcome<PruefungBewertungen?>
}
