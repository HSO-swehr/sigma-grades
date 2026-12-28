package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.COLLIDING_LETTERS
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.application.ImportConfirmation.Imported
import sigma.application.ImportConfirmation.NotImported
import sigma.application.RowOutcome.Changed
import sigma.application.RowOutcome.Created
import sigma.application.RowOutcome.Rejected
import sigma.application.RowOutcome.Unchanged
import sigma.application.RowReasonKind.ART
import sigma.application.RowReasonKind.BEGINN
import sigma.application.RowReasonKind.DATUM
import sigma.application.RowReasonKind.EXISTS
import sigma.application.RowReasonKind.ID_INVALID
import sigma.application.RowReasonKind.ID_TWICE
import sigma.application.RowReasonKind.LOCKED
import sigma.application.RowReasonKind.NAMEN
import sigma.application.RowReasonKind.PRUEFER_UNKNOWN
import sigma.application.RowReasonKind.PRUEFER_WITHOUT_ROLLE
import sigma.application.RowReasonKind.REMOVED
import sigma.application.RowReasonKind.STUDIENGANG_UNKNOWN
import sigma.collidingTexts
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.EventNummer
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.domain.ImportRow
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockBewertungen
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import sigma.execute
import sigma.kennung
import sigma.main.studiengaenge
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import sigma.ports.ImportFileReader
import sigma.pruefungsblockId
import sigma.studiengangIds
import sigma.testBenutzer
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val PRUEFER =
    AngemeldeterBenutzer(kennung("tfischer"), "Thomas", "Fischer", BenutzerRolle.Pruefer)
private val STUDENT =
    AngemeldeterBenutzer(
        kennung("amueller"),
        "Anna",
        "Müller",
        BenutzerRolle.Student(matrikelnummer("100001"), null),
    )
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val A = pruefungsblockId(1)
private val B = pruefungsblockId(2)
private val C = pruefungsblockId(3)

/** An ID whose notation in upper case differs. */
private val LETTERS = PruefungsblockId.of("abcdefab-cdef-4abc-8def-abcdefabcdef")!!

/** What the row of [row] with its default values says. */
private val ANALYSIS =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf("Analysis", "Mathematik 1"),
        pruefer = setOf(kennung("tfischer"), kennung("bkoenig")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B", "WIN-B"),
    )
private val ALGEBRA =
    ANALYSIS.copy(beginn = LocalTime.of(13, 30), namen = listOf("Algebra"), pruefer = emptySet())

private fun row(
    number: Int,
    id: Any? = null,
    datum: String = "01.02.2027",
    beginn: String = "08:00",
    namen: String = "Analysis|Mathematik 1",
    pruefer: String = "tfischer,bkoenig",
    art: String = "benotet",
    studiengaenge: String = "AI-B,WIN-B",
) = ImportRow(number, id?.toString().orEmpty(), datum, beginn, namen, pruefer, art, studiengaenge)

private fun rejected(vararg reasons: RowReason) = Rejected(reasons.toList())

/**
 * The rules of the import of a list of Pruefungsbloecke (user story U20), without the server and
 * without Excel: the rows are those that a file would contain.
 */
class KatalogImportTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val directory = ChangingDirectory(testBenutzer())
    private val files = RowsAsFile()
    private val katalogImport =
        KatalogImport(
            files,
            repository,
            directory,
            studiengaenge(),
            StammdatenRules(directory, studiengaenge()),
        )

    @BeforeEach
    fun empty() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung",
        )
    }

    // ---------- Outcomes ----------

    @Test
    fun `rows without an ID and with a new ID create, also with the ID in upper case`() {
        val rows =
            arrayOf(
                row(2),
                row(3, id = B, beginn = "9:00"),
                row(4, id = "ABCDEFAB-CDEF-4ABC-8DEF-ABCDEFABCDEF", datum = "2.2.2027"),
            )

        assertThat(check(*rows)).containsExactly(Created, Created, Created)
        assertThat(stored()).isEmpty()
        assertThat(import(*rows)).isEqualTo(imported(created = 3))

        assertThat(repository.find(B))
            .isEqualTo(state(ANALYSIS.copy(beginn = LocalTime.of(9, 0)), version = 1))
        // The ID is stored in lower case, the only notation of an ID (ADR 6).
        assertThat(stored()[LETTERS]).isEqualTo(ANALYSIS.copy(datum = LocalDate.of(2027, 2, 2)))
        assertThat(stored().values).hasSize(3).contains(ANALYSIS)
    }

    @Test
    fun `a row that differs changes its Pruefungsblock and replaces all values`() {
        store(A, ANALYSIS)
        val row =
            row(
                2,
                id = A,
                datum = "15.07.2027",
                beginn = "13:30",
                namen = "Algebra",
                pruefer = "gwagner",
                art = "Unbenotet",
                studiengaenge = "AKI-B",
            )
        val after =
            PruefungsblockStammdaten(
                datum = LocalDate.of(2027, 7, 15),
                beginn = LocalTime.of(13, 30),
                namen = listOf("Algebra"),
                pruefer = setOf(kennung("gwagner")),
                art = BewertungArt.UNBENOTET,
                studiengaenge = studiengangIds("AKI-B"),
            )

        assertThat(check(row)).containsExactly(Changed(ANALYSIS, after))
        assertThat(repository.find(A)).isEqualTo(state(ANALYSIS, version = 1))
        assertThat(import(row)).isEqualTo(imported(changed = 1))

        assertThat(repository.find(A)).isEqualTo(state(after, version = 2))
    }

    @Test
    fun `an empty cell removes all Pruefer or all Studiengaenge`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA.copy(pruefer = setOf(kennung("gwagner"))))

        import(
            row(2, id = A, pruefer = ""),
            row(
                3,
                id = B,
                beginn = "13:30",
                namen = "Algebra",
                pruefer = " , ",
                studiengaenge = "",
            ),
        )

        assertThat(repository.find(A)?.stammdaten).isEqualTo(ANALYSIS.copy(pruefer = emptySet()))
        assertThat(
            repository.find(B)?.stammdaten,
        ).isEqualTo(ALGEBRA.copy(studiengaenge = emptySet()))
    }

    @Test
    fun `a row that equals its Pruefungsblock is unchanged, in any notation`() {
        store(A, ANALYSIS)
        val row =
            row(
                2,
                id = A,
                datum = "1.2.2027",
                beginn = "8:00",
                namen = " Analysis || Mathematik 1 |Analysis",
                pruefer = "BKOENIG, tfischer,,bkoenig",
                art = "BENOTET",
                studiengaenge = "WIN-B , AI-B",
            )

        assertThat(check(row)).containsExactly(Unchanged)
        // Without anything to create or change, there is nothing to import.
        val confirmed = confirm(row to Unchanged)
        assertThat((confirmed as NotImported).differs).isFalse()
        assertThat(confirmed.preview.numbers).isEqualTo(ImportNumbers(0, 0, 0, existing = 1))

        assertThat(repository.find(A)).isEqualTo(state(ANALYSIS, version = 1))
    }

    @Test
    fun `the names in another order are a change`() {
        store(A, ANALYSIS)
        val row = row(2, id = A, namen = "Mathematik 1|Analysis")
        val after = ANALYSIS.copy(namen = listOf("Mathematik 1", "Analysis"))

        assertThat(check(row)).containsExactly(Changed(ANALYSIS, after))
    }

    // ---------- The rules of the input by hand ----------

    @ParameterizedTest
    @CsvSource(
        delimiter = ';',
        textBlock = """
        DATUM;32.01.2027
        DATUM;29.02.2027
        DATUM;2027-02-01
        DATUM;01.02.27
        DATUM;01.02.0027
        DATUM;1.2.2027 08:00
        DATUM;46054
        DATUM;''
        BEGINN;25:00
        BEGINN;08:60
        BEGINN;08:00:30
        BEGINN;08:00:00
        BEGINN;8 Uhr
        BEGINN;0.5
        BEGINN;''
        ART;mündlich
        ART;benotet oder unbenotet
        ART;''""",
    )
    fun `an invalid value is rejected with its reason and its text`(
        kind: RowReasonKind,
        text: String,
    ) {
        val row =
            when (kind) {
                DATUM -> row(2, datum = text)
                BEGINN -> row(2, beginn = text)
                else -> row(2, art = text)
            }

        assertThat(check(row)).containsExactly(rejected(RowReason(kind, text)))
        assertNotImported(row)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " | ", "Analysis|Mathe\u200Bmatik", "Zeile 1\nZeile 2"])
    fun `invalid names are rejected`(namen: String) {
        assertThat(check(row(2, namen = namen))).containsExactly(rejected(RowReason(NAMEN)))
    }

    @Test
    fun `too many names and a name that is too long are rejected`() {
        val many = (1..21).joinToString("|") { "Name $it" }
        val twenty = (1..20).joinToString("|") { "Name $it" }

        assertThat(check(row(2, namen = many), row(3, namen = "a".repeat(201))))
            .containsExactly(rejected(RowReason(NAMEN)), rejected(RowReason(NAMEN)))
        assertThat(check(row(2, namen = twenty), row(3, namen = "a".repeat(200))))
            .containsExactly(Created, Created)
    }

    @Test
    fun `a row is rejected with all its reasons at once`() {
        store(A, ANALYSIS, PruefungsblockEntfernt(ANALYSIS))
        val row =
            row(
                3,
                id = A,
                datum = "morgen",
                beginn = "früh",
                namen = "",
                pruefer = "xmuster, amueller ,tfischer,orollenlos,nobody else",
                art = "",
                studiengaenge = "AI-B,XY-B,AI-B3",
            )

        assertThat(check(row(2, id = A), row))
            .containsExactly(
                rejected(RowReason(REMOVED)),
                rejected(
                    RowReason(ID_TWICE, row = 2),
                    RowReason(REMOVED),
                    RowReason(DATUM, "morgen"),
                    RowReason(BEGINN, "früh"),
                    RowReason(NAMEN),
                    RowReason(ART),
                    RowReason(PRUEFER_UNKNOWN, "xmuster"),
                    RowReason(PRUEFER_UNKNOWN, "nobody else"),
                    RowReason(PRUEFER_WITHOUT_ROLLE, "amueller"),
                    RowReason(PRUEFER_WITHOUT_ROLLE, "orollenlos"),
                    RowReason(STUDIENGANG_UNKNOWN, "XY-B"),
                    RowReason(STUDIENGANG_UNKNOWN, "AI-B3"),
                ),
            )
    }

    // ---------- People and Studiengaenge ----------

    @Test
    fun `unknown people, people without the Rolle and unknown Studiengaenge are named`() {
        assertThat(
            check(
                row(2, pruefer = "tfischer,xmuster"),
                row(3, pruefer = "uhoffmann", beginn = "09:00"),
                row(4, pruefer = "AMUELLER", beginn = "10:00"),
                row(5, studiengaenge = "ai-b", beginn = "11:00"),
            ),
        ).containsExactly(
            rejected(RowReason(PRUEFER_UNKNOWN, "xmuster")),
            rejected(RowReason(PRUEFER_WITHOUT_ROLLE, "uhoffmann")),
            rejected(RowReason(PRUEFER_WITHOUT_ROLLE, "AMUELLER")),
            rejected(RowReason(STUDIENGANG_UNKNOWN, "ai-b")),
        )
    }

    @Test
    fun `the Benutzerverzeichnis is asked once per import and not once per row`() {
        val rows =
            arrayOf(
                row(2, pruefer = "tfischer,xmuster"),
                row(3, pruefer = "gwagner,sfischer", beginn = "09:00"),
                row(4, pruefer = "cdupont,tfischer", beginn = "10:00"),
                row(5, pruefer = "", beginn = "11:00"),
            )

        val outcomes = check(*rows)

        assertThat(directory.requests).containsExactly(
            setOf("tfischer", "xmuster", "gwagner", "sfischer", "cdupont"),
        )
        directory.requests.clear()
        confirm(*rows.zip(outcomes).toTypedArray())
        assertThat(directory.requests).hasSize(1)
        assertThat(stored()).hasSize(3)
    }

    @Test
    fun `a list without Pruefer does not ask the Benutzerverzeichnis`() {
        import(row(2, pruefer = ""))

        assertThat(directory.requests).isEmpty()
        assertThat(stored()).hasSize(1)
    }

    @Test
    fun `the preview knows the people and Studiengaenge that come and go`() {
        store(
            A,
            ANALYSIS.copy(pruefer = setOf(kennung("tfischer"), kennung("gwagner"), kennung("weg"))),
        )
        files.rows =
            listOf(row(2, id = A, pruefer = "tfischer,cdupont", studiengaenge = "AKI-B,AI-B"))

        val preview =
            (
                katalogImport.check(
                    PRUEFUNGSAMT,
                    ByteArray(0),
                ) as ImportCheck.Checked
            ).preview

        val changed = preview.rows.single().outcome as Changed
        assertThat(changed.addedPruefer).containsExactly(kennung("cdupont"))
        assertThat(changed.removedPruefer).containsExactly(kennung("gwagner"), kennung("weg"))
        assertThat(changed.addedStudiengaenge).isEqualTo(studiengangIds("AKI-B").toList())
        assertThat(changed.removedStudiengaenge).isEqualTo(studiengangIds("WIN-B").toList())
        // Somebody who is missing in the Benutzerverzeichnis has no name.
        assertThat(preview.pruefer.mapValues { it.value.nachname }).isEqualTo(
            mapOf(kennung("cdupont") to "Dupont-Lang", kennung("gwagner") to "Wagner"),
        )
        assertThat(preview.studiengaenge.values.map { it.name })
            .containsExactlyInAnyOrder("Angewandte Künstliche Intelligenz", "Wirtschaftsinformatik")
        // The second request is for those who go, whom the file does not name.
        assertThat(directory.requests)
            .containsExactly(setOf("tfischer", "cdupont"), setOf("gwagner", "weg"))
    }

    // ---------- ID ----------

    @ParameterizedTest
    @ValueSource(
        strings = [
            "abc",
            "1",
            "00000000-0000-0000-0000-00000000000",
            "00000000000000000000000000000001",
            "{00000000-0000-0000-0000-000000000001}",
            "00000000-0000-0000-0000-00000000000g",
        ],
    )
    fun `a text that is no ID is rejected`(id: String) {
        store(A, ANALYSIS)

        assertThat(check(row(2, id = id, beginn = "09:00")))
            .containsExactly(rejected(RowReason(ID_INVALID, id)))
    }

    @Test
    fun `the ID of a removed Pruefungsblock is rejected, and it stays removed`() {
        store(A, ANALYSIS, PruefungsblockEntfernt(ANALYSIS))
        val row = row(2, id = A)

        assertThat(check(row)).containsExactly(rejected(RowReason(REMOVED)))
        assertNotImported(row)
        // Its values are free again.
        assertThat(check(row(2))).containsExactly(Created)
    }

    @Test
    fun `an ID in two rows rejects the later ones, also if the first was rejected`() {
        store(A, ANALYSIS)

        assertThat(
            check(
                row(2, id = A, art = "?"),
                row(3, id = A),
                row(4, id = A, pruefer = ""),
                row(5, id = LETTERS, beginn = "09:00"),
                row(6, id = "$LETTERS".uppercase(), beginn = "10:00"),
            ),
        ).containsExactly(
            rejected(RowReason(ART, "?")),
            rejected(RowReason(ID_TWICE, row = 2)),
            rejected(RowReason(ID_TWICE, row = 2)),
            Created,
            rejected(RowReason(ID_TWICE, row = 5)),
        )
    }

    // ---------- Schon vorhanden ----------

    @Test
    fun `a row that equals a stored Pruefungsblock in Datum, Beginn and names is rejected`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA)
        val exists = rejected(RowReason(EXISTS))

        assertThat(
            check(
                row(2),
                // The order of the names does not count, and nothing else does.
                row(3, namen = "Mathematik 1|Analysis", pruefer = "", art = "unbenotet"),
                row(4, id = C, studiengaenge = ""),
                row(5, id = B),
                // All other reasons are named as well.
                row(6, art = "?", pruefer = "xmuster"),
                row(7, datum = "02.02.2027"),
                row(8, beginn = "08:01"),
                row(9, namen = "Analysis"),
            ),
        ).containsExactly(
            exists,
            exists,
            exists,
            exists,
            rejected(RowReason(ART, "?"), RowReason(PRUEFER_UNKNOWN, "xmuster"), RowReason(EXISTS)),
            Created,
            Created,
            Created,
        )
    }

    @Test
    fun `a row that equals an earlier row is rejected with the number of that row`() {
        val other = ALGEBRA.copy(datum = LocalDate.of(2027, 2, 4))
        val geometrie = ANALYSIS.copy(datum = LocalDate.of(2027, 2, 3), namen = listOf("Geometrie"))
        store(A, ALGEBRA)
        store(B, other)
        val rows =
            arrayOf(
                row(2),
                row(3, pruefer = ""),
                row(5, id = A, pruefer = "gwagner"),
                row(8, id = C, namen = "Mathematik 1|Analysis"),
                // An earlier row has made a stored Pruefungsblock the same.
                row(9, id = B, datum = "03.02.2027", namen = "Geometrie"),
                row(10, id = LETTERS, datum = "3.2.2027", namen = "Geometrie"),
            )

        assertThat(check(*rows)).containsExactly(
            Created,
            rejected(RowReason(EXISTS, row = 2)),
            rejected(RowReason(EXISTS, row = 2)),
            rejected(RowReason(EXISTS, row = 2)),
            Changed(other, geometrie),
            rejected(RowReason(EXISTS, row = 9)),
        )
        assertThat(import(*rows))
            .isEqualTo(imported(created = 1, changed = 1, rejected = 4, existing = 2))
        assertThat(stored()).isEqualTo(
            mapOf(A to ALGEBRA, B to geometrie) + stored().filterValues { it == ANALYSIS },
        )
        assertThat(stored()).hasSize(3)
    }

    @Test
    fun `a rejected row leaves nothing behind`() {
        assertThat(
            check(
                row(2, art = "?"),
                row(3, id = A, pruefer = "xmuster"),
                row(4),
            ),
        ).containsExactly(
            rejected(RowReason(ART, "?")),
            rejected(RowReason(PRUEFER_UNKNOWN, "xmuster")),
            Created,
        )
    }

    @Test
    fun `a row that keeps Datum, Beginn and names is not compared with others`() {
        // Two people have created the same Pruefungsblock at the same moment (ADR 5).
        store(A, ANALYSIS)
        store(B, ANALYSIS)
        val rows = arrayOf(row(2, id = A, pruefer = "gwagner"), row(3, id = B))

        assertThat(check(*rows))
            .containsExactly(
                Changed(ANALYSIS, ANALYSIS.copy(pruefer = setOf(kennung("gwagner")))),
                Unchanged,
            )
        // One of them can leave.
        assertThat(
            check(row(2, id = B, beginn = "09:00")).single(),
        ).isInstanceOf(Changed::class.java)
        // The other order of the names is the same Pruefungsblock as well.
        assertThat(check(row(2, id = A, namen = "Mathematik 1|Analysis")).single())
            .isInstanceOf(Changed::class.java)
    }

    @Test
    fun `a later row takes the values that an earlier row gave up`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA)
        val rows =
            arrayOf(
                row(2, id = A, datum = "02.02.2027"),
                row(3, id = B),
                row(4, beginn = "13:30", namen = "Algebra", pruefer = ""),
            )

        assertThat(
            check(*rows).map {
                it::class
            },
        ).containsExactly(Changed::class, Changed::class, Created::class)
        assertThat(import(*rows)).isEqualTo(imported(created = 1, changed = 2))

        assertThat(
            repository.find(A)?.stammdaten,
        ).isEqualTo(ANALYSIS.copy(datum = LocalDate.of(2027, 2, 2)))
        assertThat(repository.find(B)?.stammdaten).isEqualTo(ANALYSIS)
        assertThat(stored().values).contains(ALGEBRA)
    }

    @Test
    fun `a row above the row that frees its values is rejected, the same file again takes them`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA)
        val moved = ANALYSIS.copy(datum = LocalDate.of(2027, 2, 2))
        val rows =
            arrayOf(
                // Creates what B has, and B gives it up only in the next row.
                row(2, beginn = "13:30", namen = "Algebra", pruefer = ""),
                // Gives B what A has, and A gives it up only in the next row.
                row(3, id = B),
                row(4, id = A, datum = "02.02.2027"),
            )
        val exists = rejected(RowReason(EXISTS))

        // Like entering the rows one after the other: every import gets one row further.
        assertThat(check(*rows)).containsExactly(exists, exists, Changed(ANALYSIS, moved))
        assertThat(import(*rows)).isEqualTo(imported(changed = 1, rejected = 2, existing = 2))
        assertThat(check(*rows)).containsExactly(exists, Changed(ALGEBRA, ANALYSIS), Unchanged)
        assertThat(import(*rows)).isEqualTo(imported(changed = 1, rejected = 1, unchanged = 1))
        assertThat(check(*rows)).containsExactly(Created, Unchanged, Unchanged)
        assertThat(import(*rows)).isEqualTo(imported(created = 1, unchanged = 2))

        // Only now the same file again changes nothing.
        assertThat(check(*rows)).containsExactly(exists, Unchanged, Unchanged)
        assertNotImported(*rows)
        assertThat(stored()).hasSize(3).containsEntry(A, moved).containsEntry(B, ANALYSIS)
        assertThat(stored().values).contains(ALGEBRA)
    }

    @Test
    fun `two rows that swap the values of two Pruefungsbloecke are both rejected`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA)
        val rows =
            arrayOf(
                row(2, id = A, beginn = "13:30", namen = "Algebra", pruefer = ""),
                row(3, id = B),
            )

        assertThat(
            check(*rows),
        ).containsExactly(rejected(RowReason(EXISTS)), rejected(RowReason(EXISTS)))
        assertNotImported(*rows)
    }

    // ---------- Lock ----------

    @ParameterizedTest
    @CsvSource(
        delimiter = ';',
        textBlock = """
        02.02.2027;08:00;Analysis|Mathematik 1;benotet
        01.02.2027;08:15;Analysis|Mathematik 1;benotet
        01.02.2027;08:00;Analysis;benotet
        01.02.2027;08:00;Analysis|Mathematik 1|Mathematik 2;benotet
        01.02.2027;08:00;Mathematik 1|Analysis;benotet
        01.02.2027;08:00;Analysis|Mathematik 1;unbenotet""",
    )
    fun `with Bewertungen, another Datum, Beginn, name or Art is rejected`(
        datum: String,
        beginn: String,
        namen: String,
        art: String,
    ) {
        store(A, ANALYSIS, BewertungEingetragen(matrikelnummer("100001"), Bewertung.KRANK))
        val row = row(2, id = A, datum = datum, beginn = beginn, namen = namen, art = art)

        assertThat(check(row)).containsExactly(rejected(RowReason(LOCKED)))
        assertNotImported(row)
        // Without Bewertungen the same row is a change.
        store(B, ANALYSIS)
        assertThat(check(row.copy(id = "$B")).single()).isInstanceOf(Changed::class.java)
    }

    @Test
    fun `with Bewertungen, other Pruefer and Studiengaenge are a change`() {
        val bewertung = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
        store(A, ANALYSIS, bewertung)
        val row = row(2, id = A, pruefer = "gwagner", studiengaenge = "")
        val after = ANALYSIS.copy(pruefer = setOf(kennung("gwagner")), studiengaenge = emptySet())

        assertThat(check(row)).containsExactly(Changed(ANALYSIS, after))
        import(row)

        val saved = repository.find(A)!!
        assertThat(saved.stammdaten).isEqualTo(after)
        assertThat(saved.letzteEventNummer).isEqualTo(EventNummer(3))
        assertThat(saved.bewertungen.keys).containsExactly(bewertung.matrikelnummer)
    }

    @Test
    fun `the lock is named together with a Pruefungsblock that exists already`() {
        store(A, ANALYSIS, BewertungEingetragen(matrikelnummer("100001"), Bewertung.KRANK))
        store(B, ALGEBRA)

        assertThat(check(row(2, id = A, beginn = "13:30", namen = "Algebra")))
            .containsExactly(rejected(RowReason(EXISTS), RowReason(LOCKED)))
        // Not together with a value that is invalid, like the form for a change.
        assertThat(check(row(2, id = A, beginn = "13:30", art = "?")))
            .containsExactly(rejected(RowReason(ART, "?")))
    }

    // ---------- What an import leaves alone ----------

    @Test
    fun `nothing happens to the Pruefungsblock of a rejected row or to one that is not named`() {
        store(A, ANALYSIS)
        store(B, ALGEBRA)
        val rows =
            arrayOf(
                row(
                    2,
                    id = A,
                    datum = "05.02.2027",
                    pruefer = "gwagner,xmuster",
                    studiengaenge = "",
                ),
                row(3, beginn = "10:00"),
            )

        assertThat(import(*rows)).isEqualTo(imported(created = 1, rejected = 1, existing = 2))

        assertThat(repository.find(A)).isEqualTo(state(ANALYSIS, version = 1))
        assertThat(repository.find(B)).isEqualTo(state(ALGEBRA, version = 1))
        assertThat(stored()).hasSize(3)
    }

    // ---------- Confirmation ----------

    @Test
    fun `nothing is saved if a row gives another result than the preview has shown`() {
        store(A, ANALYSIS)
        val rows = arrayOf(row(2, id = A, pruefer = "gwagner"), row(3, beginn = "09:00"))
        val shown = rows.zip(check(*rows))
        val changes: List<() -> Unit> =
            listOf(
                // Somebody creates the Pruefungsblock of the second row by hand.
                { store(B, ANALYSIS.copy(beginn = LocalTime.of(9, 0))) },
                // Somebody changes the Pruefungsblock of the first row, so more would change.
                { changeByHand(A, ANALYSIS, ANALYSIS.copy(studiengaenge = emptySet())) },
                { directory.replace(Benutzer(kennung("gwagner"), "Günter", "Wagner", null)) },
                { directory.remove(kennung("tfischer")) },
            )

        changes.forEachIndexed { index, change ->
            empty()
            directory.reset()
            store(A, ANALYSIS)
            change()
            val before = snapshot()

            val confirmed = confirm(*shown.toTypedArray())

            assertThat(confirmed).describedAs("change $index").isInstanceOf(NotImported::class.java)
            assertThat((confirmed as NotImported).differs).isTrue()
            assertThat(snapshot()).isEqualTo(before)
            // The answer is the preview of today, which can be confirmed.
            val today = confirmed.preview.rows.map { it.row to it.outcome }
            assertThat(today.map { it.second }).isNotEqualTo(shown.map { it.second })
            assertThat(confirm(*today.toTypedArray())).isInstanceOf(Imported::class.java)
        }
    }

    @Test
    fun `texts that no preview has shown save nothing`() {
        val row = row(2)
        val shown =
            listOf(
                emptyList(),
                listOf("unchanged"),
                listOf("created", "created"),
                listOf("Created"),
                listOf("rejected"),
            )

        shown.forEach {
            val confirmed = katalogImport.confirm(PRUEFUNGSAMT, listOf(ShownRow(row, it)))

            assertThat((confirmed as NotImported).differs).isTrue()
            assertThat(
                confirmed.preview.rows
                    .single()
                    .outcome,
            ).isEqualTo(Created)
        }
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `the same confirmation twice creates every Pruefungsblock once`() {
        val rows = arrayOf(row(2), row(3, id = B, beginn = "09:00"))
        val shown = rows.zip(check(*rows)).toTypedArray()

        assertThat(confirm(*shown)).isEqualTo(imported(created = 2))
        val second = confirm(*shown)

        assertThat((second as NotImported).differs).isTrue()
        assertThat(second.preview.rows.map { it.outcome })
            .containsExactly(rejected(RowReason(EXISTS)), Unchanged)
        assertThat(stored()).hasSize(2)
    }

    @Test
    fun `another name of a person is no other result`() {
        store(A, ANALYSIS)
        val row = row(2, id = A, pruefer = "gwagner")
        val shown = row to check(row).single()
        directory.replace(
            Benutzer(kennung("gwagner"), "Günther", "Wagner-Neu", BenutzerRolle.Pruefer),
        )
        directory.replace(Benutzer(kennung("tfischer"), "Tom", "Fischer", BenutzerRolle.Pruefer))

        assertThat(confirm(shown)).isEqualTo(imported(changed = 1))
    }

    @Test
    fun `Kennungen that share a hash code take no longer than others`() {
        // As many as the limit for the text of a file allows, spread over its rows.
        val cells =
            collidingTexts(44_000, COLLIDING_LETTERS, length = 10)
                .chunked(22) { it.joinToString(",") }
        val rows = cells.mapIndexed { index, cell -> row(index + 2, pruefer = cell) }

        // A fraction of a second. If a Benutzerkennung had no order, it would take about 9.
        val outcomes = assertTimeout(Duration.ofSeconds(3)) { check(*rows.toTypedArray()) }

        assertThat(outcomes).hasSize(2000)
        assertThat(outcomes.first()).isEqualTo(
            rejected(
                *cells
                    .first()
                    .split(",")
                    .map { RowReason(PRUEFER_UNKNOWN, it) }
                    .toTypedArray(),
            ),
        )
    }

    @Test
    fun `rows that no file can contain are invalid`() {
        val long = "a".repeat(500_000)
        val invalid =
            listOf(
                emptyList(),
                (2..2002).map { row(it, beginn = "08:00", namen = "Name $it") },
                listOf(row(1)),
                listOf(row(0)),
                listOf(row(3, beginn = "09:00"), row(2)),
                listOf(row(2), row(2, beginn = "09:00")),
                listOf(row(2, namen = long), row(3, pruefer = long), row(4, id = "a")),
            )

        invalid.forEach { rows ->
            val confirmed =
                katalogImport.confirm(
                    PRUEFUNGSAMT,
                    rows.map { ShownRow(it, listOf("created")) },
                )

            assertThat(confirmed).isEqualTo(ImportConfirmation.Invalid)
        }
        assertThat(stored()).isEmpty()
        assertThat(directory.requests).isEmpty()
        // The limits themselves are allowed.
        val most = (2..2001).map { row(it, pruefer = "", namen = "Name $it") }
        assertThat(
            katalogImport.confirm(PRUEFUNGSAMT, most.map { ShownRow(it, listOf("created")) }),
        ).isEqualTo(imported(created = 2000))
    }

    // ---------- Files and permissions ----------

    @Test
    fun `a file that is no list is answered with its error`() {
        files.error = ImportFileError.TooManyRows

        assertThat(katalogImport.check(PRUEFUNGSAMT, ByteArray(0)))
            .isEqualTo(ImportCheck.Unreadable(ImportFileError.TooManyRows))
        assertThat(directory.requests).isEmpty()
    }

    @Test
    fun `only the Pruefungsamt imports, and for nobody else a file is read`() {
        files.rows = listOf(row(2))
        val shown = listOf(ShownRow(row(2), listOf("created")))

        listOf(PRUEFER, STUDENT).forEach {
            assertThat(katalogImport.allowed(it)).isFalse()
            assertThat(katalogImport.check(it, ByteArray(0))).isEqualTo(ImportCheck.NotAllowed)
            assertThat(katalogImport.confirm(it, shown)).isEqualTo(ImportConfirmation.NotAllowed)
            // Also not with rows that are invalid.
            assertThat(katalogImport.confirm(it, emptyList()))
                .isEqualTo(ImportConfirmation.NotAllowed)
        }

        assertThat(files.reads).isZero()
        assertThat(directory.requests).isEmpty()
        assertThat(stored()).isEmpty()
        assertThat(katalogImport.allowed(PRUEFUNGSAMT)).isTrue()
    }

    // ---------- Helpers ----------

    /** The outcomes that the preview of these rows shows. */
    private fun check(vararg rows: ImportRow): List<RowOutcome> {
        files.rows = rows.toList()
        val checked = katalogImport.check(PRUEFUNGSAMT, ByteArray(0)) as ImportCheck.Checked
        assertThat(checked.preview.rows.map { it.row }).containsExactly(*rows)
        return checked.preview.rows.map { it.outcome }
    }

    private fun confirm(vararg shown: Pair<ImportRow, RowOutcome>): ImportConfirmation =
        katalogImport.confirm(
            PRUEFUNGSAMT,
            shown.map { (row, outcome) ->
                ShownRow(row, outcome.shown)
            },
        )

    /** Preview and confirmation, as the pages do it. */
    private fun import(vararg rows: ImportRow): ImportConfirmation =
        confirm(*rows.zip(check(*rows)).toTypedArray())

    /** The confirmation of what the preview shows saves nothing. */
    private fun assertNotImported(vararg rows: ImportRow) {
        val before = snapshot()
        val confirmed = import(*rows)
        assertThat((confirmed as NotImported).differs).isFalse()
        assertThat(snapshot()).isEqualTo(before)
    }

    private fun imported(
        created: Int = 0,
        changed: Int = 0,
        rejected: Int = 0,
        unchanged: Int = 0,
        existing: Int = changed + unchanged,
    ) = Imported(ImportNumbers(created, changed, rejected, existing))

    private fun state(
        stammdaten: PruefungsblockStammdaten,
        version: Int,
    ) = PruefungsblockBewertungen(stammdaten, EventNummer(version))

    private fun store(
        id: PruefungsblockId,
        stammdaten: PruefungsblockStammdaten,
        vararg more: PruefungsblockEvent,
    ) {
        val events = listOf(PruefungsblockAngelegt(stammdaten)) + more
        check(
            repository.change(
                id,
                BY_HAND,
            ) { ActionOutcome.Accepted(events) } is ActionOutcome.Accepted,
        )
    }

    private fun changeByHand(
        id: PruefungsblockId,
        before: PruefungsblockStammdaten,
        after: PruefungsblockStammdaten,
    ) {
        val events = listOf(PruefungsblockStammdatenGeaendert(before, after))
        check(
            repository.change(
                id,
                BY_HAND,
            ) { ActionOutcome.Accepted(events) } is ActionOutcome.Accepted,
        )
    }

    /** The Stammdaten of all Pruefungsbloecke that are not removed. */
    private fun stored(): Map<PruefungsblockId, PruefungsblockStammdaten> =
        ids("SELECT id FROM pruefungsblock").associateWith { repository.find(it)!!.stammdaten }

    private fun snapshot(): List<String> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
        ).flatMap { query("SELECT '$it ' || t::text FROM $it t ORDER BY 1") }

    private fun ids(sql: String) = query(sql).map { PruefungsblockId.of(it)!! }

    private fun query(sql: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(sql).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    private companion object {
        val database = TestDatabase().ready()
    }
}

