package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.OTHER_STAMMDATEN
import sigma.STAMMDATEN
import sigma.domain.Bewertung.BESTANDEN
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_0
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.domain.Bewertung.NOTE_5_0
import sigma.domain.CommandRejection.ABGESCHLOSSEN
import sigma.domain.CommandRejection.BEWERTUNG_OTHER_ART
import sigma.domain.CommandRejection.DELETION_NOT_CONFIRMED
import sigma.domain.CommandRejection.MATRIKELNUMMER_TWICE
import sigma.domain.CommandRejection.NAME_NOT_CONFIRMED
import sigma.domain.CommandRejection.NO_BEWERTUNGEN
import sigma.domain.CommandRejection.PRUEFUNGSBLOCK_MISSING
import sigma.domain.CommandRejection.VERSION_OUTDATED
import sigma.matrikelnummer

private val A = matrikelnummer("1111")
private val B = matrikelnummer("2222")
private val C = matrikelnummer("3333")
private val D = matrikelnummer("4444")
private val E = matrikelnummer("5555")
private val ANGELEGT = PruefungsblockAngelegt(STAMMDATEN)
private val ANNA = PersonName("Anna", "Müller")
private val HANNA = PersonName("Hanna", "Müller")

/** The rules for an upload of Bewertungen (user story U9). */
class BewertungenHochladenTest {
    private val new = replay(ANGELEGT)
    private val withBewertungen =
        replay(
            ANGELEGT,
            BewertungEingetragen(A, NOTE_1_0),
            BewertungEingetragen(B, NOTE_1_3),
            BewertungEingetragen(C, NOTE_2_0),
            BewertungEingetragen(D, KRANK),
        )

    // ---------- Events ----------

    @Test
    fun `one upload enters, changes, keeps, confirms and deletes in a fixed order`() {
        // Not in the order of the state: C and A are dropped.
        val upload =
            upload(
                withBewertungen,
                eintrag(E, NOTE_5_0, HANNA),
                eintrag(D, NOTE_1_0, HANNA),
                eintrag(B, NOTE_1_3),
                namen = mapOf(E to ANNA, D to ANNA),
                wegfall = true,
            )

        val events =
            listOf(
                BewertungEingetragen(E, NOTE_5_0),
                AbweichenderNameBestaetigt(E, "Hanna", "Müller"),
                BewertungGeaendert(D, KRANK, NOTE_1_0),
                AbweichenderNameBestaetigt(D, "Hanna", "Müller"),
                BewertungGeloescht(A, NOTE_1_0),
                BewertungGeloescht(C, NOTE_2_0),
            )
        assertThat(decide(withBewertungen, upload)).isEqualTo(ActionOutcome.Accepted(events))
        val after = after(withBewertungen, events)
        assertThat(after.bewertungen).isEqualTo(
            mapOf(
                B to GueltigeBewertung(NOTE_1_3, EventNummer(3)),
                E to GueltigeBewertung(NOTE_5_0, EventNummer(6)),
                D to GueltigeBewertung(NOTE_1_0, EventNummer(8)),
            ),
        )
        assertThat(after.letzteEventNummer).isEqualTo(EventNummer(11))
        assertThat(after.zustand).isEqualTo(ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN)
    }

