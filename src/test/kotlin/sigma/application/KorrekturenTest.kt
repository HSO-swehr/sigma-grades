package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.application.KorrekturError.BEGRUENDUNG_INVISIBLE_CHARACTERS
import sigma.application.KorrekturError.BEGRUENDUNG_MISSING
import sigma.application.KorrekturError.BEGRUENDUNG_TOO_LONG
import sigma.application.KorrekturError.BEWERTUNG_EXISTS
import sigma.application.KorrekturError.BEWERTUNG_MISSING
import sigma.application.KorrekturError.BEWERTUNG_OTHER_ART
import sigma.application.KorrekturError.BEWERTUNG_UNCHANGED
import sigma.application.KorrekturError.MATRIKELNUMMER_INVALID
import sigma.application.KorrekturError.MATRIKELNUMMER_UNKNOWN
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.CommandRejection
import sigma.domain.EventNummer
import sigma.domain.GueltigeBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.pruefungsblockId
import java.time.Clock

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val PRUEFER =
    AngemeldeterBenutzer(kennung("tfischer"), "Thomas", "Fischer", BenutzerRolle.Pruefer)
private val OTHER_PRUEFER =
    AngemeldeterBenutzer(kennung("sfischer"), "Sabine", "Fischer", BenutzerRolle.Pruefer)
private val STUDENT =
    AngemeldeterBenutzer(
        kennung("amueller"),
        "Anna",
        "Müller",
        BenutzerRolle.Student(matrikelnummer("100001"), null),
    )
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val ID = pruefungsblockId(1)
private val KLAUSUR = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
private val OTHER_PRUEFER_SET = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))

private val MUELLER = matrikelnummer("100001")
private val LEFEVRE = matrikelnummer("100002")

/** Has no Bewertung. */
private val WEBER = matrikelnummer("100004")
private val UNKNOWN = matrikelnummer("888888")

/** The events that have set the two Bewertungen, see [KorrekturenTest.restore]. */
private val MUELLER_NUMMER = EventNummer(2)
private val LEFEVRE_NUMMER = EventNummer(3)
private val VERSION = EventNummer(4)
private const val WHY = "Punkte falsch addiert"

