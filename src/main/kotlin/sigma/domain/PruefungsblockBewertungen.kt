package sigma.domain

/**
 * The current state of a Pruefungsblock with its Bewertungen, computed from its events by
 * [evolve]. It does not contain its ID, which is the key under which the events are stored.
 */
data class PruefungsblockBewertungen(
    val stammdaten: PruefungsblockStammdaten,
    /** The number of its last event. */
    val letzteEventNummer: EventNummer,
    /** Only the valid ones, without those that have been deleted. */
    val bewertungen: Map<Matrikelnummer, GueltigeBewertung> = emptyMap(),
    /** Stays true after the last Bewertung has been deleted. */
    val hatteBewertungen: Boolean = false,
    val abgeschlossen: Boolean = false,
    /** A removed Pruefungsblock stays removed (ADR 6). The [stammdaten] are the last ones. */
    val entfernt: Boolean = false,
) {
    val zustand: ZustandPruefungsblock
        get() = ZustandPruefungsblock.of(abgeschlossen, bewertungen.isNotEmpty())

    /**
     * While there are Bewertungen, Datum, Beginn, Namen and Art der Bewertung stay as they are
     * (requirements, section 4.1). Deleted Bewertungen do not count, so the last deletion ends it.
     */
    val locked: Boolean get() = bewertungen.isNotEmpty()

    /** Only a Pruefungsblock that never had Bewertungen can be removed. */
    val removable: Boolean get() = !hatteBewertungen

    /**
     * Whether the Stammdaten may become [neu]. Pruefer and Studiengaenge can always change. The
     * names are compared as the list that they are, so another order is another value.
     *
     * [evolve] uses this rule as well. Whoever makes it stricter after the first event in
     * production must do that in [decide] only, so that older events can still be read (ADR 5).
     */
    fun allows(neu: PruefungsblockStammdaten): Boolean =
        !locked ||
            (
                neu.datum == stammdaten.datum &&
                    neu.beginn == stammdaten.beginn &&
                    neu.namen == stammdaten.namen &&
                    neu.art == stammdaten.art
            )

    /** Without the data, because logs must not contain Bewertungen, names or Matrikelnummern. */
    override fun toString() = "PruefungsblockBewertungen(letzteEventNummer $letzteEventNummer)"
}

/** See requirements, section 4.2. */
enum class ZustandPruefungsblock {
    OHNE_BEWERTUNGEN,
    BEWERTUNGEN_EINGETRAGEN,
    ABGESCHLOSSEN,
    ;

    companion object {
        /** Deleted Bewertungen do not count for [hatBewertungen]. */
        fun of(
            abgeschlossen: Boolean,
            hatBewertungen: Boolean,
        ): ZustandPruefungsblock =
            when {
                abgeschlossen -> ABGESCHLOSSEN
                hatBewertungen -> BEWERTUNGEN_EINGETRAGEN
                else -> OHNE_BEWERTUNGEN
            }
    }
}

data class GueltigeBewertung(
    val bewertung: Bewertung,
    /** The number of the event that has set this value. */
    val letzteEventNummer: EventNummer,
) {
    override fun toString() = "GueltigeBewertung(event $letzteEventNummer)"
}

/**
 * Computes the state after the [event] with the number [nummer]. The state is `null` as long as the
 * Pruefungsblock has no events. Fails if the event does not fit the state: then the events are
 * damaged, or a rule for creating them is wrong.
 */
fun evolve(
    state: PruefungsblockBewertungen?,
    event: PruefungsblockEvent,
    nummer: EventNummer,
): PruefungsblockBewertungen {
    if (state == null) {
        check(event is PruefungsblockAngelegt) {
            message(event, nummer, "the Pruefungsblock does not exist")
        }
        check(nummer == EventNummer.FIRST) { message(event, nummer, "it is not the first event") }
        return PruefungsblockBewertungen(event.stammdaten, letzteEventNummer = nummer)
    }
    check(nummer == state.letzteEventNummer.next) {
        message(event, nummer, "it does not follow ${state.letzteEventNummer}")
    }
    check(!state.entfernt) { message(event, nummer, "the Pruefungsblock has been removed") }
    return EventOnPruefungsblock(state, event, nummer).apply().copy(letzteEventNummer = nummer)
}

/** An event for a Pruefungsblock that exists and has not been removed. */
private class EventOnPruefungsblock(
    private val state: PruefungsblockBewertungen,
    private val event: PruefungsblockEvent,
    private val nummer: EventNummer,
) {
    fun apply(): PruefungsblockBewertungen =
        when (event) {
            is PruefungsblockAngelegt -> fail("the Pruefungsblock already exists")
            is PruefungsblockStammdatenGeaendert -> change(event)
            is PruefungsblockEntfernt -> {
                checkFits(event.stammdaten == state.stammdaten) { "the Stammdaten differ" }
                checkFits(state.removable) { "there have been Bewertungen" }
                state.copy(entfernt = true)
            }
            is BewertungEingetragen -> {
                val exists = event.matrikelnummer in state.bewertungen
                checkFits(!exists) { "the Bewertung already exists" }
                set(event.matrikelnummer, event.bewertung)
            }
            is BewertungGeaendert -> {
                checkCurrent(event.matrikelnummer, event.alt)
                set(event.matrikelnummer, event.neu)
            }
            is BewertungGeloescht -> {
                checkCurrent(event.matrikelnummer, event.bewertung)
                state.copy(bewertungen = state.bewertungen - event.matrikelnummer)
            }
            is AbweichenderNameBestaetigt -> {
                val exists = event.matrikelnummer in state.bewertungen
                checkFits(exists) { "the Bewertung does not exist" }
                state
            }
            is PruefungsblockAbgeschlossen -> {
                checkFits(!state.abgeschlossen) { "the Pruefungsblock is already abgeschlossen" }
                val sameNumber = event.anzahlBewertungen == state.bewertungen.size
                checkFits(sameNumber) { "the number of Bewertungen differs" }
                state.copy(abgeschlossen = true)
            }
            PruefungsblockAbschlussAufgehoben -> {
                checkFits(state.abgeschlossen) { "the Pruefungsblock is not abgeschlossen" }
                state.copy(abgeschlossen = false)
            }
        }

    private fun change(event: PruefungsblockStammdatenGeaendert): PruefungsblockBewertungen {
        checkFits(event.alt == state.stammdaten) { "the old Stammdaten differ" }
        checkFits(state.allows(event.neu)) { "there are Bewertungen" }
        return state.copy(stammdaten = event.neu)
    }

    private fun set(
        matrikelnummer: Matrikelnummer,
        bewertung: Bewertung,
    ): PruefungsblockBewertungen {
        val allowed = state.stammdaten.art in bewertung.arten
        checkFits(allowed) { "the Art der Bewertung does not allow the value" }
        return state.copy(
            bewertungen =
                state.bewertungen + (matrikelnummer to GueltigeBewertung(bewertung, nummer)),
            hatteBewertungen = true,
        )
    }

    private fun checkCurrent(
        matrikelnummer: Matrikelnummer,
        bewertung: Bewertung,
    ) = checkFits(state.bewertungen[matrikelnummer]?.bewertung == bewertung) {
        "the old Bewertung differs"
    }

    private fun checkFits(
        condition: Boolean,
        problem: () -> String,
    ) = check(condition) { message(event, nummer, problem()) }

    private fun fail(problem: String): Nothing = error(message(event, nummer, problem))
}

/** Must not contain personal data, because it is written to the log. */
private fun message(
    event: PruefungsblockEvent,
    nummer: EventNummer,
    problem: String,
) = "Event $nummer ($event) does not fit: $problem"
