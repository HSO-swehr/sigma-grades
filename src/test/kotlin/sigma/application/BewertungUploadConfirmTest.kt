package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sigma.STAMMDATEN
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.domain.ActionOutcome
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.Bewertung.FEHLT
import sigma.domain.Bewertung.KRANK
import sigma.domain.Bewertung.NOTE_1_0
import sigma.domain.Bewertung.NOTE_1_3
import sigma.domain.Bewertung.NOTE_2_0
import sigma.domain.Bewertung.NOTE_5_0
import sigma.domain.BewertungChange
import sigma.domain.BewertungEingetragen
import sigma.domain.CommandRejection
import sigma.domain.EventNr
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.domain.UploadCell
import sigma.domain.UploadFile
import sigma.domain.UploadRow
import sigma.domain.Vorgang
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.UploadFileReader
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
private val BY_HAND = Vorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val ID = pruefungsblockId(1)
private val OTHER_ID = pruefungsblockId(2)
private val KLAUSUR = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
private val MUELLER = matrikelnummer("100001")
private val LEFEVRE = matrikelnummer("100002")
private val SCHMIDT = matrikelnummer("100003")
private val WEBER = matrikelnummer("100004")

/** Nobody has it in the Benutzerverzeichnis. */
private val UNKNOWN = matrikelnummer("999999")
private val ANNA = PersonName("Anna", "Müller")
private val RENE = PersonName("René", "Lefèvre")

private fun row(
    number: Int,
    matrikelnummer: String = "100001",
    vorname: String = "Anna",
    nachname: String = "Müller",
    bewertung: String = "1,3",
) = UploadRow(
    number,
    UploadCell.Text(matrikelnummer),
    UploadCell.Text(vorname),
    UploadCell.Text(nachname),
    UploadCell.Text(bewertung),
)

private fun lefevre(
    number: Int,
    bewertung: String = "2,0",
) = row(number, "100002", "René", "Lefèvre", bewertung)

/**
 * The preview of an upload and its confirmation (user story U9), without the server and without
 * Excel. The Benutzerverzeichnis is the one of the tests (`benutzer.csv`).
 */
class BewertungUploadConfirmTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val interfering = InterferingRepository(repository)
    private val directory = RequestedStudents(JooqBenutzerDirectory(database.asApplication()))
    private var rows = emptyList<UploadRow>()
    private val files =
        object : UploadFileReader {
            override fun read(file: ByteArray) = UploadFile.Rows(rows)
        }
    private val upload = BewertungUpload(files, interfering, directory)

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        store(ID, PruefungsblockAngelegt(KLAUSUR))
        store(OTHER_ID, PruefungsblockAngelegt(KLAUSUR))
    }

    // ---------- Preview ----------

    @Test
    fun `the preview says what happens to every Bewertung`() {
        storeBewertungen(
            UNKNOWN to KRANK,
            MUELLER to NOTE_1_3,
            WEBER to FEHLT,
            LEFEVRE to NOTE_5_0,
        )

        val preview =
            preview(
                row(2, "100003", "Karl-Heinz", "Schmidt", "1,0"),
                lefevre(4),
                row(5, vorname = "A."),
            )

        assertThat(preview.rows.map { it.number to it.change }).containsExactly(
            2 to BewertungChange.New,
            4 to BewertungChange.Changed(NOTE_5_0),
            5 to BewertungChange.Unchanged,
        )
        assertThat(preview.deviations.map { it.number }).containsExactly(2)
        // By name, and who is missing in the Benutzerverzeichnis comes last.
        assertThat(preview.dropped).containsExactly(
            BewertungAnsicht(WEBER, PersonName("Maria Luisa", "Weber"), FEHLT),
            BewertungAnsicht(UNKNOWN, null, KRANK),
        )
        assertThat(preview.numbers).isEqualTo(UploadNumbers(1, 1, 1, 2))
        assertThat(preview.names).isEqualTo(
            mapOf(
                SCHMIDT to PersonName("Karl-Heinz", "Schmidt-Schulz"),
                LEFEVRE to RENE,
                MUELLER to ANNA,
                WEBER to PersonName("Maria Luisa", "Weber"),
            ),
        )
        assertThat(preview.savable).isTrue()
        assertThat(preview.target.version).isEqualTo(EventNr(5))
        assertThat(preview.target.anzahlBewertungen).isEqualTo(4)
        // One question for the file and the stored Bewertungen together.
        assertThat(directory.requests)
            .containsExactly(setOf(MUELLER, LEFEVRE, SCHMIDT, WEBER, UNKNOWN))
    }

    @Test
    fun `there is something to save as soon as one thing changes`() {
        storeBewertungen(MUELLER to NOTE_1_3, LEFEVRE to NOTE_2_0)

        assertThat(preview(row(2), lefevre(3)).savable).isFalse()
        // Changed, new, dropped, and only another name.
        assertThat(preview(row(2), lefevre(3, "krank")).savable).isTrue()
        assertThat(
            preview(row(2), lefevre(3), row(4, "100004", "Maria", "Weber")).savable,
        ).isTrue()
        assertThat(preview(row(2)).savable).isTrue()
        assertThat(preview(row(2, vorname = "Hanna"), lefevre(3)).savable).isTrue()
    }

    // ---------- Saving ----------

    @Test
    fun `a confirmed preview is saved, for the assigned Pruefer and the Pruefungsamt`() {
        listOf(PRUEFER, PRUEFUNGSAMT).forEachIndexed { index, benutzer ->
            val preview = preview(row(2, bewertung = "${index + 1},0"), lefevre(3))
            directory.requests.clear()

            val result = upload.confirm(benutzer, ID, shown(preview))

            assertThat((result as UploadConfirmation.Saved).numbers).isEqualTo(preview.numbers)
            // Again one question.
            assertThat(directory.requests).containsExactly(setOf(MUELLER, LEFEVRE))
        }
        assertThat(state().bewertungen.mapValues { it.value.bewertung })
            .isEqualTo(mapOf(MUELLER to NOTE_2_0, LEFEVRE to NOTE_2_0))
        assertThat(state().version).isEqualTo(EventNr(4))
        assertThat(repository.find(OTHER_ID)!!.bewertungen).isEmpty()
    }

    @Test
    fun `a missing confirmation saves nothing and names what is missing`() {
        storeBewertungen(LEFEVRE to NOTE_2_0)
        val preview = preview(row(2, vorname = "Hanna"))
        val before = snapshot()

        assertNotSaved(shown(preview), NotSavedReason.Unconfirmed(names = true, dropped = true))
        assertNotSaved(
            shown(preview, namesConfirmed = true),
            NotSavedReason.Unconfirmed(names = false, dropped = true),
        )
        assertNotSaved(
            shown(preview, droppedConfirmed = true),
            NotSavedReason.Unconfirmed(names = true, dropped = false),
        )

        assertThat(snapshot()).isEqualTo(before)
        val both = shown(preview, namesConfirmed = true, droppedConfirmed = true)
        assertThat(upload.confirm(PRUEFER, ID, both))
            .isInstanceOf(UploadConfirmation.Saved::class.java)
        assertThat(state().bewertungen.keys).containsExactly(MUELLER)
    }

    @Test
    fun `without anything to save the confirmation says so`() {
        storeBewertungen(MUELLER to NOTE_1_3)
        val before = snapshot()

        assertNotSaved(
            shown(preview(row(2)), namesConfirmed = true, droppedConfirmed = true),
            NotSavedReason.NothingToSave,
        )

        assertThat(snapshot()).isEqualTo(before)
    }

    // ---------- Checked again at the confirmation ----------

    @Test
    fun `a form that no preview can have sent is invalid`() {
        val preview = preview(row(2), lefevre(3))
        val before = snapshot()
        val names = shown(preview).names
        val many = (1..2001).map { row(it + 1, "${200000 + it}") }

        val forms =
            mapOf(
                "no rows" to shown(preview, rows = emptyList()),
                "too many rows" to shown(preview, rows = many),
                "the row of the headers" to shown(preview, rows = listOf(row(1), lefevre(2))),
                "the same number twice" to shown(preview, rows = listOf(row(2), lefevre(2))),
                "descending numbers" to shown(preview, rows = listOf(row(3), lefevre(2))),
                "another Pruefungsblock" to shown(preview, id = OTHER_ID),
                "a duplicate name" to shown(preview, names = names + (MUELLER to ANNA)),
                "two names of one student" to shown(preview, names = names + (MUELLER to RENE)),
            )

        forms.forEach { (what, form) ->
            val result = upload.confirm(PRUEFER, ID, form)

            assertThat(result)
                .describedAs(what)
                .isInstanceOf(UploadConfirmation.Invalid::class.java)
            assertThat((result as UploadConfirmation.Invalid).target.id).isEqualTo(ID)
        }
        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `the rows of a form are checked like those of a file`() {
        val preview = preview(row(2), lefevre(3))
        val before = snapshot()
        val errors =
            mapOf(
                row(3) to UploadErrorKind.MATRIKELNUMMER_TWICE,
                row(3, bewertung = "2,0") to UploadErrorKind.MATRIKELNUMMER_TWICE,
                row(3, "999999") to UploadErrorKind.MATRIKELNUMMER_UNKNOWN,
                row(3, "0100002") to UploadErrorKind.MATRIKELNUMMER_INVALID,
                row(3, "1".repeat(16)) to UploadErrorKind.MATRIKELNUMMER_INVALID,
                lefevre(3, "1,5") to UploadErrorKind.BEWERTUNG_INVALID,
                lefevre(3, "NOTE_1_0") to UploadErrorKind.BEWERTUNG_INVALID,
                lefevre(3, "1,34") to UploadErrorKind.BEWERTUNG_DECIMALS,
                lefevre(3, "bestanden") to UploadErrorKind.BEWERTUNG_OTHER_ART,
                lefevre(3, "") to UploadErrorKind.MISSING,
                row(3, "100002", "", "Lefèvre") to UploadErrorKind.MISSING,
                row(3, "100002", "René", "x".repeat(101)) to UploadErrorKind.NAME_TOO_LONG,
                row(3, "100002", "Re\u200Bné", "Lefèvre") to UploadErrorKind.NAME_INVISIBLE,
            )

        errors.forEach { (row, kind) ->
            val form =
                shown(
                    preview,
                    rows = listOf(row(2), row),
                    namesConfirmed = true,
                    droppedConfirmed = true,
                )
            val result = upload.confirm(PRUEFER, ID, form)

            assertThat(result)
                .describedAs("$kind")
                .isInstanceOf(UploadConfirmation.Rejected::class.java)
            val rejected = (result as UploadConfirmation.Rejected).check.rows
            assertThat(rejected.map { it.number to it.errors.map { error -> error.kind } })
                .containsExactly(3 to listOf(kind))
        }
        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `any changed name of the preview leads to a new one`() {
        storeBewertungen(WEBER to FEHLT)
        val preview = preview(row(2), lefevre(3), row(4, "100003", "Karl", "Schulz", "1,0"))
        val form = shown(preview, namesConfirmed = true, droppedConfirmed = true)
        val before = snapshot()
        val changes =
            listOf(
                // It deviates now.
                "nachname = 'Schmidt' WHERE kennung = 'amueller'",
                // It fits as before.
                "vorname = 'Rene' WHERE kennung = 'rlefevre'",
                // It has deviated already.
                "nachname = 'Schmitt' WHERE kennung = 'ksschulz'",
                // The Bewertung is dropped.
                "nachname = 'Webber' WHERE kennung = 'mlweber'",
            )

        changes.forEach {
            execute(database.asMigration(), "UPDATE benutzer SET $it")
            val result = assertNotSaved(form, NotSavedReason.Differs)
            assertThat(result.preview.names).isNotEqualTo(preview.names)
            database.withBenutzer()
        }
        assertThat(snapshot()).isEqualTo(before)
        // With the names from before it is saved.
        assertThat(upload.confirm(PRUEFER, ID, form))
            .isInstanceOf(UploadConfirmation.Saved::class.java)
    }

    @Test
    fun `a form with other or fewer names than the page has shown leads to a new preview`() {
        val preview = preview(row(2, vorname = "Hanna"), lefevre(3))
        val before = snapshot()
        val hanna = PersonName("Hanna", "Müller")

        listOf(
            emptyList(),
            listOf(MUELLER to ANNA),
            listOf(MUELLER to hanna, LEFEVRE to RENE),
            listOf(MUELLER to ANNA, LEFEVRE to RENE, WEBER to PersonName("Maria Luisa", "Weber")),
        ).forEach {
            assertNotSaved(
                shown(preview, names = it, namesConfirmed = true),
                NotSavedReason.Differs,
            )
        }
        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `any event since the preview leads to a new one`() {
        val preview = preview(row(2))
        val other = KLAUSUR.copy(pruefer = KLAUSUR.pruefer + kennung("sfischer"))
        store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, other))
        val before = snapshot()

        val result = assertNotSaved(shown(preview), NotSavedReason.Differs)

        assertThat(result.preview.target.version).isEqualTo(EventNr(2))
        assertThat(snapshot()).isEqualTo(before)
        // A version of the future is no other case.
        val future = shown(preview, version = EventNr(3))
        assertNotSaved(future, NotSavedReason.Differs)
        assertThat(upload.confirm(PRUEFER, ID, shown(result.preview)))
            .isInstanceOf(UploadConfirmation.Saved::class.java)
    }

    // ---------- Permissions and Zustand ----------

    @Test
    fun `whoever must not upload finds nothing, whatever the form contains`() {
        val preview = preview(row(2))
        val before = snapshot()
        directory.requests.clear()

        listOf(STUDENT, OTHER_PRUEFER).forEach {
            listOf(shown(preview), shown(preview, rows = emptyList())).forEach { form ->
                assertThat(upload.confirm(it, ID, form)).isEqualTo(UploadConfirmation.NotFound)
            }
            assertThat(upload.check(it, ID, ByteArray(0))).isEqualTo(UploadCheck.NotFound)
        }
        assertThat(directory.requests).isEmpty()
        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `an unknown and a removed Pruefungsblock look like a missing permission`() {
        val preview = preview(row(2))
        store(ID, PruefungsblockEntfernt(KLAUSUR))

        listOf(ID, pruefungsblockId(99)).forEach {
            assertThat(upload.confirm(PRUEFUNGSAMT, it, shown(preview, id = it)))
                .isEqualTo(UploadConfirmation.NotFound)
        }
    }

    @Test
    fun `after the Abschluss a preview is not saved`() {
        val preview = preview(row(2))
        storeBewertungen(LEFEVRE to NOTE_1_0)
        store(ID, PruefungsblockAbgeschlossen(1))
        val before = snapshot()

        listOf(PRUEFER, PRUEFUNGSAMT).forEach {
            // Also with the version of now.
            listOf(shown(preview), shown(preview, version = EventNr(3))).forEach { form ->
                assertThat(upload.confirm(it, ID, form))
                    .isInstanceOf(UploadConfirmation.Abgeschlossen::class.java)
            }
        }
        assertThat(snapshot()).isEqualTo(before)
    }

    // ---------- Somebody else is faster than the lock ----------

    @Test
    fun `a Pruefer who loses the assignment right before the lock saves nothing`() {
        val form = shown(preview(row(2)))
        val without = KLAUSUR.copy(pruefer = emptySet())
        interfering.before = { store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, without)) }

        assertThat(upload.confirm(PRUEFER, ID, form)).isEqualTo(UploadConfirmation.NotFound)

        assertThat(interfering.outcomes).hasSize(1)
        assertThat(state().version).isEqualTo(EventNr(2))
        assertThat(state().bewertungen).isEmpty()
    }

    @Test
    fun `the permission is checked again with the state under the lock`() {
        val form = shown(preview(row(2)))
        // With the same version, so that only the permission can reject it.
        interfering.underLock = { it.copy(stammdaten = KLAUSUR.copy(pruefer = emptySet())) }

        upload.confirm(PRUEFER, ID, form)

        assertThat(interfering.outcomes.first())
            .isEqualTo(ActionOutcome.Rejected(CommandRejection.PRUEFUNGSBLOCK_MISSING))
    }

    @Test
    fun `an event right before the lock leads to the new state`() {
        val other = KLAUSUR.copy(pruefer = KLAUSUR.pruefer + kennung("sfischer"))
        val form = shown(preview(row(2)))
        interfering.before = { store(ID, PruefungsblockStammdatenGeaendert(KLAUSUR, other)) }

        val result = assertNotSaved(form, NotSavedReason.Differs)

        assertThat(result.preview.target.version).isEqualTo(EventNr(2))
        assertThat(interfering.outcomes).hasSize(1)

        // The Abschluss.
        interfering.before = {
            storeBewertungen(LEFEVRE to NOTE_1_0)
            store(ID, PruefungsblockAbgeschlossen(1))
        }
        assertThat(upload.confirm(PRUEFER, ID, shown(result.preview)))
            .isInstanceOf(UploadConfirmation.Abgeschlossen::class.java)
        assertThat(state().bewertungen.keys).containsExactly(LEFEVRE)
    }

    @Test
    fun `a Pruefungsblock that is removed right before the lock is not found`() {
        val form = shown(preview(row(2)))
        interfering.before = { store(ID, PruefungsblockEntfernt(KLAUSUR)) }

        assertThat(upload.confirm(PRUEFUNGSAMT, ID, form)).isEqualTo(UploadConfirmation.NotFound)

        assertThat(repository.find(ID)).isNull()
    }

    // ---------- Logs ----------

    @Test
    fun `the texts for logs contain nothing of the file`() {
        storeBewertungen(LEFEVRE to NOTE_1_0)
        val preview = preview(row(2, vorname = "Hanna"))
        val form = shown(preview)

        val texts = listOf(preview, preview.rows, preview.dropped, preview.names.values, form)

        assertThat(texts.joinToString())
            .contains("[PreviewedRow(2)]", "[BewertungAnsicht]", "[PersonName, PersonName]")
            .doesNotContain("Hanna", "Müller", "Lefèvre", "100001", "100002", "1,3", "NOTE")
    }

    // ---------- Helpers ----------

    /** The preview of a file with these [rows], for the assigned Pruefer. */
    private fun preview(vararg rows: UploadRow): UploadPreview {
        this.rows = rows.toList()
        return (upload.check(PRUEFER, ID, ByteArray(0)) as UploadCheck.Accepted).preview
    }

    /** What the form of the [preview] sends, as long as nobody changes it. */
    private fun shown(
        preview: UploadPreview,
        id: PruefungsblockId = preview.target.id,
        version: EventNr = preview.target.version,
        rows: List<UploadRow> = this.rows,
        names: List<Pair<Matrikelnummer, PersonName>> = preview.names.toList(),
        namesConfirmed: Boolean = false,
        droppedConfirmed: Boolean = false,
    ) = ShownUpload(id, version, rows, names, namesConfirmed, droppedConfirmed)

    private fun assertNotSaved(
        form: ShownUpload,
        reason: NotSavedReason,
    ): UploadConfirmation.NotSaved {
        val result = upload.confirm(PRUEFER, ID, form)
        assertThat(result).isInstanceOf(UploadConfirmation.NotSaved::class.java)
        assertThat((result as UploadConfirmation.NotSaved).reason).isEqualTo(reason)
        return result
    }

    private fun state(): PruefungsblockBewertungen = repository.find(ID)!!

    private fun storeBewertungen(vararg bewertungen: Pair<Matrikelnummer, Bewertung>) {
        val events =
            bewertungen.map { (matrikelnummer, bewertung) ->
                BewertungEingetragen(matrikelnummer, bewertung)
            }
        store(ID, *events.toTypedArray())
    }

    private fun store(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun snapshot(): List<String> =
        listOf("events", "pruefungsblock", "pruefungsblock_pruefer", "bewertung").flatMap { table ->
            database.asApplication().connection.use { connection ->
                connection
                    .createStatement()
                    .executeQuery("SELECT '$table ' || t::text FROM $table t ORDER BY 1")
                    .use { generateSequence { if (it.next()) it.getString(1) else null }.toList() }
            }
        }

    private companion object {
        val database = TestDatabase().withBenutzer()
    }
}