/** Single Bewertungen after the Abschluss (user story U15), without the server. */
class KorrekturenTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val interfering = InterferingRepository(repository)
    private val korrekturen =
        Korrekturen(interfering, JooqBenutzerDirectory(database.asApplication()))

    /** Two Bewertungen, abgeschlossen. */
    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        store(
            ID,
            PruefungsblockAngelegt(KLAUSUR),
            BewertungEingetragen(MUELLER, Bewertung.NOTE_1_3),
            BewertungEingetragen(LEFEVRE, Bewertung.KRANK),
            PruefungsblockAbgeschlossen(2),
        )
    }

    // ---------- Looking up ----------

    @Test
    fun `the Pruefungsamt finds a Bewertung by the number of its last event`() {
        val ansicht = korrekturen.find(PRUEFUNGSAMT, ID, LEFEVRE_NUMMER)!!

        assertThat(ansicht.target.id).isEqualTo(ID)
        assertThat(ansicht.target.version).isEqualTo(VERSION)
        assertThat(ansicht.target.stammdaten).isEqualTo(KLAUSUR)
        assertThat(ansicht.target.abgeschlossen).isTrue()
        val bewertung = ansicht.bewertung!!
        assertThat(bewertung.matrikelnummer).isEqualTo(LEFEVRE)
        assertThat(bewertung.name).isEqualTo(PersonName("René", "Lefèvre"))
        assertThat(bewertung.bewertung).isEqualTo(Bewertung.KRANK)
        assertThat(bewertung.letzteEventNummer).isEqualTo(LEFEVRE_NUMMER)
        assertThat(bewertung.isLast).isFalse()

        store(ID, BewertungGeloescht(MUELLER, Bewertung.NOTE_1_3))
        assertThat(korrekturen.find(PRUEFUNGSAMT, ID, LEFEVRE_NUMMER)!!.bewertung!!.isLast).isTrue()
    }

    @Test
    fun `other numbers lead to no Bewertung`() {
        store(
            ID,
            BewertungGeaendert(MUELLER, Bewertung.NOTE_1_3, Bewertung.NOTE_1_7),
            BewertungGeloescht(LEFEVRE, Bewertung.KRANK),
        )

        // Creation, both old values, Abschluss, deletion, and an event that does not exist.
        listOf(1, 2, 3, 4, 6, 99).forEach {
            val ansicht = korrekturen.find(PRUEFUNGSAMT, ID, EventNummer(it))!!
            assertThat(ansicht.bewertung).describedAs("$it").isNull()
            assertThat(ansicht.target.abgeschlossen).isTrue()
        }
        assertThat(korrekturen.find(PRUEFUNGSAMT, ID, EventNummer(5))!!.bewertung!!.matrikelnummer)
            .isEqualTo(MUELLER)
    }

    @Test
    fun `nobody but the Pruefungsamt finds or corrects anything`() {
        listOf(STUDENT, PRUEFER, OTHER_PRUEFER).forEach { assertNotFound(it, ID) }

        // They do not even get as far as the lock.
        assertThat(interfering.outcomes).isEmpty()
        assertUnchanged()
    }

    @Test
    fun `an unknown and a removed Pruefungsblock look like a missing permission`() {
        val removed = pruefungsblockId(2)
        store(removed, PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR))

        listOf(removed, pruefungsblockId(99)).forEach { assertNotFound(PRUEFUNGSAMT, it) }
    }

    // ---------- Adding ----------

    @Test
    fun `the check names the student and saves nothing, and adding stores the checked input`() {
        val input = AdditionInput(" 100004 ", Bewertung.NOTE_2_0, "Klausur\r\n lag  in Raum 2 ")

        val check = korrekturen.checkAddition(PRUEFUNGSAMT, ID, input)

        assertThat(check!!.target.version).isEqualTo(VERSION)
        val neu = (check as AdditionCheck.Accepted).neu
        assertThat(neu.matrikelnummer).isEqualTo(WEBER)
        assertThat(neu.name).isEqualTo(PersonName("Maria Luisa", "Weber"))
        assertThat(neu.bewertung).isEqualTo(Bewertung.NOTE_2_0)
        assertThat(neu.begruendung).isEqualTo("Klausur lag in Raum 2")
        assertUnchanged()

        assertThat(korrekturen.add(PRUEFUNGSAMT, ID, VERSION, input))
            .isEqualTo(AdditionResult.Added)

        val after = repository.find(ID)!!
        assertThat(after.bewertungen[WEBER])
            .isEqualTo(GueltigeBewertung(Bewertung.NOTE_2_0, EventNummer(5)))
        assertThat(after.abgeschlossen).isTrue()
        assertThat(begruendungen()).containsExactly("Klausur lag in Raum 2")
    }

    @Test
    fun `all errors of an input for adding are found at once`() {
        fun errors(
            matrikelnummer: String,
            bewertung: Bewertung?,
            begruendung: String,
        ): Set<KorrekturError> {
            val input = AdditionInput(matrikelnummer, bewertung, begruendung)
            val check = korrekturen.checkAddition(PRUEFUNGSAMT, ID, input)
            val added = korrekturen.add(PRUEFUNGSAMT, ID, VERSION, input)
            // Saving finds the same errors as the check before it.
            val again = (added as AdditionResult.NotAdded).check as AdditionCheck.Rejected
            assertThat(added.outdated).isFalse()
            assertThat(again.errors).isEqualTo((check as AdditionCheck.Rejected).errors)
            return check.errors
        }

        assertThat(errors("", null, " \r\n "))
            .containsExactlyInAnyOrder(
                MATRIKELNUMMER_INVALID,
                BEWERTUNG_MISSING,
                BEGRUENDUNG_MISSING,
            )
        assertThat(errors("888888", Bewertung.BESTANDEN, "x\u0000"))
            .containsExactlyInAnyOrder(
                MATRIKELNUMMER_UNKNOWN,
                BEWERTUNG_OTHER_ART,
                BEGRUENDUNG_INVISIBLE_CHARACTERS,
            )
        assertThat(errors("100001", Bewertung.NOTE_1_3, "x".repeat(501)))
            .containsExactlyInAnyOrder(BEWERTUNG_EXISTS, BEGRUENDUNG_TOO_LONG)
        listOf("abc", "0100004", "100004.5", "100 004", "-100004", "1".repeat(16)).forEach {
            assertThat(errors(it, Bewertung.NOTE_1_0, WHY)).containsExactly(MATRIKELNUMMER_INVALID)
        }
        assertThat(errors("1".repeat(15), Bewertung.NOTE_1_0, WHY))
            .containsExactly(MATRIKELNUMMER_UNKNOWN)
        assertUnchanged()
        assertThat(interfering.outcomes).isEmpty()
    }

    @Test
    fun `an existing Bewertung is named, so that somebody can change it instead`() {
        val input = AdditionInput("100002", Bewertung.NOTE_1_0, WHY)

        val check = korrekturen.checkAddition(PRUEFUNGSAMT, ID, input) as AdditionCheck.Rejected

        assertThat(check.existing).isEqualTo(GueltigeBewertung(Bewertung.KRANK, LEFEVRE_NUMMER))
        // Also if the student is not known any more.
        execute(database.asMigration(), "DELETE FROM benutzer WHERE kennung = 'rlefevre'")
        val again = korrekturen.checkAddition(PRUEFUNGSAMT, ID, input) as AdditionCheck.Rejected
        assertThat(again.errors).containsExactly(BEWERTUNG_EXISTS)
        assertThat(again.existing).isEqualTo(check.existing)
    }

    @Test
    fun `adding needs the current version`() {
        listOf(null, EventNummer(3), EventNummer(5)).forEach {
            val result = add(version = it) as AdditionResult.NotAdded
            assertThat(result.outdated).isTrue()
            assertThat(result.check).isInstanceOf(AdditionCheck.Accepted::class.java)
            assertThat(result.check.target.version).isEqualTo(VERSION)
        }
        assertUnchanged()
        assertThat(interfering.outcomes).isEmpty()
    }

    // ---------- Changing and deleting ----------

    @Test
    fun `changing and deleting store the Begruendung as one line`() {
        val lines = " Punkte\r\n\tfalsch  addiert "

        assertThat(change(neu = Bewertung.NOTE_1_0, begruendung = lines))
            .isEqualTo(KorrekturResult.Saved(abschlussAufgehoben = false))
        assertThat(delete(LEFEVRE, LEFEVRE_NUMMER, begruendung = lines))
            .isEqualTo(KorrekturResult.Saved(abschlussAufgehoben = false))
        assertThat(delete(MUELLER, EventNummer(5), endsAbschluss = true, begruendung = lines))
            .isEqualTo(KorrekturResult.Saved(abschlussAufgehoben = true))

        val after = repository.find(ID)!!
        assertThat(after.bewertungen).isEmpty()
        assertThat(after.abgeschlossen).isFalse()
        assertThat(begruendungen()).containsExactly(WHY, WHY, WHY, WHY)
    }

    @Test
    fun `all errors of an input for changing are found at once`() {
        fun errors(
            neu: Bewertung?,
            begruendung: String,
        ): Set<KorrekturError> {
            val result = assertRefused(change(neu, begruendung), KorrekturRefusal.INPUT)
            assertThat(result.current.bewertung!!.bewertung).isEqualTo(Bewertung.NOTE_1_3)
            return result.errors
        }

        assertThat(errors(null, "\u00A0")).containsOnly(BEWERTUNG_MISSING, BEGRUENDUNG_MISSING)
        assertThat(errors(Bewertung.NICHT_BESTANDEN, "x\u200By"))
            .containsOnly(BEWERTUNG_OTHER_ART, BEGRUENDUNG_INVISIBLE_CHARACTERS)
        assertThat(errors(Bewertung.NOTE_1_3, "x".repeat(501)))
            .containsOnly(BEWERTUNG_UNCHANGED, BEGRUENDUNG_TOO_LONG)
        assertThat(errors(Bewertung.NOTE_1_0, "")).containsOnly(BEGRUENDUNG_MISSING)
        assertUnchanged()
        assertThat(interfering.outcomes).isEmpty()
    }

    @Test
    fun `deleting needs a Begruendung as well`() {
        mapOf(
            " \t" to BEGRUENDUNG_MISSING,
            "x\u0000" to BEGRUENDUNG_INVISIBLE_CHARACTERS,
            "x".repeat(501) to BEGRUENDUNG_TOO_LONG,
        ).forEach { (begruendung, error) ->
            val result = delete(begruendung = begruendung)
            assertThat(assertRefused(result, KorrekturRefusal.INPUT).errors).containsExactly(error)
        }
        assertUnchanged()
    }

    @Test
    fun `nothing is corrected with a Begruendung that only looks empty`() {
        listOf("\u034F", "\u3164", "\uFE0F", " \u3164\r\n\u3164 ").forEach {
            val input = AdditionInput("100004", Bewertung.NOTE_2_0, it)
            val added = korrekturen.add(PRUEFUNGSAMT, ID, VERSION, input) as AdditionResult.NotAdded
            val changed = assertRefused(change(begruendung = it), KorrekturRefusal.INPUT)
            val deleted = assertRefused(delete(begruendung = it), KorrekturRefusal.INPUT)

            listOf((added.check as AdditionCheck.Rejected).errors, changed.errors, deleted.errors)
                .forEach { errors ->
                    assertThat(errors).containsExactly(BEGRUENDUNG_INVISIBLE_CHARACTERS)
                }
        }
        assertUnchanged()
        assertThat(interfering.outcomes).isEmpty()
    }

    @Test
    fun `a request for another event or another student corrects nothing`() {
        listOf(EventNummer(1), LEFEVRE_NUMMER, VERSION, EventNummer(99)).forEach {
            val changed = assertRefused(change(letzteEventNummer = it), KorrekturRefusal.OUTDATED)
            assertThat(changed.current.bewertung!!.letzteEventNummer).isEqualTo(MUELLER_NUMMER)
            assertRefused(delete(letzteEventNummer = it), KorrekturRefusal.OUTDATED)
        }
        // Nobody knows whose Bewertung to show then.
        listOf(null, WEBER, UNKNOWN).forEach {
            val changed = assertRefused(change(matrikelnummer = it), KorrekturRefusal.OUTDATED)
            assertThat(changed.current.bewertung).isNull()
            assertThat(assertRefused(delete(it), KorrekturRefusal.OUTDATED).current.bewertung)
                .isNull()
        }
        assertUnchanged()
    }

    @Test
    fun `the end of the Abschluss must have been announced, and only if it is true`() {
        val tooMuch = delete(endsAbschluss = true)
        assertRefused(tooMuch, KorrekturRefusal.OTHER_ANNOUNCEMENT)
        assertUnchanged()

        store(ID, BewertungGeloescht(LEFEVRE, Bewertung.KRANK))
        val tooLittle = delete(endsAbschluss = false)
        val current = assertRefused(tooLittle, KorrekturRefusal.OTHER_ANNOUNCEMENT).current
        assertThat(current.bewertung!!.isLast).isTrue()
        assertThat(repository.find(ID)!!.bewertungen).hasSize(1)

        assertThat(delete(endsAbschluss = true))
            .isEqualTo(KorrekturResult.Saved(abschlussAufgehoben = true))
    }

    @Test
    fun `before the Abschluss nothing can be corrected`() {
        store(ID, PruefungsblockAbschlussAufgehoben)

        assertThat(korrekturen.find(PRUEFUNGSAMT, ID)!!.abgeschlossen).isFalse()
        assertThat(korrekturen.find(PRUEFUNGSAMT, ID, MUELLER_NUMMER)!!.bewertung).isNotNull()
        val input = AdditionInput("", null, "")
        assertThat(korrekturen.checkAddition(PRUEFUNGSAMT, ID, input))
            .isInstanceOf(AdditionCheck.NotPossible::class.java)
        val added = add(version = EventNummer(5)) as AdditionResult.NotAdded
        assertThat(added.check).isInstanceOf(AdditionCheck.NotPossible::class.java)
        assertRefused(change(), KorrekturRefusal.NOT_POSSIBLE)
        assertRefused(change(neu = null, begruendung = ""), KorrekturRefusal.NOT_POSSIBLE)
        listOf(true, false).forEach {
            assertRefused(delete(endsAbschluss = it), KorrekturRefusal.NOT_POSSIBLE)
        }
        assertThat(interfering.outcomes).isEmpty()
        assertUnchanged()
    }

    // ---------- Students (requirements, section 6.2) ----------

    @Test
    fun `students who have left the university can be corrected like all others`() {
        val left = "UPDATE benutzer SET aktiv = false WHERE kennung IN ('amueller', 'mlweber')"
        execute(database.asMigration(), left)

        assertThat(korrekturen.find(PRUEFUNGSAMT, ID, MUELLER_NUMMER)!!.bewertung!!.name)
            .isEqualTo(PersonName("Anna", "Müller"))
        assertThat(add()).isEqualTo(AdditionResult.Added)
        assertThat(change()).isInstanceOf(KorrekturResult.Saved::class.java)
        assertThat(delete(WEBER, EventNummer(5))).isInstanceOf(KorrekturResult.Saved::class.java)
    }

    @Test
    fun `the Bewertung of an unknown student can only be deleted`() {
        execute(database.asMigration(), "DELETE FROM benutzer WHERE kennung = 'amueller'")

        assertThat(korrekturen.find(PRUEFUNGSAMT, ID, MUELLER_NUMMER)!!.bewertung!!.name).isNull()
        assertRefused(change(), KorrekturRefusal.NOT_POSSIBLE)
        assertUnchanged()

        assertThat(delete()).isEqualTo(KorrekturResult.Saved(abschlussAufgehoben = false))
    }

    // ---------- Somebody else is faster than the lock ----------

    @Test
    fun `a Pruefungsblock that is removed right before the lock is not found`() {
        val removed: (PruefungsblockBewertungen) -> PruefungsblockBewertungen =
            { it.copy(entfernt = true) }

        interfering.underLock = removed
        assertThat(add()).isEqualTo(AdditionResult.NotFound)
        interfering.underLock = removed
        assertThat(change()).isEqualTo(KorrekturResult.NotFound)
        interfering.underLock = removed
        assertThat(delete()).isEqualTo(KorrekturResult.NotFound)

        assertThat(interfering.outcomes).hasSize(3).containsOnly(
            ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING),
        )
        assertUnchanged()
    }

    @Test
    fun `any event right before the lock makes an addition outdated`() {
        interfering.before = {
            store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, OTHER_PRUEFER_SET))
        }
        val changed = add() as AdditionResult.NotAdded
        assertThat(changed.outdated).isTrue()
        assertThat(changed.check).isInstanceOf(AdditionCheck.Accepted::class.java)
        assertThat(changed.check.target.version).isEqualTo(EventNummer(5))

        // Somebody else adds the same one.
        interfering.before = { store(ID, BewertungEingetragen(WEBER, Bewertung.NOTE_2_0)) }
        val added = add(version = EventNummer(5)) as AdditionResult.NotAdded
        assertThat(added.outdated).isTrue()
        val check = added.check as AdditionCheck.Rejected
        assertThat(check.errors).containsExactly(BEWERTUNG_EXISTS)
        assertThat(check.existing).isEqualTo(GueltigeBewertung(Bewertung.NOTE_2_0, EventNummer(6)))

        assertThat(begruendungen()).isEmpty()
    }

    @Test
    fun `an event of the same Bewertung right before the lock prevents its Korrektur`() {
        interfering.before = {
            store(ID, BewertungGeaendert(MUELLER, Bewertung.NOTE_1_3, Bewertung.NOTE_1_7))
        }
        val changed = assertRefused(change(), KorrekturRefusal.OUTDATED)
        assertThat(changed.current.bewertung!!.bewertung).isEqualTo(Bewertung.NOTE_1_7)

        interfering.before = { store(ID, BewertungGeloescht(MUELLER, Bewertung.NOTE_1_7)) }
        val deleted =
            assertRefused(delete(letzteEventNummer = EventNummer(5)), KorrekturRefusal.OUTDATED)
        assertThat(deleted.current.bewertung).isNull()

        assertThat(begruendungen()).isEmpty()
    }

    @Test
    fun `the end of the Abschluss right before the lock prevents a Korrektur`() {
        interfering.before = { store(ID, PruefungsblockAbschlussAufgehoben) }
        assertRefused(change(), KorrekturRefusal.NOT_POSSIBLE)

        store(ID, PruefungsblockAbgeschlossen(2))
        interfering.before = { store(ID, PruefungsblockAbschlussAufgehoben) }
        assertRefused(delete(), KorrekturRefusal.NOT_POSSIBLE)

        assertUnchanged()
        assertThat(begruendungen()).isEmpty()
    }

    @Test
    fun `other changes right before the lock do not matter for changing and deleting`() {
        interfering.before = {
            store(ID, BewertungGeaendert(LEFEVRE, Bewertung.KRANK, Bewertung.NOTE_5_0))
        }
        assertThat(change()).isInstanceOf(KorrekturResult.Saved::class.java)

        interfering.before = {
            store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, OTHER_PRUEFER_SET))
        }
        assertThat(delete(LEFEVRE, EventNummer(5))).isInstanceOf(KorrekturResult.Saved::class.java)
    }

    @Test
    fun `another deletion or addition right before the lock can make the announcement wrong`() {
        interfering.before = { store(ID, BewertungGeloescht(LEFEVRE, Bewertung.KRANK)) }
        val last = assertRefused(delete(), KorrekturRefusal.OTHER_ANNOUNCEMENT)
        assertThat(last.current.bewertung!!.isLast).isTrue()

        interfering.before = { store(ID, BewertungEingetragen(LEFEVRE, Bewertung.KRANK)) }
        val notLast = delete(endsAbschluss = true)
        val current = assertRefused(notLast, KorrekturRefusal.OTHER_ANNOUNCEMENT).current
        assertThat(current.bewertung!!.isLast).isFalse()

        assertUnchanged()
        assertThat(begruendungen()).isEmpty()
    }

    // ---------- Helpers ----------

    private fun add(
        version: EventNummer? = VERSION,
        benutzer: AngemeldeterBenutzer = PRUEFUNGSAMT,
        id: PruefungsblockId = ID,
    ): AdditionResult =
        korrekturen.add(benutzer, id, version, AdditionInput("100004", Bewertung.NOTE_2_0, WHY))

    private fun change(
        neu: Bewertung? = Bewertung.NOTE_1_0,
        begruendung: String = WHY,
        matrikelnummer: Matrikelnummer? = MUELLER,
        letzteEventNummer: EventNummer = MUELLER_NUMMER,
        benutzer: AngemeldeterBenutzer = PRUEFUNGSAMT,
        id: PruefungsblockId = ID,
    ): KorrekturResult =
        korrekturen.change(benutzer, id, matrikelnummer, letzteEventNummer, neu, begruendung)

    private fun delete(
        matrikelnummer: Matrikelnummer? = MUELLER,
        letzteEventNummer: EventNummer = MUELLER_NUMMER,
        endsAbschluss: Boolean = false,
        begruendung: String = WHY,
        benutzer: AngemeldeterBenutzer = PRUEFUNGSAMT,
        id: PruefungsblockId = ID,
    ): KorrekturResult =
        korrekturen.delete(
            benutzer,
            id,
            matrikelnummer,
            letzteEventNummer,
            endsAbschluss,
            begruendung,
        )

    private fun assertNotFound(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ) {
        assertThat(korrekturen.find(benutzer, id)).isNull()
        assertThat(korrekturen.find(benutzer, id, MUELLER_NUMMER)).isNull()
        val input = AdditionInput("100004", Bewertung.NOTE_2_0, WHY)
        assertThat(korrekturen.checkAddition(benutzer, id, input)).isNull()
        assertThat(add(benutzer = benutzer, id = id)).isEqualTo(AdditionResult.NotFound)
        // Not even wrong input gets another answer.
        listOf(WHY, "").forEach {
            assertThat(change(begruendung = it, benutzer = benutzer, id = id))
                .isEqualTo(KorrekturResult.NotFound)
            assertThat(delete(begruendung = it, benutzer = benutzer, id = id))
                .isEqualTo(KorrekturResult.NotFound)
        }
    }

    private fun assertRefused(
        result: KorrekturResult,
        refusal: KorrekturRefusal,
    ): KorrekturResult.NotSaved {
        assertThat(result).isInstanceOf(KorrekturResult.NotSaved::class.java)
        return (result as KorrekturResult.NotSaved).also {
            assertThat(it.refusal).isEqualTo(refusal)
        }
    }

    /** The Bewertungen of [restore]. */
    private fun assertUnchanged() =
        assertThat(repository.find(ID)!!.werte).isEqualTo(
            mapOf(MUELLER to Bewertung.NOTE_1_3, LEFEVRE to Bewertung.KRANK),
        )

    /** Those of the Korrekturen in this test, without the prepared events. */
    private fun begruendungen(): List<String> =
        database.asApplication().connection.use { connection ->
            val query =
                "SELECT begruendung FROM pruefungsblock_events WHERE kennung <> " +
                    "'irichter' ORDER BY id"
            connection.createStatement().executeQuery(query).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    private fun store(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private companion object {
        val database = TestDatabase().withBenutzer()
    }
}
