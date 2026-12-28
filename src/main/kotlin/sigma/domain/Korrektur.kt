package sigma.domain

/**
 * Adds a single Bewertung after the Abschluss (requirements, section 4.6). [version] is the state
 * that the Benutzer has seen (ADR 7).
 */
data class BewertungHinzufuegen(
    val version: EventNummer,
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain Bewertungen or Matrikelnummern. */
    override fun toString() = "BewertungHinzufuegen"
}

/**
 * Changes a single Bewertung after the Abschluss (requirements, section 4.6). [letzteEventNummer] is the
 * event of this Bewertung that the Benutzer has seen (ADR 7).
 */
data class BewertungAendern(
    val matrikelnummer: Matrikelnummer,
    val letzteEventNummer: EventNummer,
    val bewertung: Bewertung,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain Bewertungen or Matrikelnummern. */
    override fun toString() = "BewertungAendern"
}

/**
 * Deletes a single Bewertung after the Abschluss (requirements, section 4.6). [letzteEventNummer] is the
 * event of this Bewertung that the Benutzer has seen (ADR 7). [endsAbschluss] says whether he
 * expects that the Abschluss is revoked, because it is the last Bewertung.
 */
data class BewertungLoeschen(
    val matrikelnummer: Matrikelnummer,
    val letzteEventNummer: EventNummer,
    val endsAbschluss: Boolean,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain Matrikelnummern. */
    override fun toString() = "BewertungLoeschen"
}

/**
 * The rules for [BewertungHinzufuegen], after those of every command on a seen state. An earlier
 * Bewertung that has been deleted does not matter.
 */
internal fun addBewertung(
    state: PruefungsblockBewertungen,
    command: BewertungHinzufuegen,
): ActionOutcome<List<PruefungsblockEvent>> =
    when {
        !state.abgeschlossen -> ActionOutcome.Rejected(CommandRejection.NOT_ABGESCHLOSSEN)
        command.matrikelnummer in state.bewertungen ->
            ActionOutcome.Rejected(CommandRejection.BEWERTUNG_EXISTS)
        state.stammdaten.art !in command.bewertung.arten ->
            ActionOutcome.Rejected(CommandRejection.BEWERTUNG_OTHER_ART)
        else ->
            ActionOutcome.Accepted(
                listOf(BewertungEingetragen(command.matrikelnummer, command.bewertung)),
            )
    }

/**
 * The rules for [BewertungAendern], after those of every command on a seen Bewertung. [alt] is the
 * value that the Bewertung has now.
 */
internal fun changeBewertung(
    state: PruefungsblockBewertungen,
    command: BewertungAendern,
    alt: Bewertung,
): ActionOutcome<List<PruefungsblockEvent>> =
    when {
        state.stammdaten.art !in command.bewertung.arten ->
            ActionOutcome.Rejected(CommandRejection.BEWERTUNG_OTHER_ART)
        command.bewertung == alt -> ActionOutcome.Rejected(CommandRejection.BEWERTUNG_UNCHANGED)
        else ->
            ActionOutcome.Accepted(
                listOf(BewertungGeaendert(command.matrikelnummer, alt, command.bewertung)),
            )
    }

/**
 * The rules for [BewertungLoeschen], after those of every command on a seen Bewertung. The last
 * Bewertung takes the Abschluss with it, so no Pruefungsblock is abgeschlossen without any. [alt]
 * is the value that the Bewertung has now.
 */
internal fun deleteBewertung(
    state: PruefungsblockBewertungen,
    command: BewertungLoeschen,
    alt: Bewertung,
): ActionOutcome<List<PruefungsblockEvent>> {
    val isLast = state.bewertungen.size == 1
    return if (command.endsAbschluss == isLast) {
        val deleted = BewertungGeloescht(command.matrikelnummer, alt)
        ActionOutcome.Accepted(
            listOfNotNull(deleted, PruefungsblockAbschlussAufgehoben.takeIf { isLast }),
        )
    } else {
        ActionOutcome.Rejected(CommandRejection.ABSCHLUSS_NOT_AS_EXPECTED)
    }
}