    @Test
    fun `each kind of entry alone gives its event`() {
        val one = replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_0))
        val two =
            replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_0), BewertungEingetragen(B, KRANK))

        assertEvents(new, upload(new, eintrag(A, NOTE_1_0)), BewertungEingetragen(A, NOTE_1_0))
        assertEvents(
            one,
            upload(one, eintrag(A, KRANK)),
            BewertungGeaendert(A, NOTE_1_0, KRANK),
        )
        assertEvents(one, upload(one, eintrag(A, NOTE_1_0)))
        assertEvents(
            two,
            upload(two, eintrag(A, NOTE_1_0), wegfall = true),
            BewertungGeloescht(B, KRANK),
        )
    }

    @Test
    fun `the same file again gives no event`() {
        val eintraege = arrayOf(eintrag(B, NOTE_5_0), eintrag(A, KRANK))
        val outcome = decide(new, upload(new, *eintraege)) as ActionOutcome.Accepted
        val after = after(new, outcome.value)

        assertThat(outcome.value).hasSize(2)
        assertEvents(after, upload(after, *eintraege))
        // The order of the file does not matter.
        assertEvents(after, upload(after, *eintraege.reversedArray()))
    }

    @Test
    fun `a deleted Bewertung is entered again`() {
        val deleted =
            replay(
                ANGELEGT,
                BewertungEingetragen(A, NOTE_1_0),
                BewertungGeloescht(A, NOTE_1_0),
            )

        assertEvents(
            deleted,
            upload(deleted, eintrag(A, NOTE_1_0)),
            BewertungEingetragen(A, NOTE_1_0),
        )
    }

    // ---------- Abweichende Namen ----------

    @Test
    fun `an abweichender Name must be confirmed for the name of the Benutzerverzeichnis`() {
        val eintrag = eintrag(A, NOTE_1_0, HANNA)
        val unconfirmed =
            listOf(
                emptyMap(),
                // Somebody else.
                mapOf(B to ANNA),
                // The Benutzerverzeichnis had another name when the Benutzer confirmed it. Also if
                // the two only differ in their notation.
                mapOf(A to PersonName("Anna", "Schmidt")),
                mapOf(A to PersonName("Anna", "Mueller")),
                // The name of the file is not what was confirmed.
                mapOf(A to HANNA),
            )

        unconfirmed.forEach {
            assertRejected(NAME_NOT_CONFIRMED, new, upload(new, eintrag, namen = it))
        }
        assertEvents(
            new,
            upload(new, eintrag, namen = mapOf(A to ANNA)),
            BewertungEingetragen(A, NOTE_1_0),
            AbweichenderNameBestaetigt(A, "Hanna", "Müller"),
        )
    }

    @Test
    fun `every abweichender Name needs its confirmation`() {
        val eintraege = arrayOf(eintrag(A, NOTE_1_0, HANNA), eintrag(B, NOTE_1_0, HANNA))

        assertRejected(NAME_NOT_CONFIRMED, new, upload(new, *eintraege, namen = mapOf(A to ANNA)))
        assertRejected(NAME_NOT_CONFIRMED, new, upload(new, *eintraege, namen = mapOf(B to ANNA)))
    }

    @Test
    fun `confirming only a name leaves the Bewertung as it is, and every upload does it again`() {
        val one = replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_0))
        val confirmed = AbweichenderNameBestaetigt(A, "Hanna", "Müller")
        val eintrag = eintrag(A, NOTE_1_0, HANNA)

        assertRejected(NAME_NOT_CONFIRMED, one, upload(one, eintrag))
        assertEvents(one, upload(one, eintrag, namen = mapOf(A to ANNA)), confirmed)

        val after = after(one, listOf(confirmed))
        assertThat(after.bewertungen).isEqualTo(one.bewertungen)
        assertThat(after.bewertungen.getValue(A).letzteEventNummer).isEqualTo(EventNummer(2))
        assertRejected(NAME_NOT_CONFIRMED, after, upload(after, eintrag))
        assertEvents(after, upload(after, eintrag, namen = mapOf(A to ANNA)), confirmed)
    }

    @Test
    fun `a confirmation for a name that fits has no effect`() {
        val eintrag = eintrag(A, NOTE_1_0, PersonName("A.", "Mueller"))

        listOf(emptyMap(), mapOf(A to ANNA), mapOf(A to HANNA)).forEach {
            assertEvents(
                new,
                upload(new, eintrag, namen = it),
                BewertungEingetragen(A, NOTE_1_0),
            )
        }
    }

    // ---------- Wegfallende Bewertungen ----------

    @Test
    fun `wegfallende Bewertungen must be confirmed`() {
        val eintraege = arrayOf(eintrag(A, NOTE_1_0), eintrag(B, NOTE_1_3), eintrag(C, NOTE_2_0))

        assertRejected(
            DELETION_NOT_CONFIRMED,
            withBewertungen,
            upload(withBewertungen, *eintraege),
        )
        assertEvents(
            withBewertungen,
            upload(withBewertungen, *eintraege, wegfall = true),
            BewertungGeloescht(D, KRANK),
        )
        // Without a dropped one, the confirmation has no effect.
        assertEvents(
            new,
            upload(new, *eintraege.take(1).toTypedArray(), wegfall = true),
            BewertungEingetragen(A, NOTE_1_0),
        )
    }

    @Test
    fun `neither confirmation replaces the other one`() {
        val one = replay(ANGELEGT, BewertungEingetragen(A, NOTE_1_0))
        val eintrag = eintrag(B, NOTE_1_0, HANNA)
        val namen = mapOf(B to ANNA)

        assertRejected(NAME_NOT_CONFIRMED, one, upload(one, eintrag))
        assertRejected(NAME_NOT_CONFIRMED, one, upload(one, eintrag, wegfall = true))
        assertRejected(DELETION_NOT_CONFIRMED, one, upload(one, eintrag, namen = namen))
        assertEvents(
            one,
            upload(one, eintrag, namen = namen, wegfall = true),
            BewertungEingetragen(B, NOTE_1_0),
            AbweichenderNameBestaetigt(B, "Hanna", "Müller"),
            BewertungGeloescht(A, NOTE_1_0),
        )
    }

    // ---------- Entries that no file can have ----------

    @Test
    fun `an upload without entries is rejected and does not delete everything`() {
        listOf(new, withBewertungen).forEach {
            assertRejected(NO_BEWERTUNGEN, it, upload(it, wegfall = true))
        }
    }

    @Test
    fun `a duplicate Matrikelnummer is rejected, also with the same Bewertung`() {
        listOf(NOTE_1_0, KRANK).forEach { second ->
            listOf(new, withBewertungen).forEach {
                val upload =
                    upload(
                        it,
                        eintrag(A, NOTE_1_0),
                        eintrag(B, NOTE_1_0),
                        eintrag(A, second),
                        wegfall = true,
                    )
                assertRejected(MATRIKELNUMMER_TWICE, it, upload)
            }
        }
    }

    @Test
    fun `a Bewertung of the other Art is rejected`() {
        val unbenotet = replay(PruefungsblockAngelegt(OTHER_STAMMDATEN))

        assertRejected(
            BEWERTUNG_OTHER_ART,
            new,
            upload(new, eintrag(A, NOTE_1_0), eintrag(B, BESTANDEN)),
        )
        assertRejected(BEWERTUNG_OTHER_ART, unbenotet, upload(unbenotet, eintrag(A, NOTE_1_0)))
        assertEvents(
            unbenotet,
            upload(unbenotet, eintrag(A, BESTANDEN), eintrag(B, KRANK)),
            BewertungEingetragen(A, BESTANDEN),
            BewertungEingetragen(B, KRANK),
        )
    }

    // ---------- The state of the Pruefungsblock ----------

    @Test
    fun `a missing and a removed Pruefungsblock reject an upload, whatever the version`() {
        val removed = replay(ANGELEGT, PruefungsblockEntfernt(STAMMDATEN))

        listOf(null, removed).forEach { state ->
            listOf(1, 2, 3).forEach {
                assertRejected(
                    PRUEFUNGSBLOCK_MISSING,
                    state,
                    upload(EventNummer(it), eintrag(A, NOTE_1_0)),
                )
            }
        }
    }

    @Test
    fun `an older and a newer version are rejected before all other rules`() {
        val abgeschlossen = after(withBewertungen, listOf(PruefungsblockAbgeschlossen(4)))

        listOf(withBewertungen, abgeschlossen).forEach { state ->
            listOf(
                state.letzteEventNummer.value - 1,
                state.letzteEventNummer.value + 1,
            ).map(::EventNummer).forEach {
                assertRejected(VERSION_OUTDATED, state, upload(it, eintrag(A, NOTE_1_0)))
                assertRejected(VERSION_OUTDATED, state, upload(it, eintrag(E, BESTANDEN, HANNA)))
                assertRejected(VERSION_OUTDATED, state, upload(it))
            }
        }
    }

    @Test
    fun `after the Abschluss an upload is rejected, until the Abschluss is revoked`() {
        val abgeschlossen = after(withBewertungen, listOf(PruefungsblockAbgeschlossen(4)))
        val revoked = after(abgeschlossen, listOf(PruefungsblockAbschlussAufgehoben))
        val eintraege =
            arrayOf(
                eintrag(A, NOTE_5_0),
                eintrag(B, NOTE_1_3),
                eintrag(C, NOTE_2_0),
                eintrag(D, KRANK),
            )

        assertRejected(ABGESCHLOSSEN, abgeschlossen, upload(abgeschlossen, *eintraege))
        // Also if nothing would change, and before the rules for the entries.
        assertRejected(
            ABGESCHLOSSEN,
            abgeschlossen,
            upload(abgeschlossen, eintrag(A, NOTE_1_0), *eintraege.drop(1).toTypedArray()),
        )
        assertRejected(ABGESCHLOSSEN, abgeschlossen, upload(abgeschlossen))
        assertEvents(
            revoked,
            upload(revoked, *eintraege),
            BewertungGeaendert(A, NOTE_1_0, NOTE_5_0),
        )
    }

    // ---------- Logs ----------

    @Test
    fun `the texts for logs contain no Bewertung, no name and no Matrikelnummer`() {
        val eintrag = eintrag(A, NOTE_1_0, HANNA)
        val upload = upload(new, eintrag, namen = mapOf(A to ANNA))
        val change = compare(withBewertungen.bewertungen, listOf(eintrag(A, NOTE_5_0))).changes

        assertThat("$upload").isEqualTo("BewertungenHochladen")
        assertThat("$eintrag").isEqualTo("HochgeladeneBewertung")
        assertThat("$change").isEqualTo("[Changed]")
    }

    // ---------- Helpers ----------

    /** The Benutzerverzeichnis knows everybody as Anna Müller. */
    private fun eintrag(
        matrikelnummer: Matrikelnummer,
        bewertung: Bewertung,
        nameInDatei: PersonName = ANNA,
    ) = HochgeladeneBewertung(matrikelnummer, bewertung, nameInDatei, nameImVerzeichnis = ANNA)

    private fun upload(
        state: PruefungsblockBewertungen,
        vararg eintraege: HochgeladeneBewertung,
        namen: Map<Matrikelnummer, PersonName> = emptyMap(),
        wegfall: Boolean = false,
    ) = BewertungenHochladen(state.letzteEventNummer, eintraege.toList(), namen, wegfall)

    private fun upload(
        version: EventNummer,
        vararg eintraege: HochgeladeneBewertung,
    ) = BewertungenHochladen(version, eintraege.toList(), emptyMap(), wegfallBestaetigt = false)

    /** The command is accepted with exactly these events, and they fit the state. */
    private fun assertEvents(
        state: PruefungsblockBewertungen,
        command: PruefungsblockCommand,
        vararg events: PruefungsblockEvent,
    ) {
        assertThat(decide(state, command)).isEqualTo(ActionOutcome.Accepted(events.toList()))
        after(state, events.toList())
    }

    private fun assertRejected(
        reason: CommandRejection,
        state: PruefungsblockBewertungen?,
        command: PruefungsblockCommand,
    ) {
        assertThat(decide(state, command)).isEqualTo(ActionOutcome.Rejected(reason))
    }

    private fun after(
        state: PruefungsblockBewertungen,
        events: List<PruefungsblockEvent>,
    ): PruefungsblockBewertungen =
        events.fold(
            state,
        ) { current, event -> evolve(current, event, current.letzteEventNummer.next) }

    private fun replay(vararg events: PruefungsblockEvent): PruefungsblockBewertungen =
        events
            .foldIndexed(null as PruefungsblockBewertungen?) { i, state, event ->
                evolve(state, event, EventNummer(i + 1))
            }!!
}
