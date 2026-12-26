package sigma.domain

/**
 * The current state of a Pruefungsblock with its Bewertungen, computed from its events by
 * [evolve]. It does not contain its ID, which is the key under which the events are stored.
 */
data class PruefungsblockBewertungen(
    val stammdaten: PruefungsblockStammdaten,
    /** The number of its last event. */
    val version: EventNr,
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

    /** Without the data, because logs must not contain Bewertungen, names or Matrikelnummern. */
    override fun toString() = "PruefungsblockBewertungen(version $version)"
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
    val lastEvent: EventNr,
) {
    override fun toString() = "GueltigeBewertung(event $lastEvent)"
}

/**
 * Computes the state after the [event] with the number [nr]. The state is `null` as long as the
 * Pruefungsblock has no events. Fails if the event does not fit the state: then the events are
 * damaged, or a rule for creating them is wrong.
 */
fun evolve(
    state: PruefungsblockBewertungen?,
    event: PruefungsblockEvent,
    nr: EventNr,
): PruefungsblockBewertungen {
    if (state == null) {
        check(event is PruefungsblockAngelegt) {
            message(event, nr, "the Pruefungsblock does not exist")
        }
        check(nr == EventNr.FIRST) { message(event, nr, "it is not the first event") }
        return PruefungsblockBewertungen(event.stammdaten, version = nr)
    }
    check(nr == state.version.next) { message(event, nr, "it does not follow ${state.version}") }
    check(!state.entfernt) { message(event, nr, "the Pruefungsblock has been removed") }
    return EventOnPruefungsblock(state, event, nr).apply().copy(version = nr)
}

/** An event for a Pruefungsblock that exists and has not been removed. */
private class EventOnPruefungsblock(
    private val state: PruefungsblockBewertungen,
    private val event: PruefungsblockEvent,
    private val nr: EventNr,
) {
    fun apply(): PruefungsblockBewertungen =
        when (event) {
            is PruefungsblockAngelegt -> fail("the Pruefungsblock already exists")
            is PruefungsblockStammdatenGeaendert -> change(event)
            is PruefungsblockEntfernt -> {
                checkFits(event.stammdaten == state.stammdaten) { "the Stammdaten differ" }
                checkFits(!state.hatteBewertungen) { "there have been Bewertungen" }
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
        val sameArt = event.neu.art == state.stammdaten.art
        checkFits(sameArt || state.bewertungen.isEmpty()) { "there are Bewertungen" }
        return state.copy(stammdaten = event.neu)
    }

    private fun set(
        matrikelnummer: Matrikelnummer,
        bewertung: Bewertung,
    ): PruefungsblockBewertungen {
        val allowed = state.stammdaten.art in bewertung.arten
        checkFits(allowed) { "the Art der Bewertung does not allow the value" }
        return state.copy(
            bewertungen = state.bewertungen + (matrikelnummer to GueltigeBewertung(bewertung, nr)),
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
    ) = check(condition) { message(event, nr, problem()) }

    private fun fail(problem: String): Nothing = error(message(event, nr, problem))
}

/** Must not contain personal data, because it is written to the log. */
private fun message(
    event: PruefungsblockEvent,
    nr: EventNr,
    problem: String,
) = "Event $nr ($event) does not fit: $problem"
