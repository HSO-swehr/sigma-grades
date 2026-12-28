package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.CommandRejection
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockCommand
import sigma.domain.PruefungsblockId
import sigma.domain.decide
import sigma.ports.PruefungsblockRepository

/**
 * Carries out the [command] as one Aenderungsvorgang of the [benutzer]. A Pruefer can lose the assignment at
 * any time, so the permission for the [aktion] is checked with the state under the lock
 * (architecture, section 6.1). A missing one is rejected like a missing Pruefungsblock.
 */
fun PruefungsblockRepository.changeAllowed(
    benutzer: AngemeldeterBenutzer,
    id: PruefungsblockId,
    aktion: Aktion,
    begruendung: String,
    command: PruefungsblockCommand,
): ActionOutcome<PruefungsblockBewertungen> =
    change(id, Aenderungsvorgang(benutzer.kennung, benutzer.rolle, begruendung)) { state ->
        if (state != null && !Rechte.darf(benutzer, aktion, state.stammdaten.pruefer)) {
            ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
        } else {
            decide(state, command)
        }
    }