/** Returns the rows of the test instead of reading a file, and counts how often it is asked. */
private class RowsAsFile : ImportFileReader {
    var rows: List<ImportRow> = emptyList()
    var error: ImportFileError? = null
    var reads = 0

    override fun read(file: ByteArray): ImportFile {
        reads++
        return error?.let { ImportFile.Unreadable(it) } ?: ImportFile.Rows(rows)
    }
}

/**
 * A Benutzerverzeichnis whose people can change, and that remembers the Kennungen of every
 * request. The import must ask for many people at once.
 */
private class ChangingDirectory(
    private val initial: List<Benutzer>,
) : BenutzerDirectory {
    private val people = initial.associateBy { it.kennung }.toMutableMap()
    val requests = mutableListOf<Set<String>>()

    fun replace(benutzer: Benutzer) {
        people[benutzer.kennung] = benutzer
    }

    fun remove(kennung: Benutzerkennung) {
        people.remove(kennung)
    }

    fun reset() {
        people.clear()
        people += initial.associateBy { it.kennung }
        requests.clear()
    }

    override fun find(kennung: Benutzerkennung) = error("One request per person")

    override fun findMany(kennungen: Set<Benutzerkennung>): Map<Benutzerkennung, Benutzer> {
        requests += kennungen.map { it.value }.toSet()
        return people.filterKeys { it in kennungen }
    }

    override fun findStudenten(matrikelnummern: Set<Matrikelnummer>) =
        throw UnsupportedOperationException()

    override fun searchPruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ) = throw UnsupportedOperationException()

    override fun searchStudenten(
        words: List<String>,
        limit: Int,
    ) = throw UnsupportedOperationException()
}
