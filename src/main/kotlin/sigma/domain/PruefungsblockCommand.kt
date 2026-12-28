package sigma.domain

/** What somebody wants to do with a Pruefungsblock. The rules can reject it. */
sealed interface PruefungsblockCommand

data class PruefungsblockAnlegen(
    val stammdaten: PruefungsblockStammdaten,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain names. */
    override fun toString() = "PruefungsblockAnlegen"
}

/** Replaces the Stammdaten. [version] is the state that the Benutzer has seen (ADR 7). */
data class PruefungsblockAendern(
    val version: EventNummer,
    val stammdaten: PruefungsblockStammdaten,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain names. */
    override fun toString() = "PruefungsblockAendern"
}

/** Removes the Pruefungsblock. [version] is the state that the Benutzer has seen (ADR 7). */
data class PruefungsblockEntfernen(
    val version: EventNummer,
) : PruefungsblockCommand {
    override fun toString() = "PruefungsblockEntfernen"
}

/**
 * Deletes all Bewertungen at once (requirements, section 4.3). [version] is the state that the
 * Benutzer has seen (ADR 7).
 */
data class AlleBewertungenLoeschen(
    val version: EventNummer,
) : PruefungsblockCommand {
    override fun toString() = "AlleBewertungenLoeschen"
}

/**
 * Ends the input of Bewertungen (requirements, section 4.4). [version] is the state that the
 * Benutzer has seen (ADR 7).
 */
data class PruefungsblockAbschliessen(
    val version: EventNummer,
) : PruefungsblockCommand {
    override fun toString() = "PruefungsblockAbschliessen"
}

/**
 * Revokes the Abschluss (requirements, section 4.6). [version] is the state that the Benutzer has
 * seen (ADR 7).
 */
data class AbschlussAufheben(
    val version: EventNummer,
) : PruefungsblockCommand {
    override fun toString() = "AbschlussAufheben"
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

    /**
     * Only after the Abschluss single Bewertungen can be corrected and the Abschluss can be revoked
     * (requirements, section 4.6).
     */
    NOT_ABGESCHLOSSEN,

    /** There already is a valid Bewertung for the Matrikelnummer. */
    BEWERTUNG_EXISTS,

    /**
     * The Bewertung has changed since the Benutzer has seen it (ADR 7), or it was deleted, maybe
     * with another one in its place.
     */
    BEWERTUNG_OUTDATED,

    /** The Bewertung has the new value already. */
    BEWERTUNG_UNCHANGED,

    /**
     * The Benutzer expects something else for the Abschluss than what the deletion would do: it
     * ends with the last Bewertung, and only then.
     */
    ABSCHLUSS_NOT_AS_EXPECTED,
}

/**
 * Checks all rules that do not need to ask the Benutzerverzeichnis and returns the new events. The
 * [state] is `null` if the Pruefungsblock has no events. A removed one has a state: it stays
 * removed.
 */
fun decide(
    state: PruefungsblockBewertungen?,
    command: PruefungsblockCommand,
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
        is AbschlussAufheben -> onSeen(state, command.version, ::revoke)
        is BewertungHinzufuegen -> onSeen(state, command.version) { addBewertung(it, command) }
        is BewertungAendern ->
            onSeenBewertung(
                state,
                command.matrikelnummer,
                command.letzteEventNummer,
            ) { current, alt ->
                changeBewertung(current, command, alt)
            }
        is BewertungLoeschen ->
            onSeenBewertung(
                state,
                command.matrikelnummer,
                command.letzteEventNummer,
            ) { current, alt ->
                deleteBewertung(current, command, alt)
            }
    }

/**
 * For commands on an existing Pruefungsblock. These two checks come before all other rules, so
 * that nobody decides on a state that he has not seen.
 */
private fun onSeen(
    state: PruefungsblockBewertungen?,
    version: EventNummer,
    decide: (PruefungsblockBewertungen) -> ActionOutcome<List<PruefungsblockEvent>>,
): ActionOutcome<List<PruefungsblockEvent>> =
    when {
        state == null || state.entfernt ->
            ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
        state.letzteEventNummer != version ->
            ActionOutcome.Rejected(
                CommandRejection.VERSION_OUTDATED,
            )
        else -> decide(state)
    }

/**
 * For commands on a single valid Bewertung after the Abschluss. Only this Bewertung must still be
 * the one that the Benutzer has seen, other changes of the Pruefungsblock do not matter (ADR 7).
 * Its value is the second parameter of [decide].
 */
private fun onSeenBewertung(
    state: PruefungsblockBewertungen?,
    matrikelnummer: Matrikelnummer,
    letzteEventNummer: EventNummer,
    decide: (PruefungsblockBewertungen, Bewertung) -> ActionOutcome<List<PruefungsblockEvent>>,
): ActionOutcome<List<PruefungsblockEvent>> {
    if (state == null || state.entfernt) {
        return ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
    }
    val seen =
        state.bewertungen[matrikelnummer]?.takeIf {
            it.letzteEventNummer == letzteEventNummer
        }
    return when {
        seen == null -> ActionOutcome.Rejected(CommandRejection.BEWERTUNG_OUTDATED)
        !state.abgeschlossen -> ActionOutcome.Rejected(CommandRejection.NOT_ABGESCHLOSSEN)
        else -> decide(state, seen.bewertung)
    }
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

/** The Bewertungen stay as they are. */
private fun revoke(state: PruefungsblockBewertungen): ActionOutcome<List<PruefungsblockEvent>> =
    if (state.abgeschlossen) {
        ActionOutcome.Accepted(listOf(PruefungsblockAbschlussAufgehoben))
    } else {
        ActionOutcome.Rejected(CommandRejection.NOT_ABGESCHLOSSEN)
    }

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
