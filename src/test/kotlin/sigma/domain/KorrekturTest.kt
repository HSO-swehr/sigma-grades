package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.kennung
import sigma.matrikelnummer
import java.time.LocalTime

private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val C = matrikelnummer("3333")
private val ANGELEGT = PruefungsblockAngelegt(STAMMDATEN)

/** The events 2 and 3. */
private val A_EINGETRAGEN = BewertungEingetragen(A, Bewertung.NOTE_1_3)
private val B_EINGETRAGEN = BewertungEingetragen(B, Bewertung.KRANK)
private val A_NUMMER = EventNummer(2)
private val B_NUMMER = EventNummer(3)

/** The rules for single Bewertungen after the Abschluss (requirements, section 4.6). */
class KorrekturTest {
    private val one = replay(ANGELEGT, A_EINGETRAGEN, PruefungsblockAbgeschlossen(1))
    private val two =
        replay(ANGELEGT, A_EINGETRAGEN, B_EINGETRAGEN, PruefungsblockAbgeschlossen(2))

    /** Every state in which nobody can correct a Bewertung. */
    private val open =
        mapOf(
            "entered" to replay(ANGELEGT, A_EINGETRAGEN),
            "Abschluss revoked" to
                replay(
                    ANGELEGT,
                    A_EINGETRAGEN,
                    PruefungsblockAbgeschlossen(1),
                    PruefungsblockAbschlussAufgehoben,
                ),
        )

    // ---------- Adding ----------

    @Test
    fun `adding gives one event, and the Pruefungsblock stays abgeschlossen`() {
        val command = BewertungHinzufuegen(one.letzteEventNummer, B, Bewertung.NOTE_5_0)

        val after = accept(one, command, BewertungEingetragen(B, Bewertung.NOTE_5_0))

        assertThat(after).isEqualTo(
            one.copy(
                letzteEventNummer = EventNummer(4),
                bewertungen =
                    one.bewertungen + (B to GueltigeBewertung(Bewertung.NOTE_5_0, EventNummer(4))),
            ),
        )
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
    }

    @Test
    fun `a deleted Bewertung can be added again, also with the same value`() {
        val state = replay(two, BewertungGeloescht(A, Bewertung.NOTE_1_3))

        val command = BewertungHinzufuegen(state.letzteEventNummer, A, Bewertung.NOTE_1_3)
        val after = accept(state, command, A_EINGETRAGEN)

        assertThat(after.bewertungen.getValue(A).letzteEventNummer).isEqualTo(EventNummer(6))
    }

    @Test
    fun `an existing Bewertung cannot be added, whatever its value`() {
        listOf(Bewertung.NOTE_1_3, Bewertung.NOTE_2_0, Bewertung.BESTANDEN).forEach {
            assertRejected(
                one,
                BewertungHinzufuegen(one.letzteEventNummer, A, it),
                CommandRejection.BEWERTUNG_EXISTS,
            )
        }
    }

    @Test
    fun `before the Abschluss nothing can be added`() {
        (open + ("without Bewertungen" to replay(ANGELEGT))).forEach { (what, state) ->
            // The first one exists in some of the states.
            listOf(A, B).forEach {
                assertRejected(
                    state,
                    BewertungHinzufuegen(state.letzteEventNummer, it, Bewertung.NOTE_1_0),
                    CommandRejection.NOT_ABGESCHLOSSEN,
                    what,
                )
            }
        }
    }

    @Test
    fun `any change of the Pruefungsblock makes the seen state outdated for adding`() {
        otherChanges().forEach { (what, event) ->
            val state = replay(two, event)
            assertRejected(
                state,
                BewertungHinzufuegen(two.letzteEventNummer, C, Bewertung.NOTE_1_0),
                CommandRejection.VERSION_OUTDATED,
                what,
            )
        }
    }

    // ---------- Changing ----------

    @Test
    fun `changing gives one event with the old and the new value`() {
        val command = BewertungAendern(A, A_NUMMER, Bewertung.TAEUSCHUNG)

        val event = BewertungGeaendert(A, Bewertung.NOTE_1_3, Bewertung.TAEUSCHUNG)
        val after = accept(two, command, event)

        assertThat(after).isEqualTo(
            two.copy(
                letzteEventNummer = EventNummer(5),
                bewertungen =
                    two.bewertungen + (
                        A to
                            GueltigeBewertung(
                                Bewertung.TAEUSCHUNG,
                                EventNummer(5),
                            )
                    ),
            ),
        )
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
    }

