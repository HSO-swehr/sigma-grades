package sigma.domain

/** What somebody wants to do with a Pruefung. The rules can reject it. */
sealed interface Command

data class PruefungAnlegen(
    val stammdaten: PruefungStammdaten,
) : Command {
    override fun toString() = "PruefungAnlegen(${stammdaten.id})"
}

/** Why [decide] rejects a command. */
enum class CommandRejection : RejectionReason {
    PRUEFUNG_EXISTS,
}

/**
 * Checks all rules that do not need the Benutzerverzeichnis and returns the new events. The [state]
 * is `null` if the Pruefung does not exist or has been removed.
 */
fun decide(
    state: PruefungBewertungen?,
    command: Command,
): ActionOutcome<List<PruefungEvent>> =
    when (command) {
        is PruefungAnlegen ->
            if (state == null) {
                ActionOutcome.Accepted(listOf(PruefungAngelegt(command.stammdaten)))
            } else {
                ActionOutcome.Rejected(CommandRejection.PRUEFUNG_EXISTS)
            }
    }
