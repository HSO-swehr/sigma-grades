package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Benutzerkennung
import sigma.domain.CommandRejection
import sigma.domain.EventNr
import sigma.domain.PruefungsblockAbschliessen
import sigma.domain.PruefungsblockId
import sigma.ports.PruefungsblockRepository

/**
 * Closes a Pruefungsblock (requirements, section 4.4). Only allowed with
 * [Aktion.HOCHLADEN_UND_ABSCHLIESSEN]. Without it, the functions answer as if there were no such
 * Pruefungsblock (architecture, section 8.5).
 */
class Abschluss(
    private val repository: PruefungsblockRepository,
    private val pruefungsbloecke: Pruefungsbloecke,
) {
    /**
     * The Pruefungsblock with its Bewertungen, as the page that confirms the Abschluss shows it.
     * Returns `null` if it does not exist or the Benutzer must not close it.
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): PruefungsblockDetails? =
        pruefungsbloecke
            .find(benutzer, id)
            ?.takeIf { allowed(benutzer, it.pruefungsblock.stammdaten.pruefer) }

    /**
     * Closes the Pruefungsblock. The [version] is the state that the Benutzer has seen, `null` if
     * the request names none (ADR 7).
     */
    fun close(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNr?,
    ): AbschlussResult {
        val current = repository.find(id) ?: return AbschlussResult.NotFound
        if (!allowed(benutzer, current.stammdaten.pruefer)) return AbschlussResult.NotFound
        if (version == null || version != current.version) return AbschlussResult.Outdated
        val outcome =
            repository.changeAllowed(
                benutzer,
                id,
                Aktion.HOCHLADEN_UND_ABSCHLIESSEN,
                "Prüfungsblock abgeschlossen",
                PruefungsblockAbschliessen(version),
            )
        return when (outcome) {
            is ActionOutcome.Accepted -> AbschlussResult.Closed
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> AbschlussResult.NotFound
                    CommandRejection.VERSION_OUTDATED -> AbschlussResult.Outdated
                    CommandRejection.ABGESCHLOSSEN,
                    CommandRejection.NO_BEWERTUNGEN,
                    -> AbschlussResult.NotClosable
                    else -> error("Unexpected rejection: ${outcome.reason}")
                }
        }
    }

    private fun allowed(
        benutzer: AngemeldeterBenutzer,
        pruefer: Set<Benutzerkennung>,
    ) = Rechte.darf(benutzer, Aktion.HOCHLADEN_UND_ABSCHLIESSEN, pruefer)
}

sealed interface AbschlussResult {
    data object Closed : AbschlussResult

    /** There are no Bewertungen, or the Pruefungsblock is already abgeschlossen. */
    data object NotClosable : AbschlussResult

    /**
     * The Pruefungsblock has changed since the Benutzer has seen it, so this request has not closed
     * it. Another one may have.
     */
    data object Outdated : AbschlussResult

    data object NotFound : AbschlussResult
}
