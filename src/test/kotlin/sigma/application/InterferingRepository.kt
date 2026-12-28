package sigma.application

import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.ports.PruefungsblockRepository

/**
 * Lets somebody else be faster: [before] runs once, after all checks and before the lock. And
 * [underLock] changes once what the lock shows.
 */
class InterferingRepository(
    private val repository: PruefungsblockRepository,
) : PruefungsblockRepository by repository {
    var before: () -> Unit = {}
    var underLock: (PruefungsblockBewertungen) -> PruefungsblockBewertungen = { it }

    /** What `decide` has answered in every transaction. */
    val outcomes = mutableListOf<ActionOutcome<*>>()

    override fun change(
        id: PruefungsblockId,
        aenderungsvorgang: Aenderungsvorgang,
        decide: (PruefungsblockBewertungen?) -> ActionOutcome<List<PruefungsblockEvent>>,
    ): ActionOutcome<PruefungsblockBewertungen> {
        before().also { before = {} }
        return repository.change(id, aenderungsvorgang) { state ->
            val shown = state?.let(underLock).also { underLock = { it } }
            decide(shown).also { outcomes += it }
        }
    }
}
