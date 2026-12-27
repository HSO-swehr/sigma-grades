package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.AlleBewertungenLoeschen
import sigma.domain.CommandRejection
import sigma.domain.EventNr
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.ZustandPruefungsblock
import sigma.ports.PruefungsblockRepository

/**
 * What happens to the Bewertungen of a Pruefungsblock as a whole: deleting all of them (user story
 * U32). Only allowed with [Aktion.ALLE_BEWERTUNGEN_LOESCHEN]. Without it, the functions answer as
 * if there were no such Pruefungsblock (architecture, section 8.5).
 */
class Bewertungen(
    private val repository: PruefungsblockRepository,
) {
    /**
     * The Pruefungsblock as the page that confirms the deletion shows it. Returns `null` if it does
     * not exist or the Benutzer must not delete its Bewertungen.
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): BewertungenSummary? {
        val pruefungsblock = repository.find(id) ?: return null
        val pruefer = pruefungsblock.stammdaten.pruefer
        val allowed = Rechte.darf(benutzer, Aktion.ALLE_BEWERTUNGEN_LOESCHEN, pruefer)
        return if (allowed) BewertungenSummary(id, pruefungsblock) else null
    }

    /**
     * Deletes all Bewertungen with one Vorgang. The [version] is the state that the Benutzer has
     * seen, `null` if the request names none (ADR 7).
     */
    fun deleteAll(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNr?,
    ): DeletionResult {
        val seen = find(benutzer, id) ?: return DeletionResult.NotFound
        if (version == null || version != seen.version) return DeletionResult.Outdated
        val outcome =
            repository.changeAllowed(
                benutzer,
                id,
                Aktion.ALLE_BEWERTUNGEN_LOESCHEN,
                "Alle Bewertungen gelöscht",
                AlleBewertungenLoeschen(version),
            )
        return when (outcome) {
            // The same version has the same Bewertungen.
            is ActionOutcome.Accepted -> DeletionResult.Deleted(seen.anzahl)
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> DeletionResult.NotFound
                    CommandRejection.VERSION_OUTDATED -> DeletionResult.Outdated
                    CommandRejection.ABGESCHLOSSEN,
                    CommandRejection.NO_BEWERTUNGEN,
                    -> DeletionResult.NotDeletable
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }
}

/**
 * A Pruefungsblock with the number of its Bewertungen, in the state with the [version]. It does not
 * contain the Bewertungen themselves, because the page does not show them.
 */
class BewertungenSummary(
    val id: PruefungsblockId,
    pruefungsblock: PruefungsblockBewertungen,
) {
    val version: EventNr = pruefungsblock.version
    val stammdaten: PruefungsblockStammdaten = pruefungsblock.stammdaten

    /** Only with entered Bewertungen and before the Abschluss they can be deleted. */
    val zustand: ZustandPruefungsblock = pruefungsblock.zustand

    /** How many Bewertungen a deletion deletes. */
    val anzahl: Int = pruefungsblock.bewertungen.size
}

sealed interface DeletionResult {
    data class Deleted(
        val anzahl: Int,
    ) : DeletionResult

    /** There are no Bewertungen, or the Pruefungsblock is abgeschlossen. */
    data object NotDeletable : DeletionResult

    /** The Pruefungsblock has changed since the Benutzer has seen it. Nothing was deleted. */
    data object Outdated : DeletionResult

    data object NotFound : DeletionResult
}
