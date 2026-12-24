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
import sigma.pruefungId

private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val ANGELEGT = PruefungAngelegt(STAMMDATEN)

class EvolveTest {
    @Test
    fun `a new Pruefung has no Bewertungen and is not abgeschlossen`() {
        assertThat(replay(ANGELEGT)).isEqualTo(
            PruefungBewertungen(
                stammdaten = STAMMDATEN,
                version = EventNr(1),
                bewertungen = emptyMap(),
                hatteBewertungen = false,
                abgeschlossen = false,
            ),
        )
    }

    @Test
    fun `changes the Stammdaten`() {
        val state = replay(ANGELEGT, PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN))

        assertThat(state).isEqualTo(PruefungBewertungen(OTHER_STAMMDATEN, version = EventNr(2)))
    }

    @Test
    fun `adds and changes Bewertungen and remembers their last event`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                BewertungEingetragen(B, KRANK),
                BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
            )!!

        assertThat(state.bewertungen).isEqualTo(
            mapOf(
                A to GueltigeBewertung(NOTE_2_0, EventNr(4)),
                B to GueltigeBewertung(KRANK, EventNr(3)),
            ),
        )
        assertThat(state.hatteBewertungen).isTrue()
        assertThat(state.version).isEqualTo(EventNr(4))
    }

    @Test
    fun `confirming a different name does not count as a change of the Bewertung`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
            )!!

        assertThat(state.bewertungen).isEqualTo(mapOf(A to GueltigeBewertung(NOTE_1_3, EventNr(2))))
        assertThat(state.version).isEqualTo(EventNr(3))
    }

    @Test
    fun `a deleted Bewertung can be added again and has a new last event`() {
        val deleted =
            arrayOf(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), BewertungGeloescht(A, NOTE_1_3))

        assertThat(replay(*deleted)!!.bewertungen).isEmpty()
        assertThat(replay(*deleted)!!.hatteBewertungen).isTrue()
        assertThat(replay(*deleted, BewertungEingetragen(A, NOTE_1_3))!!.bewertungen)
            .isEqualTo(mapOf(A to GueltigeBewertung(NOTE_1_3, EventNr(4))))
    }

    @Test
    fun `the Art can change again after the last Bewertung has been deleted`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                BewertungGeloescht(A, NOTE_1_3),
                PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
                BewertungEingetragen(A, BESTANDEN),
            )!!

        assertThat(
            state.bewertungen,
        ).isEqualTo(mapOf(A to GueltigeBewertung(BESTANDEN, EventNr(5))))
    }

    @Test
    fun `the Abschluss can be revoked and repeated`() {
        val events = arrayOf(ANGELEGT, BewertungEingetragen(A, NOTE_1_3), PruefungAbgeschlossen(1))

        assertThat(replay(*events)!!.abgeschlossen).isTrue()
        assertThat(replay(*events, PruefungAbschlussAufgehoben)!!.abgeschlossen).isFalse()
        val repeated = replay(*events, PruefungAbschlussAufgehoben, PruefungAbgeschlossen(1))
        assertThat(repeated!!.abgeschlossen).isTrue()
    }

    @Test
    fun `the last Bewertung can be deleted together with the Abschluss`() {
        val state =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_3),
                PruefungAbgeschlossen(1),
                BewertungGeloescht(A, NOTE_1_3),
                PruefungAbschlussAufgehoben,
            )!!

        assertThat(state.abgeschlossen).isFalse()
        assertThat(state.bewertungen).isEmpty()
    }

    @Test
    fun `a removed Pruefung can be created again and the numbers continue`() {
        val removed = arrayOf(ANGELEGT, PruefungEntfernt(STAMMDATEN))

        assertThat(replay(*removed)).isNull()
        assertThat(replay(*removed, PruefungAngelegt(OTHER_STAMMDATEN)))
            .isEqualTo(PruefungBewertungen(OTHER_STAMMDATEN, version = EventNr(3)))
    }

    @Test
    fun `fails if the Pruefung does not exist`() {
        listOf(
            PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
            PruefungEntfernt(STAMMDATEN),
            BewertungEingetragen(A, NOTE_1_3),
            BewertungGeaendert(A, NOTE_1_3, NOTE_2_0),
            BewertungGeloescht(A, NOTE_1_3),
            AbweichenderNameBestaetigt(A, "Vera", "Beispiel"),
            PruefungAbgeschlossen(1),
            PruefungAbschlussAufgehoben,
        ).forEach { assertDoesNotFit("does not exist", it) }
    }

    @Test
    fun `fails if the event does not fit the state`() {
        val eingetragen = BewertungEingetragen(A, NOTE_1_3)
        val otherName = STAMMDATEN.copy(name = "Anders")

        assertDoesNotFit("already exists", ANGELEGT, ANGELEGT)
        assertDoesNotFit(
            "old Stammdaten differ",
            ANGELEGT,
            PruefungStammdatenGeaendert(otherName, STAMMDATEN),
        )
        assertDoesNotFit(
            "there are Bewertungen",
            ANGELEGT,
            eingetragen,
            PruefungStammdatenGeaendert(STAMMDATEN, OTHER_STAMMDATEN),
        )
        assertDoesNotFit("Stammdaten differ", ANGELEGT, PruefungEntfernt(otherName))
        assertDoesNotFit(
            "there have been Bewertungen",
            ANGELEGT,
            eingetragen,
            BewertungGeloescht(A, NOTE_1_3),
            PruefungEntfernt(STAMMDATEN),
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
        assertDoesNotFit("number of", ANGELEGT, eingetragen, PruefungAbgeschlossen(2))
        assertDoesNotFit(
            "already abgeschlossen",
            ANGELEGT,
            eingetragen,
            PruefungAbgeschlossen(1),
            PruefungAbgeschlossen(1),
        )
        assertDoesNotFit("not abgeschlossen", ANGELEGT, PruefungAbschlussAufgehoben)
    }

    @Test
    fun `the ID never changes`() {
        val other = STAMMDATEN.copy(id = pruefungId("other"))

        assertThatIllegalArgumentException()
            .isThrownBy { PruefungStammdatenGeaendert(STAMMDATEN, other) }
        assertDoesNotFit("Stammdaten differ", ANGELEGT, PruefungEntfernt(other))
    }

    @Test
    fun `fails if a number is missing or repeated`() {
        val state = evolve(null, ANGELEGT, EventNr(1))

        listOf(1, 3).forEach { nr ->
            assertThatIllegalStateException()
                .isThrownBy { evolve(state, BewertungEingetragen(A, NOTE_1_3), EventNr(nr)) }
                .withMessageContaining("does not follow 1")
        }
    }

    @Test
    fun `the numbers of the events begin with 1`() {
        listOf(0, -1).forEach { assertThatIllegalArgumentException().isThrownBy { EventNr(it) } }
    }

    @Test
    fun `there are no events without a change`() {
        listOf<() -> PruefungEvent>(
            { PruefungStammdatenGeaendert(STAMMDATEN, STAMMDATEN) },
            { BewertungGeaendert(A, KRANK, KRANK) },
            { PruefungAbgeschlossen(0) },
            { AbweichenderNameBestaetigt(A, " ", "Beispiel") },
            { AbweichenderNameBestaetigt(A, "Vera", "") },
        ).forEach { assertThatIllegalArgumentException().isThrownBy { it() } }
    }

    @Test
    fun `texts for logs contain no personal data`() {
        val state = replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_3))!!

        assertThat("$state").isEqualTo("PruefungBewertungen(2026-WS/INF 007a, version 2)")
        assertThat("${state.bewertungen.values}").isEqualTo("[GueltigeBewertung(event 2)]")
        assertThat("${BewertungEingetragen(A, NOTE_1_3)}").isEqualTo("BewertungEingetragen")
        assertThat("${AbweichenderNameBestaetigt(A, "Vera", "Beispiel")}")
            .isEqualTo("AbweichenderNameBestaetigt")
        assertThat("$PruefungAbschlussAufgehoben").isEqualTo("PruefungAbschlussAufgehoben")
    }

    private fun replay(vararg events: PruefungEvent): PruefungBewertungen? =
        events.foldIndexed(null as PruefungBewertungen?) { i, state, event ->
            evolve(state, event, EventNr(i + 1))
        }

    /** The last event does not fit, all others do. */
    private fun assertDoesNotFit(
        problem: String,
        vararg events: PruefungEvent,
    ) {
        val state = replay(*events.dropLast(1).toTypedArray())
        assertThatIllegalStateException()
            .describedAs("${events.toList()}")
            .isThrownBy { evolve(state, events.last(), EventNr(events.size)) }
            .withMessageContaining(problem)
            .withMessageNotContainingAny("1111", "2222", "NOTE", "Vera", "Beispiel", "Anders")
    }
}
