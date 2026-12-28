package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.kennung
import sigma.matrikelnummer
import sigma.studiengangIds
import java.time.LocalTime

private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val C = matrikelnummer("3333")
private val ANGELEGT = PruefungsblockAngelegt(STAMMDATEN)
private val EINGETRAGEN = BewertungEingetragen(A, Bewertung.NOTE_1_3)
private val GELOESCHT = BewertungGeloescht(A, Bewertung.NOTE_1_3)

/** Each one changes a single value that is locked while there are Bewertungen. */
private val LOCKED_CHANGES =
    mapOf(
        "Datum" to STAMMDATEN.copy(datum = STAMMDATEN.datum.plusDays(1)),
        "Beginn" to STAMMDATEN.copy(beginn = LocalTime.of(10, 30)),
        "other names" to STAMMDATEN.copy(namen = listOf("Algebra", "Analysis")),
        "more names" to STAMMDATEN.copy(namen = STAMMDATEN.namen + "Algebra"),
        "fewer names" to STAMMDATEN.copy(namen = STAMMDATEN.namen.take(1)),
        "order of the names" to STAMMDATEN.copy(namen = STAMMDATEN.namen.reversed()),
        "Art" to STAMMDATEN.copy(art = BewertungArt.UNBENOTET),
    )

/** Each one changes a single value that can always change. */
private val FREE_CHANGES =
    mapOf(
        "other Pruefer" to STAMMDATEN.copy(pruefer = setOf(kennung("tfischer"))),
        "more Pruefer" to STAMMDATEN.copy(pruefer = STAMMDATEN.pruefer + kennung("tfischer")),
        "no Pruefer" to STAMMDATEN.copy(pruefer = emptySet()),
        "other Studiengaenge" to STAMMDATEN.copy(studiengaenge = studiengangIds("AKI-B")),
        "no Studiengaenge" to STAMMDATEN.copy(studiengaenge = emptySet()),
    )

class DecideTest {
    private val command = PruefungsblockAnlegen(STAMMDATEN)

    private val new = replay(ANGELEGT)
    private val withBewertung = replay(ANGELEGT, EINGETRAGEN)
    private val abgeschlossen = replay(ANGELEGT, EINGETRAGEN, PruefungsblockAbgeschlossen(1))
    private val afterDeletion = replay(ANGELEGT, EINGETRAGEN, GELOESCHT)

    @Test
    fun `a new Pruefungsblock has no Bewertungen`() {
        val outcome = decide(null, command)

        val event = PruefungsblockAngelegt(STAMMDATEN)
        assertThat(outcome).isEqualTo(ActionOutcome.Accepted(listOf(event)))
        assertThat(evolve(null, event, EventNummer(1)).zustand)
            .isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
    }

