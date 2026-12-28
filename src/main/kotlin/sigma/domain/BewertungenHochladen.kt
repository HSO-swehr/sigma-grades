package sigma.domain

/**
 * Replaces all Bewertungen by the [eintraege] of a file (requirements, section 4.3). [version] is
 * the state that the Benutzer has seen (ADR 7).
 */
data class BewertungenHochladen(
    val version: EventNummer,
    /** In the order of the file. A list, so that a duplicate Matrikelnummer is not lost. */
    val eintraege: List<HochgeladeneBewertung>,
    /**
     * The names of the Benutzerverzeichnis that the Benutzer has seen when confirming the
     * abweichende Namen. Entries for names that fit have no effect.
     */
    val bestaetigteNamen: Map<Matrikelnummer, PersonName>,
    /**
     * Whether the Benutzer has confirmed that Bewertungen missing in the file are deleted. The
     * [version] and the [eintraege] determine which ones they are.
     */
    val wegfallBestaetigt: Boolean,
) : PruefungsblockCommand {
    /** Without the data, because logs must not contain Bewertungen, names or Matrikelnummern. */
    override fun toString() = "BewertungenHochladen"
}

/** One row of the file, together with what the Benutzerverzeichnis says about its person. */
data class HochgeladeneBewertung(
    val matrikelnummer: Matrikelnummer,
    val bewertung: Bewertung,
    val nameInDatei: PersonName,
    /** As the Benutzerverzeichnis has it now. */
    val nameImVerzeichnis: PersonName,
) {
    /** The name of the file does not fit the Matrikelnummer (requirements, section 4.3). */
    val nameDeviates: Boolean = !namesMatch(nameInDatei, nameImVerzeichnis)

    override fun toString() = "HochgeladeneBewertung"
}

/** What an upload does with one Bewertung of the file. */
sealed interface BewertungChange {
    data object New : BewertungChange

    /** There is a valid Bewertung with another value. */
    data class Changed(
        val alt: Bewertung,
    ) : BewertungChange {
        override fun toString() = "Changed"
    }

    data object Unchanged : BewertungChange
}

/** What an upload changes, see [compare]. */
class UploadComparison(
    /** One for every entry of the file, in its order. */
    val changes: List<BewertungChange>,
    /** The valid Bewertungen that are missing in the file, in the order of the state. */
    val dropped: Map<Matrikelnummer, Bewertung>,
)

/**
 * Compares the [valid] Bewertungen of a Pruefungsblock with the [eintraege] of a file. The preview
 * and [decide] both use this function, so what the Benutzer confirms is what happens. The result
 * only makes sense if no Matrikelnummer occurs twice.
 */
fun compare(
    valid: Map<Matrikelnummer, GueltigeBewertung>,
    eintraege: List<HochgeladeneBewertung>,
): UploadComparison {
    val changes =
        eintraege.map {
            when (val alt = valid[it.matrikelnummer]?.bewertung) {
                null -> BewertungChange.New
                it.bewertung -> BewertungChange.Unchanged
                else -> BewertungChange.Changed(alt)
            }
        }
    val inFile = eintraege.map { it.matrikelnummer }.toSet()
    return UploadComparison(changes, (valid - inFile).mapValues { it.value.bewertung })
}

/** The rules for [BewertungenHochladen], after those of every command on a seen state. */
internal fun upload(
    state: PruefungsblockBewertungen,
    command: BewertungenHochladen,
): ActionOutcome<List<PruefungsblockEvent>> {
    val eintraege = command.eintraege
    // Before anything is looked up by the Matrikelnummer, where a duplicate would get lost.
    val twice = eintraege.map { it.matrikelnummer }.toSet().size < eintraege.size
    val comparison = compare(state.bewertungen, eintraege)
    val rejection =
        when {
            state.abgeschlossen -> CommandRejection.ABGESCHLOSSEN
            eintraege.isEmpty() -> CommandRejection.NO_BEWERTUNGEN
            twice -> CommandRejection.MATRIKELNUMMER_TWICE
            eintraege.any { state.stammdaten.art !in it.bewertung.arten } ->
                CommandRejection.BEWERTUNG_OTHER_ART
            eintraege.any { it.nameDeviates && !command.confirms(it) } ->
                CommandRejection.NAME_NOT_CONFIRMED
            comparison.dropped.isNotEmpty() && !command.wegfallBestaetigt ->
                CommandRejection.DELETION_NOT_CONFIRMED
            else -> null
        }
    return if (rejection == null) {
        ActionOutcome.Accepted(events(eintraege, comparison))
    } else {
        ActionOutcome.Rejected(rejection)
    }
}

/** A confirmation only counts for the name that the Benutzer has seen. */
private fun BewertungenHochladen.confirms(eintrag: HochgeladeneBewertung) =
    bestaetigteNamen[eintrag.matrikelnummer] == eintrag.nameImVerzeichnis

/**
 * The events of ADR 6 and ADR 12: first those of the file in its order, then the deletions. A
 * confirmed name comes directly after its Bewertung, also if that one stays the same.
 */
private fun events(
    eintraege: List<HochgeladeneBewertung>,
    comparison: UploadComparison,
): List<PruefungsblockEvent> =
    eintraege.zip(comparison.changes).flatMap { (eintrag, change) ->
        val matrikelnummer = eintrag.matrikelnummer
        val bewertung =
            when (change) {
                BewertungChange.New -> BewertungEingetragen(matrikelnummer, eintrag.bewertung)
                is BewertungChange.Changed ->
                    BewertungGeaendert(matrikelnummer, change.alt, eintrag.bewertung)
                BewertungChange.Unchanged -> null
            }
        val name =
            eintrag.nameInDatei.takeIf { eintrag.nameDeviates }?.let {
                AbweichenderNameBestaetigt(matrikelnummer, it.vorname, it.nachname)
            }
        listOfNotNull(bewertung, name)
    } + comparison.dropped.map { (matrikelnummer, alt) -> BewertungGeloescht(matrikelnummer, alt) }