    @Test
    fun `the current value is no change`() {
        assertRejected(
            one,
            BewertungAendern(A, A_NUMMER, Bewertung.NOTE_1_3),
            CommandRejection.BEWERTUNG_UNCHANGED,
        )
    }

    // ---------- Deleting ----------

    @Test
    fun `deleting one of several gives one event, and the Abschluss stays`() {
        val command = BewertungLoeschen(B, B_NUMMER, endsAbschluss = false)

        val after = accept(two, command, BewertungGeloescht(B, Bewertung.KRANK))

        assertThat(after)
            .isEqualTo(
                two.copy(
                    letzteEventNummer = EventNummer(5),
                    bewertungen =
                        two.bewertungen - B,
                ),
            )
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        assertThat(after.locked).isTrue()
    }

    @Test
    fun `deleting the last one also revokes the Abschluss`() {
        // Another one that has been deleted does not count.
        val state = replay(two, BewertungGeloescht(B, Bewertung.KRANK))

        val after =
            accept(
                state,
                BewertungLoeschen(A, A_NUMMER, endsAbschluss = true),
                BewertungGeloescht(A, Bewertung.NOTE_1_3),
                PruefungsblockAbschlussAufgehoben,
            )

        assertThat(after.letzteEventNummer).isEqualTo(EventNummer(7))
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
        assertThat(after.locked).isFalse()
        assertThat(after.removable).isFalse()
    }

    @Test
    fun `nothing is deleted if the Benutzer expects something else for the Abschluss`() {
        assertRejected(
            one,
            BewertungLoeschen(A, A_NUMMER, endsAbschluss = false),
            CommandRejection.ABSCHLUSS_NOT_AS_EXPECTED,
        )
        assertRejected(
            two,
            BewertungLoeschen(A, A_NUMMER, endsAbschluss = true),
            CommandRejection.ABSCHLUSS_NOT_AS_EXPECTED,
        )
    }

    // ---------- Changing and deleting ----------

    @Test
    fun `before the Abschluss nothing can be changed or deleted`() {
        open.forEach { (what, state) ->
            // The last one would be rejected after the Abschluss as well.
            listOf(Bewertung.NOTE_2_0, Bewertung.NOTE_1_3, Bewertung.BESTANDEN).forEach {
                assertRejected(
                    state,
                    BewertungAendern(A, A_NUMMER, it),
                    CommandRejection.NOT_ABGESCHLOSSEN,
                    what,
                )
            }
            listOf(true, false).forEach {
                assertRejected(
                    state,
                    BewertungLoeschen(A, A_NUMMER, it),
                    CommandRejection.NOT_ABGESCHLOSSEN,
                    what,
                )
            }
        }
    }

    @Test
    fun `a missing, a changed and a deleted Bewertung are outdated before all other rules`() {
        val changed = replay(two, BewertungGeaendert(A, Bewertung.NOTE_1_3, Bewertung.NOTE_2_0))
        val deleted = replay(two, BewertungGeloescht(A, Bewertung.NOTE_1_3))
        // The same value as before, but it is another Bewertung.
        val again = replay(deleted, A_EINGETRAGEN)
        val empty = replay(one, BewertungGeloescht(A, Bewertung.NOTE_1_3))

        listOf(
            replay(ANGELEGT),
            changed,
            deleted,
            again,
            empty,
        ).forEach { assertOutdated(it, A_NUMMER) }
        // The version of the Pruefungsblock and the event of another Bewertung are no replacement.
        listOf(two.letzteEventNummer, B_NUMMER, EventNummer(1), EventNummer(99)).forEach {
            assertOutdated(two, it)
        }

        val nummer = again.bewertungen.getValue(A).letzteEventNummer
        accept(
            again,
            BewertungAendern(A, nummer, Bewertung.NOTE_2_0),
            BewertungGeaendert(A, Bewertung.NOTE_1_3, Bewertung.NOTE_2_0),
        )
    }

