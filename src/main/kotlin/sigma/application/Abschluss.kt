package sigma.application

import sigma.domain.AbschlussAufheben
import sigma.domain.ActionOutcome
import sigma.domain.Benutzerkennung
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAbschliessen
import sigma.domain.PruefungsblockId
import sigma.domain.ZustandPruefungsblock
import sigma.ports.PruefungsblockRepository

/**
 * Closes a Pruefungsblock (requirements, section 4.4) and revokes its Abschluss (section 4.6).
 * [find] and [close] are only allowed with [Aktion.HOCHLADEN_UND_ABSCHLIESSEN], [findToRevoke] and
 * [revoke] only with [Aktion.ABSCHLUSS_AUFHEBEN]. Without the permission, they answer as if there
 * were no such Pruefungsblock (architecture, section 8.5).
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
        version: EventNummer?,
    ): AbschlussResult {
        val current = repository.find(id) ?: return AbschlussResult.NotFound
        if (!allowed(benutzer, current.stammdaten.pruefer)) return AbschlussResult.NotFound
        if (version == null || version != current.letzteEventNummer) return AbschlussResult.Outdated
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

    /**
     * The Pruefungsblock as the page that revokes the Abschluss shows it. Returns `null` if it does
     * not exist or the Benutzer must not revoke its Abschluss.
     */
    fun findToRevoke(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): BewertungenSummary? {
        val pruefungsblock = repository.find(id) ?: return null
        val pruefer = pruefungsblock.stammdaten.pruefer
        val allowed = Rechte.darf(benutzer, Aktion.ABSCHLUSS_AUFHEBEN, pruefer)
        return if (allowed) BewertungenSummary(id, pruefungsblock) else null
    }

    /**
     * Revokes the Abschluss with the entered [begruendung]. The [version] is the state that the
     * Benutzer has seen, `null` if the request names none (ADR 7). An outdated state comes before
     * an error of the Begruendung, so that nobody corrects it for a state that he has not seen.
     */
    fun revoke(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
        version: EventNummer?,
        begruendung: String,
    ): RevocationResult {
        val current = findToRevoke(benutzer, id) ?: return RevocationResult.NotFound
        if (version == null || version != current.version) return RevocationResult.Outdated
        if (current.zustand != ZustandPruefungsblock.ABGESCHLOSSEN) {
            return RevocationResult.NotRevocable
        }
        val entered = EnteredBegruendung(begruendung)
        if (entered.error != null) {
            return RevocationResult.InvalidBegruendung(current, entered.error)
        }
        val outcome =
            repository.changeAllowed(
                benutzer,
                id,
                Aktion.ABSCHLUSS_AUFHEBEN,
                entered.text,
                AbschlussAufheben(version),
            )
        return when (outcome) {
            is ActionOutcome.Accepted -> RevocationResult.Revoked
            is ActionOutcome.Rejected ->
                when (outcome.reason) {
                    CommandRejection.PRUEFUNGSBLOCK_MISSING -> RevocationResult.NotFound
                    CommandRejection.VERSION_OUTDATED -> RevocationResult.Outdated
                    CommandRejection.NOT_ABGESCHLOSSEN -> RevocationResult.NotRevocable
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

sealed interface RevocationResult {
    data object Revoked : RevocationResult

    /** The Pruefungsblock is not abgeschlossen. */
    data object NotRevocable : RevocationResult

    /**
     * The Begruendung has the [error]. [checked] is the state that the Benutzer has seen. A later
     * one could contain a change that he would not notice while he corrects the Begruendung.
     */
    class InvalidBegruendung(
        val checked: BewertungenSummary,
        val error: BegruendungError,
    ) : RevocationResult

    /**
     * The Pruefungsblock has changed since the Benutzer has seen it, so this request has not
     * revoked the Abschluss. Another one may have.
     */
    data object Outdated : RevocationResult

    data object NotFound : RevocationResult
}
