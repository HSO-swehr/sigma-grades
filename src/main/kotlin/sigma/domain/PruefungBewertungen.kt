package sigma.domain

/** The current state of a Pruefung with its Bewertungen, computed from its events by [evolve]. */
data class PruefungBewertungen(
    val stammdaten: PruefungStammdaten,
    /** The number of its last event. */
    val version: EventNr,
    /** Only the valid ones, without those that have been deleted. */
    val bewertungen: Map<Matrikelnummer, GueltigeBewertung> = emptyMap(),
    /** Stays true after the last Bewertung has been deleted. */
    val hatteBewertungen: Boolean = false,
    val abgeschlossen: Boolean = false,
) {
    val id: PruefungId get() = stammdaten.id

    val zustand: ZustandPruefung
        get() =
            when {
                abgeschlossen -> ZustandPruefung.ABGESCHLOSSEN
                bewertungen.isNotEmpty() -> ZustandPruefung.BEWERTUNGEN_EINGETRAGEN
                else -> ZustandPruefung.OHNE_BEWERTUNGEN
            }

    /** Without the data, because logs must not contain Bewertungen or Matrikelnummern. */
    override fun toString() = "PruefungBewertungen($id, version $version)"
}

/** See requirements, section 4.2. */
enum class ZustandPruefung {
    OHNE_BEWERTUNGEN,
    BEWERTUNGEN_EINGETRAGEN,
    ABGESCHLOSSEN,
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
 * Pruefung does not exist, and after it has been removed. Fails if the event does not fit the state:
 * then the events are damaged, or a rule for creating them is wrong.
 */
fun evolve(
    state: PruefungBewertungen?,
    event: PruefungEvent,
    nr: EventNr,
): PruefungBewertungen? {
    if (event is PruefungAngelegt) {
        check(state == null) { message(event, nr, "the Pruefung already exists") }
        return PruefungBewertungen(event.stammdaten, version = nr)
    }
    checkNotNull(state) { message(event, nr, "the Pruefung does not exist") }
    check(nr == state.version.next) { message(event, nr, "it does not follow ${state.version}") }
    return EventOnPruefung(state, event, nr).apply()?.copy(version = nr)
}

/** An event for a Pruefung that already exists. */
private class EventOnPruefung(
    private val state: PruefungBewertungen,
    private val event: PruefungEvent,
    private val nr: EventNr,
) {
    fun apply(): PruefungBewertungen? =
        when (event) {
            is PruefungAngelegt -> error("Already handled")
            is PruefungStammdatenGeaendert -> change(event)
            is PruefungEntfernt -> {
                checkFits(event.stammdaten == state.stammdaten) { "the Stammdaten differ" }
                checkFits(!state.hatteBewertungen) { "there have been Bewertungen" }
                null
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
            is PruefungAbgeschlossen -> {
                checkFits(!state.abgeschlossen) { "the Pruefung is already abgeschlossen" }
                val sameNumber = event.anzahlBewertungen == state.bewertungen.size
                checkFits(sameNumber) { "the number of Bewertungen differs" }
                state.copy(abgeschlossen = true)
            }
            PruefungAbschlussAufgehoben -> {
                checkFits(state.abgeschlossen) { "the Pruefung is not abgeschlossen" }
                state.copy(abgeschlossen = false)
            }
        }

    private fun change(event: PruefungStammdatenGeaendert): PruefungBewertungen {
        checkFits(event.alt == state.stammdaten) { "the old Stammdaten differ" }
        val sameArt = event.neu.art == state.stammdaten.art
        checkFits(sameArt || state.bewertungen.isEmpty()) { "there are Bewertungen" }
        return state.copy(stammdaten = event.neu)
    }

    private fun set(
        matrikelnummer: Matrikelnummer,
        bewertung: Bewertung,
    ): PruefungBewertungen {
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
}

/** Must not contain personal data, because it is written to the log. */
private fun message(
    event: PruefungEvent,
    nr: EventNr,
    problem: String,
) = "Event $nr ($event) does not fit: $problem"