    @Test
    fun `an existing Pruefungsblock cannot be created again`() {
        val existing = PruefungsblockBewertungen(STAMMDATEN, letzteEventNummer = EventNummer(1))

        assertThat(decide(existing, command))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_EXISTS))
    }

    @Test
    fun `a removed Pruefungsblock cannot be created again`() {
        val removed =
            PruefungsblockBewertungen(
                STAMMDATEN,
                letzteEventNummer = EventNummer(2),
                entfernt = true,
            )

        assertThat(decide(removed, command))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_EXISTS))
    }

    @Test
    fun `the Zustand follows from Bewertungen and Abschluss`() {
        val bewertungen =
            mapOf(
                matrikelnummer("1") to GueltigeBewertung(Bewertung.KRANK, EventNummer(2)),
            )
        val pruefungsblock =
            PruefungsblockBewertungen(
                STAMMDATEN,
                EventNummer(2),
                bewertungen,
                hatteBewertungen = true,
            )

        assertThat(pruefungsblock.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
        assertThat(pruefungsblock.copy(abgeschlossen = true).zustand)
            .isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        // After the last one has been deleted.
        assertThat(pruefungsblock.copy(bewertungen = emptyMap()).zustand)
            .isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
    }

    @Test
    fun `the text of a command for logs contains no names`() {
        assertThat("$command").isEqualTo("PruefungsblockAnlegen")
    }

    // ---------- Changing ----------

    @Test
    fun `a change of any single value gives one event with the old and the new Stammdaten`() {
        (LOCKED_CHANGES + FREE_CHANGES).forEach { (what, neu) ->
            assertChanges(what, new, neu)
        }
    }

    @Test
    fun `the same Stammdaten give no event`() {
        // Sets are equal in any order.
        val reordered =
            STAMMDATEN.copy(
                pruefer = STAMMDATEN.pruefer.reversed().toSet(),
                studiengaenge = STAMMDATEN.studiengaenge.reversed().toSet(),
            )

        listOf(new, withBewertung, abgeschlossen, afterDeletion).forEach { state ->
            listOf(STAMMDATEN, reordered).forEach {
                assertThat(decide(state, PruefungsblockAendern(state.letzteEventNummer, it)))
                    .isEqualTo(ActionOutcome.Accepted(emptyList<PruefungsblockEvent>()))
            }
        }
    }

    @Test
    fun `while there are Bewertungen, Datum, Beginn, Namen and Art cannot change`() {
        listOf(withBewertung, abgeschlossen).forEach { state ->
            assertThat(state.locked).isTrue()
            LOCKED_CHANGES.forEach { (what, neu) ->
                assertThat(decide(state, PruefungsblockAendern(state.letzteEventNummer, neu)))
                    .describedAs(what)
                    .isEqualTo(ActionOutcome.Rejected(CommandRejection.STAMMDATEN_LOCKED))
            }
        }
    }

    @Test
    fun `a locked value is also rejected together with a change of the Pruefer`() {
        val neu =
            STAMMDATEN.copy(datum = STAMMDATEN.datum.plusDays(1), pruefer = emptySet())

        assertThat(
            decide(withBewertung, PruefungsblockAendern(withBewertung.letzteEventNummer, neu)),
        ).isEqualTo(ActionOutcome.Rejected(CommandRejection.STAMMDATEN_LOCKED))
    }

    @Test
    fun `Pruefer and Studiengaenge change with Bewertungen and after the Abschluss`() {
        listOf(withBewertung, abgeschlossen).forEach { state ->
            FREE_CHANGES.forEach { (what, neu) -> assertChanges(what, state, neu) }
        }
    }

    @Test
    fun `after the last Bewertung has been deleted everything can change again`() {
        assertThat(afterDeletion.locked).isFalse()
        (LOCKED_CHANGES + FREE_CHANGES).forEach { (what, neu) ->
            assertChanges(what, afterDeletion, neu)
        }
    }

    // ---------- Removing ----------

    @Test
    fun `removing gives one event with the Stammdaten`() {
        val outcome = decide(new, PruefungsblockEntfernen(new.letzteEventNummer))

        val event = PruefungsblockEntfernt(STAMMDATEN)
        assertThat(new.removable).isTrue()
        assertThat(outcome).isEqualTo(ActionOutcome.Accepted(listOf(event)))
        assertThat(evolve(new, event, new.letzteEventNummer.next).entfernt).isTrue()
    }

    @Test
    fun `a Pruefungsblock that ever had Bewertungen cannot be removed`() {
        // Also after the last Bewertung has been deleted.
        listOf(withBewertung, abgeschlossen, afterDeletion).forEach { state ->
            assertThat(state.removable).isFalse()
            assertThat(decide(state, PruefungsblockEntfernen(state.letzteEventNummer)))
                .isEqualTo(ActionOutcome.Rejected(CommandRejection.HAD_BEWERTUNGEN))
        }
    }

    // ---------- Deleting all Bewertungen ----------

    @Test
    fun `deleting all Bewertungen gives one event for each valid one with its current value`() {
        val state =
            replay(
                ANGELEGT,
                EINGETRAGEN,
                BewertungEingetragen(B, Bewertung.KRANK),
                BewertungEingetragen(C, Bewertung.NOTE_2_0),
                BewertungGeaendert(B, Bewertung.KRANK, Bewertung.NOTE_5_0),
                // Was deleted before, so nothing is left to delete.
                BewertungGeloescht(C, Bewertung.NOTE_2_0),
            )

        val outcome = decide(state, AlleBewertungenLoeschen(state.letzteEventNummer))

        val events = listOf(GELOESCHT, BewertungGeloescht(B, Bewertung.NOTE_5_0))
        assertThat(outcome).isEqualTo(ActionOutcome.Accepted(events))
        val after =
            events.fold(
                state,
            ) { before, e -> evolve(before, e, before.letzteEventNummer.next) }
        assertThat(after).isEqualTo(
            state.copy(
                letzteEventNummer = EventNummer(8),
                bewertungen = emptyMap(),
                hatteBewertungen = true,
            ),
        )
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.OHNE_BEWERTUNGEN)
        assertThat(after.locked).isFalse()
        assertThat(after.removable).isFalse()
    }

    @Test
    fun `after the Abschluss nobody can delete all Bewertungen, until it is revoked`() {
        assertThat(decide(abgeschlossen, AlleBewertungenLoeschen(abgeschlossen.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.ABGESCHLOSSEN))

        val revoked =
            evolve(
                abgeschlossen,
                PruefungsblockAbschlussAufgehoben,
                abgeschlossen.letzteEventNummer.next,
            )
        assertThat(decide(revoked, AlleBewertungenLoeschen(revoked.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Accepted(listOf(GELOESCHT)))
    }

    @Test
    fun `without a valid Bewertung there is nothing to delete`() {
        listOf(new, afterDeletion).forEach { state ->
            assertThat(decide(state, AlleBewertungenLoeschen(state.letzteEventNummer)))
                .isEqualTo(ActionOutcome.Rejected(CommandRejection.NO_BEWERTUNGEN))
        }
    }

    // ---------- Abschluss ----------

    @Test
    fun `the Abschluss gives one event with the number of valid Bewertungen`() {
        val several =
            replay(
                ANGELEGT,
                EINGETRAGEN,
                BewertungEingetragen(B, Bewertung.KRANK),
                BewertungEingetragen(C, Bewertung.NOTE_2_0),
                BewertungGeaendert(B, Bewertung.KRANK, Bewertung.NOTE_5_0),
                // Does not count any more.
                BewertungGeloescht(C, Bewertung.NOTE_2_0),
            )

        listOf(withBewertung to 1, several to 2).forEach { (state, anzahl) ->
            val event = PruefungsblockAbgeschlossen(anzahl)
            assertThat(decide(state, PruefungsblockAbschliessen(state.letzteEventNummer)))
                .isEqualTo(ActionOutcome.Accepted(listOf(event)))
            val after = evolve(state, event, state.letzteEventNummer.next)
            assertThat(after)
                .isEqualTo(
                    state.copy(
                        letzteEventNummer = state.letzteEventNummer.next,
                        abgeschlossen = true,
                    ),
                )
            assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.ABGESCHLOSSEN)
        }
    }

    @Test
    fun `without a valid Bewertung there is no Abschluss`() {
        listOf(new, afterDeletion).forEach { state ->
            assertThat(decide(state, PruefungsblockAbschliessen(state.letzteEventNummer)))
                .isEqualTo(ActionOutcome.Rejected(CommandRejection.NO_BEWERTUNGEN))
        }
    }

    @Test
    fun `there is no second Abschluss, until the first one is revoked`() {
        assertThat(
            decide(abgeschlossen, PruefungsblockAbschliessen(abgeschlossen.letzteEventNummer)),
        ).isEqualTo(ActionOutcome.Rejected(CommandRejection.ABGESCHLOSSEN))

        val corrected =
            replay(
                ANGELEGT,
                EINGETRAGEN,
                PruefungsblockAbgeschlossen(1),
                PruefungsblockAbschlussAufgehoben,
                BewertungEingetragen(B, Bewertung.KRANK),
            )
        assertThat(decide(corrected, PruefungsblockAbschliessen(corrected.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Accepted(listOf(PruefungsblockAbgeschlossen(2))))
    }

    @Test
    fun `a change of the Stammdaten alone makes the seen state of an Abschluss outdated`() {
        val neu = FREE_CHANGES.getValue("other Pruefer")
        val changed = PruefungsblockStammdatenGeaendert(STAMMDATEN, neu)
        val state = evolve(withBewertung, changed, withBewertung.letzteEventNummer.next)

        assertThat(decide(state, PruefungsblockAbschliessen(withBewertung.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.VERSION_OUTDATED))
        assertThat(decide(state, PruefungsblockAbschliessen(state.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Accepted(listOf(PruefungsblockAbgeschlossen(1))))
    }

    @Test
    fun `revoking the Abschluss gives one event, and the Bewertungen stay`() {
        val state =
            replay(
                ANGELEGT,
                EINGETRAGEN,
                BewertungEingetragen(B, Bewertung.KRANK),
                PruefungsblockAbgeschlossen(2),
                // Corrected after the Abschluss.
                BewertungGeaendert(B, Bewertung.KRANK, Bewertung.NOTE_5_0),
            )

        val outcome = decide(state, AbschlussAufheben(state.letzteEventNummer))

        assertThat(outcome)
            .isEqualTo(ActionOutcome.Accepted(listOf(PruefungsblockAbschlussAufgehoben)))
        val after = evolve(state, PruefungsblockAbschlussAufgehoben, state.letzteEventNummer.next)
        assertThat(after)
            .isEqualTo(
                state.copy(letzteEventNummer = state.letzteEventNummer.next, abgeschlossen = false),
            )
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
        // The same Bewertungen can be closed again without an upload.
        assertThat(decide(after, PruefungsblockAbschliessen(after.letzteEventNummer)))
            .isEqualTo(ActionOutcome.Accepted(listOf(PruefungsblockAbgeschlossen(2))))
    }

    @Test
    fun `without an Abschluss there is nothing to revoke`() {
        val revoked = replay(abgeschlossen, PruefungsblockAbschlussAufgehoben)
        val afterLastDeletion =
            replay(abgeschlossen, GELOESCHT, PruefungsblockAbschlussAufgehoben)

        listOf(new, withBewertung, afterDeletion, revoked, afterLastDeletion).forEach { state ->
            assertThat(decide(state, AbschlussAufheben(state.letzteEventNummer)))
                .isEqualTo(ActionOutcome.Rejected(CommandRejection.NOT_ABGESCHLOSSEN))
        }
    }

    // ---------- The state that the Benutzer has seen (ADR 7) ----------

    @Test
    fun `an older and a newer version are rejected before all other rules`() {
        val outdated = ActionOutcome.Rejected(CommandRejection.VERSION_OUTDATED)
        val locked = LOCKED_CHANGES.getValue("Datum")
        val free = FREE_CHANGES.getValue("no Pruefer")

        listOf(new, withBewertung, abgeschlossen, afterDeletion).forEach { state ->
            // There is no older version than the first one.
            val older = (state.letzteEventNummer.value - 1).takeIf { it > 0 }?.let(::EventNummer)
            listOfNotNull(older, state.letzteEventNummer.next).forEach { version ->
                listOf(STAMMDATEN, locked, free).forEach {
                    assertThat(decide(state, PruefungsblockAendern(version, it)))
                        .isEqualTo(outdated)
                }
                assertThat(decide(state, PruefungsblockEntfernen(version))).isEqualTo(outdated)
                assertThat(decide(state, AlleBewertungenLoeschen(version))).isEqualTo(outdated)
                assertThat(decide(state, PruefungsblockAbschliessen(version))).isEqualTo(outdated)
                assertThat(decide(state, AbschlussAufheben(version))).isEqualTo(outdated)
                listOf(A, B).forEach {
                    assertThat(decide(state, BewertungHinzufuegen(version, it, Bewertung.KRANK)))
                        .isEqualTo(outdated)
                }
            }
        }
    }

    @Test
    fun `a missing and a removed Pruefungsblock reject every command, whatever the version`() {
        val missing = ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING)
        val removed = replay(ANGELEGT, PruefungsblockEntfernt(STAMMDATEN))

        listOf(null, removed).forEach { state ->
            listOf(EventNummer(1), EventNummer(2), EventNummer(3)).forEach { version ->
                val neu = FREE_CHANGES.getValue("no Pruefer")
                assertThat(decide(state, PruefungsblockAendern(version, neu))).isEqualTo(missing)
                assertThat(decide(state, PruefungsblockAendern(version, STAMMDATEN)))
                    .isEqualTo(missing)
                assertThat(decide(state, PruefungsblockEntfernen(version))).isEqualTo(missing)
                assertThat(decide(state, AlleBewertungenLoeschen(version))).isEqualTo(missing)
                assertThat(decide(state, PruefungsblockAbschliessen(version))).isEqualTo(missing)
                assertThat(decide(state, AbschlussAufheben(version))).isEqualTo(missing)
                assertThat(decide(state, BewertungHinzufuegen(version, A, Bewertung.KRANK)))
                    .isEqualTo(missing)
                assertThat(decide(state, BewertungAendern(A, version, Bewertung.KRANK)))
                    .isEqualTo(missing)
                assertThat(decide(state, BewertungLoeschen(A, version, endsAbschluss = true)))
                    .isEqualTo(missing)
            }
        }
    }

    @Test
    fun `the texts of the commands with a version contain no data`() {
        assertThat("${PruefungsblockAendern(EventNummer(1), STAMMDATEN)}")
            .isEqualTo("PruefungsblockAendern")
        assertThat(
            "${PruefungsblockEntfernen(EventNummer(1))}",
        ).isEqualTo("PruefungsblockEntfernen")
        assertThat(
            "${AlleBewertungenLoeschen(EventNummer(1))}",
        ).isEqualTo("AlleBewertungenLoeschen")
        assertThat("${PruefungsblockAbschliessen(EventNummer(1))}")
            .isEqualTo("PruefungsblockAbschliessen")
        assertThat("${AbschlussAufheben(EventNummer(1))}").isEqualTo("AbschlussAufheben")
    }

    /** The command is accepted, and its event leads to the new Stammdaten. */
    private fun assertChanges(
        what: String,
        state: PruefungsblockBewertungen,
        neu: PruefungsblockStammdaten,
    ) {
        val event = PruefungsblockStammdatenGeaendert(state.stammdaten, neu)
        assertThat(decide(state, PruefungsblockAendern(state.letzteEventNummer, neu)))
            .describedAs(what)
            .isEqualTo(ActionOutcome.Accepted(listOf(event)))
        val after = evolve(state, event, state.letzteEventNummer.next)
        assertThat(after).describedAs(what).isEqualTo(
            state.copy(stammdaten = neu, letzteEventNummer = state.letzteEventNummer.next),
        )
    }

    private fun replay(
        state: PruefungsblockBewertungen,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockBewertungen =
        events.fold(state) { before, event -> evolve(before, event, before.letzteEventNummer.next) }

    private fun replay(vararg events: PruefungsblockEvent): PruefungsblockBewertungen =
        events
            .foldIndexed(null as PruefungsblockBewertungen?) { i, state, event ->
                evolve(state, event, EventNummer(i + 1))
            }!!
}