    @Test
    fun `changes of the Stammdaten and of other Bewertungen do not matter`() {
        otherChanges().forEach { (what, event) ->
            val state = replay(two, event)
            assertThat(decide(state, BewertungAendern(A, A_NUMMER, Bewertung.NOTE_2_0)))
                .describedAs(what)
                .isInstanceOf(ActionOutcome.Accepted::class.java)
            assertThat(decide(state, BewertungLoeschen(A, A_NUMMER, state.bewertungen.size == 1)))
                .describedAs(what)
                .isInstanceOf(ActionOutcome.Accepted::class.java)
        }
    }

    // ---------- All of them ----------

    @Test
    fun `the Art der Bewertung decides which values can be added and chosen`() {
        BewertungArt.entries.forEach { art ->
            val start = if (art == BewertungArt.BENOTET) Bewertung.NOTE_1_0 else Bewertung.BESTANDEN
            val stammdaten = STAMMDATEN.copy(art = art, beginn = LocalTime.of(9, 0))
            val state =
                replay(
                    PruefungsblockAngelegt(stammdaten),
                    BewertungEingetragen(A, start),
                    PruefungsblockAbgeschlossen(1),
                )

            (Bewertung.entries - start).forEach {
                val add = BewertungHinzufuegen(state.letzteEventNummer, B, it)
                val change = BewertungAendern(A, A_NUMMER, it)
                if (art in it.arten) {
                    accept(state, add, BewertungEingetragen(B, it))
                    accept(state, change, BewertungGeaendert(A, start, it))
                } else {
                    val rejection = CommandRejection.BEWERTUNG_OTHER_ART
                    assertRejected(state, add, rejection, "$it")
                    assertRejected(state, change, rejection, "$it")
                }
            }
        }
    }

    @Test
    fun `the texts of the commands contain no data`() {
        assertThat("${BewertungHinzufuegen(EventNummer(1), A, Bewertung.KRANK)}")
            .isEqualTo("BewertungHinzufuegen")
        assertThat("${BewertungAendern(A, EventNummer(1), Bewertung.KRANK)}")
            .isEqualTo("BewertungAendern")
        assertThat("${BewertungLoeschen(A, EventNummer(1), endsAbschluss = true)}")
            .isEqualTo("BewertungLoeschen")
    }

    // ---------- Helpers ----------

    /** What can happen to [two] without a change of the Bewertung [A]. */
    private fun otherChanges(): Map<String, PruefungsblockEvent> {
        val neu = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
        return mapOf(
            "Stammdaten" to PruefungsblockStammdatenGeaendert(STAMMDATEN, neu),
            "changed" to BewertungGeaendert(B, Bewertung.KRANK, Bewertung.NOTE_5_0),
            "deleted" to BewertungGeloescht(B, Bewertung.KRANK),
            "added" to BewertungEingetragen(matrikelnummer("4444"), Bewertung.FEHLT),
        )
    }

    /** Nobody can change or delete the Bewertung [A] with this event. */
    private fun assertOutdated(
        state: PruefungsblockBewertungen,
        letzteEventNummer: EventNummer,
    ) {
        val outdated = CommandRejection.BEWERTUNG_OUTDATED
        listOf(Bewertung.NOTE_3_0, Bewertung.NOTE_1_3, Bewertung.BESTANDEN).forEach {
            assertRejected(state, BewertungAendern(A, letzteEventNummer, it), outdated)
        }
        listOf(true, false).forEach {
            assertRejected(state, BewertungLoeschen(A, letzteEventNummer, it), outdated)
        }
    }

    private fun assertRejected(
        state: PruefungsblockBewertungen,
        command: PruefungsblockCommand,
        rejection: CommandRejection,
        what: String = "",
    ) {
        assertThat(decide(state, command))
            .describedAs("$command $what")
            .isEqualTo(ActionOutcome.Rejected(rejection))
    }

    /** The command gives exactly these events. Returns the state after them. */
    private fun accept(
        state: PruefungsblockBewertungen,
        command: PruefungsblockCommand,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockBewertungen {
        assertThat(decide(state, command)).isEqualTo(ActionOutcome.Accepted(events.toList()))
        return replay(state, *events)
    }

    private fun replay(vararg events: PruefungsblockEvent): PruefungsblockBewertungen =
        replay(evolve(null, events.first(), EventNummer.FIRST), *events.drop(1).toTypedArray())

    private fun replay(
        state: PruefungsblockBewertungen,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockBewertungen =
        events.fold(state) { before, event -> evolve(before, event, before.letzteEventNummer.next) }
}
