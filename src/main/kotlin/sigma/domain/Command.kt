package sigma.domain

/** What somebody wants to do with a Pruefungsblock. The rules can reject it. */
sealed interface Command

data class PruefungsblockAnlegen(
    val stammdaten: PruefungsblockStammdaten,
) : Command {
    /** Without the data, because logs must not contain names. */
    override fun toString() = "PruefungsblockAnlegen"
}

/** Why [decide] rejects a command. */
enum class CommandRejection : RejectionReason {
    PRUEFUNGSBLOCK_EXISTS,
}

/**
 * Checks all rules that do not need the Benutzerverzeichnis and returns the new events. The [state]
 * is `null` if the Pruefungsblock has no events. A removed one has a state: it stays removed.
 */
fun decide(
    state: PruefungsblockBewertungen?,
    command: Command,
): ActionOutcome<List<PruefungsblockEvent>> =
    when (command) {
        is PruefungsblockAnlegen ->
            if (state == null) {
                ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(command.stammdaten)))
            } else {
                ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_EXISTS)
            }
    }