/**
 * Lets somebody else be faster: [before] runs once, after all checks and before the lock. And
 * [underLock] changes once what the lock shows.
 */
private class InterferingRepository(
    private val repository: PruefungsblockRepository,
) : PruefungsblockRepository by repository {
    var before: () -> Unit = {}
    var underLock: (PruefungsblockBewertungen) -> PruefungsblockBewertungen = { it }

    /** What `decide` has answered in every transaction. */
    val outcomes = mutableListOf<ActionOutcome<*>>()

    override fun change(
        id: PruefungsblockId,
        vorgang: Vorgang,
        decide: (PruefungsblockBewertungen?) -> ActionOutcome<List<PruefungsblockEvent>>,
    ): ActionOutcome<PruefungsblockBewertungen> {
        before().also { before = {} }
        return repository.change(id, vorgang) { state ->
            val shown = state?.let(underLock).also { underLock = { it } }
            decide(shown).also { outcomes += it }
        }
    }
}

/** Remembers the Matrikelnummern of every request for students. */
private class RequestedStudents(
    private val directory: BenutzerDirectory,
) : BenutzerDirectory by directory {
    val requests = mutableListOf<Set<Matrikelnummer>>()

    override fun findStudenten(matrikelnummern: Set<Matrikelnummer>) =
        directory.findStudenten(matrikelnummern).also { requests += matrikelnummern }
}
