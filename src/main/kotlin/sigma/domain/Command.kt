package sigma.domain

/** What somebody wants to do with a Pruefungsblock. The rules can reject it. */
sealed interface Command

data class PruefungsblockAnlegen(
    val stammdaten: PruefungsblockStammdaten,
) : Command {
    /** Without the data, because logs must not contain names. */
    override fun toString() = "PruefungsblockAnlegen"
}

/** Replaces the Stammdaten. [version] is the state that the Benutzer has seen (ADR 7). */
data class PruefungsblockAendern(
    val version: EventNr,
    val stammdaten: PruefungsblockStammdaten,
) : Command {
    /** Without the data, because logs must not contain names. */
    override fun toString() = "PruefungsblockAendern"
}

/** Removes the Pruefungsblock. [version] is the state that the Benutzer has seen (ADR 7). */
data class PruefungsblockEntfernen(
    val version: EventNr,
) : Command {
    override fun toString() = "PruefungsblockEntfernen"
}

/**
 * Deletes all Bewertungen at once (requirements, section 4.3). [version] is the state that the
 * Benutzer has seen (ADR 7).
 */
data class AlleBewertungenLoeschen(
    val version: EventNr,
) : Command {
    override fun toString() = "AlleBewertungenLoeschen"
}

/**
 * Ends the input of Bewertungen (requirements, section 4.4). [version] is the state that the
 * Benutzer has seen (ADR 7).
 */
data class PruefungsblockAbschliessen(
    val version: EventNr,
) : Command {
    override fun toString() = "PruefungsblockAbschliessen"
}

/** Why [decide] rejects a command. */
enum class CommandRejection : RejectionReason {
    PRUEFUNGSBLOCK_EXISTS,

    /** It does not exist or has been removed. */
    PRUEFUNGSBLOCK_MISSING,

    /** Something has changed since the Benutzer has seen the Pruefungsblock (ADR 7). */
    VERSION_OUTDATED,

    /** See [PruefungsblockBewertungen.allows]. */
    STAMMDATEN_LOCKED,

    /** See [PruefungsblockBewertungen.removable]. */
    HAD_BEWERTUNGEN,

    /**
     * After the Abschluss nobody can upload, delete all Bewertungen at once or close the
     * Pruefungsblock again (requirements, section 4.4).
     */
    ABGESCHLOSSEN,

    /** An upload contains no Bewertung, or there is none to delete or for an Abschluss. */
    NO_BEWERTUNGEN,

    /** An upload contains a Matrikelnummer more than once. */
    MATRIKELNUMMER_TWICE,

    /** The Art der Bewertung does not allow a Bewertung. */
    BEWERTUNG_OTHER_ART,

    /**
     * A name of the file does not fit its Matrikelnummer, and the Benutzer has not confirmed it
     * for the name that the Benutzerverzeichnis has now.
     */
    NAME_NOT_CONFIRMED,

    /** Bewertungen are missing in the file, and the Benutzer has not confirmed their deletion. */
    DELETION_NOT_CONFIRMED,
}

/**
 * Checks all rules that do not need to ask the Benutzerverzeichnis and returns the new events. The
 * [state] is `null` if the Pruefungsblock has no events. A removed one has a state: it stays
 * removed.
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
        is PruefungsblockAendern ->
            onSeen(state, command.version) { change(it, command.stammdaten) }
        is PruefungsblockEntfernen -> onSeen(state, command.version, ::remove)
        is BewertungenHochladen -> onSeen(state, command.version) { upload(it, command) }
        is AlleBewertungenLoeschen -> onSeen(state, command.version, ::deleteAll)
        is PruefungsblockAbschliessen -> onSeen(state, command.version, ::close)
    }

/**
 * For commands on an existing Pruefungsblock. These two checks come before all other rules, so
 * that nobody decides on a state that he has not seen.
 */
private fun onSeen(
    state: PruefungsblockBewertungen?,
    version: EventNr,
    decide: (PruefungsblockBewertungen) -> ActionOutcome<List<PruefungsblockEvent>>,
): ActionOutcome<List<PruefungsblockEvent>> =
    when {
        state == null || state.entfernt ->
            ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
        state.version != version -> ActionOutcome.Rejected(CommandRejection.VERSION_OUTDATED)
        else -> decide(state)
    }

/** The same Stammdaten are accepted without an event, because nothing has happened. */
private fun change(
    state: PruefungsblockBewertungen,
    neu: PruefungsblockStammdaten,
): ActionOutcome<List<PruefungsblockEvent>> =
    when {
        neu == state.stammdaten -> ActionOutcome.Accepted(emptyList())
        !state.allows(neu) -> ActionOutcome.Rejected(CommandRejection.STAMMDATEN_LOCKED)
        else ->
            ActionOutcome.Accepted(listOf(PruefungsblockStammdatenGeaendert(state.stammdaten, neu)))
    }

private fun remove(state: PruefungsblockBewertungen): ActionOutcome<List<PruefungsblockEvent>> =
    if (state.removable) {
        ActionOutcome.Accepted(listOf(PruefungsblockEntfernt(state.stammdaten)))
    } else {
        ActionOutcome.Rejected(CommandRejection.HAD_BEWERTUNGEN)
    }

/** One event per Bewertung with the value that it has now (ADR 6). */
private fun deleteAll(state: PruefungsblockBewertungen): ActionOutcome<List<PruefungsblockEvent>> =
    withOpenBewertungen(state) {
        state.bewertungen.map { (matrikelnummer, gueltige) ->
            BewertungGeloescht(matrikelnummer, gueltige.bewertung)
        }
    }

/** The event names how many valid Bewertungen there are. Deleted ones do not count. */
private fun close(state: PruefungsblockBewertungen): ActionOutcome<List<PruefungsblockEvent>> =
    withOpenBewertungen(state) { listOf(PruefungsblockAbgeschlossen(state.bewertungen.size)) }

/** For commands that need at least one Bewertung and are over with the Abschluss. */
private fun withOpenBewertungen(
    state: PruefungsblockBewertungen,
    events: () -> List<PruefungsblockEvent>,
): ActionOutcome<List<PruefungsblockEvent>> =
    when (state.zustand) {
        ZustandPruefungsblock.ABGESCHLOSSEN ->
            ActionOutcome.Rejected(CommandRejection.ABGESCHLOSSEN)
        ZustandPruefungsblock.OHNE_BEWERTUNGEN ->
            ActionOutcome.Rejected(CommandRejection.NO_BEWERTUNGEN)
        ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN -> ActionOutcome.Accepted(events())
    }
