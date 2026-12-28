package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.Test
import sigma.OTHER_STAMMDATEN
import sigma.STAMMDATEN
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.matrikelnummer

private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val ANGELEGT = PruefungsblockAngelegt(STAMMDATEN)

class EvolveTest {
    @Test
    fun `a new Pruefungsblock has no Bewertungen and is not abgeschlossen`() {
        assertThat(replay(ANGELEGT)).isEqualTo(
            PruefungsblockBewertungen(
                stammdaten = STAMMDATEN,
                letzteEventNummer = EventNummer(1),
                bewertungen = emptyMap(),
                hatteBewertungen = false,
                abgeschlossen = false,
                entfernt = false,
            ),
        )
    }

    @Test
    fun `changes all Stammdaten`() {
        val state =
            replay(ANGELEGT, PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN))

        assertThat(
            state,
        ).isEqualTo(PruefungsblockBewertungen(OTHER_STAMMDATEN, letzteEventNummer = EventNummer(2)))
    }

    @Test
    fun `adds and changes Bewertungen and remembers their last event`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                BewertungEingetragen(B, KRANK),
                BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
            )

        assertThat(state.bewertungen).isEqualTo(
            mapOf(
                A to GueltigeBewertung(NOTE_2_0, EventNummer(4)),
                B to GueltigeBewertung(KRANK, EventNummer(3)),
            ),
        )
        assertThat(state.hatteBewertungen).isTrue()
        assertThat(state.letzteEventNummer).isEqualTo(EventNummer(4))
    }

    @Test
    fun `confirming a different name does not count as a change of the Bewertung`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
            )

        assertThat(state.bewertungen).isEqualTo(
            mapOf(
                A to GueltigeBewertung(NOTE_1_3, EventNummer(2)),
            ),
        )
        assertThat(state.letzteEventNummer).isEqualTo(EventNummer(3))
    }

    @Test
    fun `a deleted Bewertung can be added again and has a new last event`() {
        val deleted =
            arrayOf(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungGeloescht(A, NOTE_1_3))

        assertThat(replay(*deleted).bewertungen).isEmpty()
        assertThat(replay(*deleted).hatteBewertungen).isTrue()
        assertThat(replay(*deleted, BewertungEingetragen(A, NOTE_1_3)).bewertungen)
            .isEqualTo(mapOf(A to GueltigeBewertung(NOTE_1_3, EventNummer(4))))
    }

    @Test
    fun `the Art can change again after the last Bewertung has been deleted`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                BewertungGeloescht(A, NOTE_1_3),
                PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
                BewertungEingetragen(A, BESTANDEN),
            )

        assertThat(
            state.bewertungen,
        ).isEqualTo(mapOf(A to GueltigeBewertung(BESTANDEN, EventNummer(5))))
    }

    /** The same rule as for the command (requirements, section 4.1). */
    @Test
    fun `with a Bewertung an event cannot change Datum, Beginn, Namen or Art`() {
        listOf(
            STAMMDATEN.copy(datum = STAMMDATEN.datum.plusDays(1)),
            STAMMDATEN.copy(beginn = STAMMDATEN.beginn.plusMinutes(1)),
            STAMMDATEN.copy(namen = listOf("Anders")),
            STAMMDATEN.copy(namen = STAMMDATEN.namen + "Anders"),
            STAMMDATEN.copy(namen = STAMMDATEN.namen.take(1)),
            STAMMDATEN.copy(namen = STAMMDATEN.namen.reversed()),
            STAMMDATEN.copy(art = BewertungArt.UNBENOTET),
        ).forEach {
            assertDoesNotFit(
                "there are Bewertungen",
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                PruefungsblockStammdatenGeaendert(STAMMDATEN, it),
            )
        }
    }

    @Test
    fun `with a Bewertung an event can change Pruefer and Studiengaenge`() {
        val neu = STAMMDATEN.copy(pruefer = emptySet(), studiengaenge = emptySet())

        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                PruefungsblockAbgeschlossen(1),
                PruefungsblockStammdatenGeaendert(STAMMDATEN, neu),
            )

        assertThat(state.stammdaten).isEqualTo(neu)
        assertThat(state.bewertungen).hasSize(1)
        assertThat(state.abgeschlossen).isTrue()
    }

    @Test
    fun `the Abschluss can be revoked and repeated`() {
        val events =
            arrayOf(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), PruefungsblockAbgeschlossen(1))

        assertThat(replay(*events).abgeschlossen).isTrue()
        assertThat(replay(*events, PruefungsblockAbschlussAufgehoben).abgeschlossen).isFalse()
        val repeated =
            replay(*events, PruefungsblockAbschlussAufgehoben, PruefungsblockAbgeschlossen(1))
        assertThat(repeated.abgeschlossen).isTrue()
    }

    @Test
    fun `the last Bewertung can be deleted together with the Abschluss`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                PruefungsblockAbgeschlossen(1),
                BewertungGeloescht(A, NOTE_1_3),
                PruefungsblockAbschlussAufgehoben,
            )

        assertThat(state.abgeschlossen).isFalse()
        assertThat(state.bewertungen).isEmpty()
    }

    @Test
    fun `a removed Pruefungsblock stays removed`() {
        val removed = arrayOf(ANGELEGT, PruefungsblockEntfernt(STAMMDATEN))

        assertThat(replay(*removed)).isEqualTo(
            PruefungsblockBewertungen(
                STAMMDATEN,
                letzteEventNummer = EventNummer(2),
                entfernt = true,
            ),
        )
        listOf(
            ANGELEGT,
            PruefungsblockAngelegt(OTHER_STAMMDATEN),
            PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
            PruefungsblockEntfernt(STAMMDATEN),
            BewertungEingetragen(A, NOTE_1_3),
            BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
            BewertungGeloescht(A, NOTE_1_3),
            AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
            PruefungsblockAbgeschlossen(1),
            PruefungsblockAbschlussAufgehoben,
        ).forEach { assertDoesNotFit("has been removed", *removed, it) }
    }

    @Test
    fun `fails if the Pruefungsblock does not exist`() {
        listOf(
            PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
            PruefungsblockEntfernt(STAMMDATEN),
            BewertungEingetragen(A, NOTE_1_3),
            BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
            BewertungGeloescht(A, NOTE_1_3),
            AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
            PruefungsblockAbgeschlossen(1),
            PruefungsblockAbschlussAufgehoben,
        ).forEach { assertDoesNotFit("does not exist", it) }
    }

    @Test
    fun `the first event has the number 1`() {
        assertThatIllegalStateException()
            .isThrownBy { evolve(null, ANGELEGT, EventNummer(2)) }
            .withMessageContaining("not the first event")
    }

    @Test
    fun `fails if the event does not fit the state`() {
        val eingetragen = BewertungEingetragen(A, NOTE_1_3)
        val otherName = STAMMDATEN.copy(namen = listOf("Anders"))

        assertDoesNotFit("already exists", ANGELEGT, ANGELEGT)
        assertDoesNotFit(
            "old Stammdaten differ",
            ANGELEGT,
            PruefungsblockStammdatenGeaendert(otherName, STAMMDATEN),
        )
        assertDoesNotFit(
            "there are Bewertungen",
            ANGELEGT,
            eingetragen,
            PruefungsblockStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
        )
        assertDoesNotFit("Stammdaten differ", ANGELEGT, PruefungsblockEntfernt(otherName))
        assertDoesNotFit(
            "there have been Bewertungen",
            ANGELEGT,
            eingetragen,
            BewertungGeloescht(A, NOTE_1_3),
            PruefungsblockEntfernt(STAMMDATEN),
        )
        assertDoesNotFit("already exists", ANGELEGT, eingetragen, eingetragen)
        assertDoesNotFit("does not allow", ANGELEGT, BewertungEingetragen(A, BESTANDEN))
        assertDoesNotFit(
            "does not allow",
            ANGELEGT,
            eingetragen,
            BewertungGeaendert(A, NOTE_1_3, BESTANDEN),
        )
        assertDoesNotFit(
            "old Bewertung differs",
            ANGELEGT,
            eingetragen,
            BewertungGeaendert(A, KRANK, NOTE_2_0),
        )
        assertDoesNotFit(
            "old Bewertung differs",
            ANGELEGT,
            eingetragen,
            BewertungGeloescht(B, NOTE_1_3),
        )
        assertDoesNotFit(
            "does not exist",
            ANGELEGT,
            eingetragen,
            AbweichenderNameBestaetigt(B, "Vera", "Beispiel"),
        )
        assertDoesNotFit("number of", ANGELEGT, eingetragen, PruefungsblockAbgeschlossen(2))
        assertDoesNotFit(
            "already abgeschlossen",
            ANGELEGT,
            eingetragen,
            PruefungsblockAbgeschlossen(1),
            PruefungsblockAbgeschlossen(1),
        )
        assertDoesNotFit("not abgeschlossen", ANGELEGT, PruefungsblockAbschlussAufgehoben)
    }

    @Test
    fun `fails if a number is missing or repeated`() {
        val state = evolve(null, ANGELEGT, EventNummer(1))

        listOf(1, 3).map(::EventNummer).forEach { nummer ->
            assertThatIllegalStateException()
                .isThrownBy { evolve(state, BewertungEingetragen(A, NOTE_1_3), nummer) }
                .withMessageContaining("does not follow 1")
        }
    }

    @Test
    fun `the numbers of the events begin with 1`() {
        listOf(
            0,
            -1,
        ).forEach { assertThatIllegalArgumentException().isThrownBy { EventNummer(it) } }
    }

    @Test
    fun `there are no events without a change`() {
        listOf<() -> PruefungsblockEvent>(
            { PruefungsblockStammdatenGeaendert(STAMMDATEN, STAMMDATEN) },
            { BewertungGeaendert(A, KRANK, KRANK) },
            { PruefungsblockAbgeschlossen(0) },
            { AbweichenderNameBestaetigt(A, " ", "Beispiel") },
            { AbweichenderNameBestaetigt(A, "Vera", "") },
        ).forEach { assertThatIllegalArgumentException().isThrownBy { it() } }
    }

    @Test
    fun `texts for logs contain no personal data`() {
        val state = replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))

        assertThat("$state").isEqualTo("PruefungsblockBewertungen(letzteEventNummer 2)")
        assertThat("${state.bewertungen.values}").isEqualTo("[GueltigeBewertung(event 2)]")
        assertThat("${BewertungEingetragen(A, NOTE_1_3)}").isEqualTo("BewertungEingetragen")
        assertThat("${AbweichenderNameBestaetigt(A, "Vera", "Beispiel")}")
            .isEqualTo("AbweichenderNameBestaetigt")
        assertThat(
            "$PruefungsblockAbschlussAufgehoben",
        ).isEqualTo("PruefungsblockAbschlussAufgehoben")
    }

    private fun replay(vararg events: PruefungsblockEvent): PruefungsblockBewertungen =
        checkNotNull(replayOrNull(events.toList())) { "There is no event" }

    private fun replayOrNull(events: List<PruefungsblockEvent>): PruefungsblockBewertungen? =
        events.foldIndexed(null as PruefungsblockBewertungen?) { i, state, event ->
            evolve(state, event, EventNummer(i + 1))
        }

    /** The last event does not fit, all others do. */
    private fun assertDoesNotFit(
        problem: String,
        vararg events: PruefungsblockEvent,
    ) {
        val state = replayOrNull(events.dropLast(1))
        assertThatIllegalStateException()
            .describedAs("${events.toList()}")
            .isThrownBy { evolve(state, events.last(), EventNummer(events.size)) }
            .withMessageContaining(problem)
            .withMessageNotContainingAny(
                "1111",
                "2222",
                "NOTE",
                "Vera",
                "Beispiel",
                "Anders",
                "Informatik",
            )
    }
}
