package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import sigma.TestDatabase
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.application.UploadErrorKind.BEWERTUNG_DECIMALS
import sigma.application.UploadErrorKind.BEWERTUNG_INVALID
import sigma.application.UploadErrorKind.BEWERTUNG_OTHER_ART
import sigma.application.UploadErrorKind.DATE_FORMAT
import sigma.application.UploadErrorKind.ERROR_VALUE
import sigma.application.UploadErrorKind.FORMULA_WITHOUT_VALUE
import sigma.application.UploadErrorKind.MATRIKELNUMMER_DECIMALS
import sigma.application.UploadErrorKind.MATRIKELNUMMER_INVALID
import sigma.application.UploadErrorKind.MATRIKELNUMMER_TWICE
import sigma.application.UploadErrorKind.MATRIKELNUMMER_UNKNOWN
import sigma.application.UploadErrorKind.MISSING
import sigma.application.UploadErrorKind.NAME_INVISIBLE
import sigma.application.UploadErrorKind.NAME_TOO_LONG
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungChange
import sigma.domain.BewertungEingetragen
import sigma.domain.HochgeladeneBewertung
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadColumn.BEWERTUNG
import sigma.domain.UploadColumn.MATRIKELNUMMER
import sigma.domain.UploadColumn.NACHNAME
import sigma.domain.UploadColumn.VORNAME
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.domain.UploadRow
import sigma.execute
import sigma.kennung
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import sigma.ports.UploadFileReader
import sigma.pruefungsblockId
import sigma.studiengangIds
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)

/** Assigned to both Pruefungsbloecke of the tests. */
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
private val KLAUSUR_ID = pruefungsblockId(1)
private val PROJEKT_ID = pruefungsblockId(2)
private val KLAUSUR =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf("Analysis", "Mathematik 1"),
        pruefer = setOf(kennung("tfischer")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B"),
    )
private val PROJEKT = KLAUSUR.copy(namen = listOf("Projekt"), art = BewertungArt.UNBENOTET)

/** A cell of a row: `null` is an empty cell, a text or a number its text. */
private fun cell(value: Any?): UploadCell =
    when (value) {
        null -> UploadCell.Text("")
        is UploadCell -> value
        else -> UploadCell.Text("$value")
    }

/** A row of a file. Without other values it is Anna Müller, whom the Benutzerverzeichnis knows. */
private fun row(
    number: Int,
    matrikelnummer: Any? = "100001",
    vorname: Any? = "Anna",
    nachname: Any? = "Müller",
    bewertung: Any? = "1,3",
) = UploadRow(number, cell(matrikelnummer), cell(vorname), cell(nachname), cell(bewertung))

private fun lefevre(
    number: Int,
    bewertung: Any? = "2,0",
) = row(number, "100002", "René", "Lefèvre", bewertung)

private fun error(
    kind: UploadErrorKind,
    column: UploadColumn,
    text: String = "",
    row: Int? = null,
) = UploadRowError(kind, column, text, row)

/**
 * The rules for a file with Bewertungen (user story U8), without the server and without Excel:
 * the rows are those that a file would contain. The Benutzerverzeichnis is the one of the tests
 * (`benutzer.csv`).
 */
class BewertungUploadTest {
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val directory = CountingDirectory(JooqBenutzerDirectory(database.asApplication()))
    private val files = RowsAsUpload()
    private val upload = BewertungUpload(files, repository, directory)

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung",
        )
        execute(database.asMigration(), "UPDATE benutzer SET aktiv = true")
        store(KLAUSUR_ID, PruefungsblockAngelegt(KLAUSUR))
        store(PROJEKT_ID, PruefungsblockAngelegt(PROJEKT))
    }

    // ---------- A file without errors ----------

    @Test
    fun `a file without errors is accepted with every row and the person of each`() {
        val accepted =
            accepted(row(2), lefevre(4, "krank"), row(7, "100005", "Jörg", "Groß", "5.0"))

        assertThat(accepted.target.id).isEqualTo(KLAUSUR_ID)
        assertThat(accepted.target.stammdaten).isEqualTo(KLAUSUR)
        assertThat(accepted.target.abgeschlossen).isFalse()
        assertThat(accepted.rows).containsExactly(
            checked(2, "100001", Bewertung.NOTE_1_3, "Anna", "Müller", "amueller"),
            checked(4, "100002", Bewertung.KRANK, "René", "Lefèvre", "rlefevre"),
            checked(7, "100005", Bewertung.NOTE_5_0, "Jörg", "Groß", "jgross"),
        )
        assertThat(accepted.rows.map { it.eintrag.nameImVerzeichnis }).containsExactly(
            PersonName("Anna", "Müller"),
            PersonName("René", "Lefèvre"),
            PersonName("Jörg", "Groß"),
        )
    }

    @ParameterizedTest
    @EnumSource(BewertungArt::class)
    fun `every Bewertung of the Art is accepted in its notation, the others are errors`(
        art: BewertungArt,
    ) {
        val id = if (art == BewertungArt.BENOTET) KLAUSUR_ID else PROJEKT_ID
        val (allowed, others) = Bewertung.entries.partition { art in it.arten }
        val people = (100001..100016).map { "$it" }

        allowed.forEach {
            files.rows = listOf(row(2, bewertung = it.notation))
            val accepted = upload.check(PRUEFER, id, FILE) as UploadCheck.Accepted
            assertThat(
                accepted.preview.rows
                    .single()
                    .eintrag.bewertung,
            ).isEqualTo(it)
        }
        files.rows =
            others.mapIndexed { index, bewertung ->
                row(index + 2, people[index], bewertung = bewertung.notation)
            }
        val rejected = upload.check(PRUEFER, id, FILE) as UploadCheck.Rejected

        assertThat(rejected.rows.map { it.errors }).containsExactlyElementsOf(
            others.map { listOf(error(BEWERTUNG_OTHER_ART, BEWERTUNG, it.notation)) },
        )
        // Requirements, section 5.
        val expected = if (art == BewertungArt.BENOTET) 16 else 5
        assertThat(allowed).hasSize(expected)
        assertThat(allowed.map { it.notation })
            .contains("krank", "fehlt", "taeuschung")
            .contains(if (art == BewertungArt.BENOTET) "4,7" else "nicht bestanden")
    }

    @Test
    fun `a Bewertung is read as people write it`() {
        val accepted =
            accepted(
                row(2, bewertung = "1.3"),
                lefevre(3, "2"),
                row(4, "100003", "Karl-Heinz", "Schmidt-Schulz", "3,70"),
                row(5, "100004", "Maria Luisa", "Weber", "Täuschung"),
                row(6, "100005", "Jörg", "Groß", "FEHLT"),
            )

        assertThat(accepted.rows.map { it.eintrag.bewertung }).containsExactly(
            Bewertung.NOTE_1_3,
            Bewertung.NOTE_2_0,
            Bewertung.NOTE_3_7,
            Bewertung.TAEUSCHUNG,
            Bewertung.FEHLT,
        )
    }

    @Test
    fun `a student who is not active any more gets a Bewertung`() {
        execute(
            database.asMigration(),
            "UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'",
        )

        val accepted = accepted(row(2))

        assertThat(
            accepted.rows
                .single()
                .eintrag.nameImVerzeichnis,
        ).isEqualTo(person("amueller").name)
    }

    // ---------- The errors of the requirements, section 4.3 ----------

    @Test
    fun `an unknown Matrikelnummer rejects the file, the rows with a known one have no error`() {
        val rejected = rejected(row(2), row(3, "999999", "Erika", "Muster", "2,0"), lefevre(4))

        assertThat(rejected.rows).containsExactly(
            RejectedRow(
                number = 3,
                matrikelnummer = "999999",
                vorname = "Erika",
                nachname = "Muster",
                bewertung = "2,0",
                errors = listOf(error(MATRIKELNUMMER_UNKNOWN, MATRIKELNUMMER, "999999")),
            ),
        )
        assertThat(rejected.noKnownMatrikelnummer).isFalse()
        assertThat(rejected.deviations).isEmpty()
        assertThat(rejected.target.id).isEqualTo(KLAUSUR_ID)
    }

    @Test
    fun `a file without any known Matrikelnummer says so`() {
        val rejected =
            rejected(
                row(2, "999998", "Erika", "Muster"),
                row(3, "999999", "Max", "Muster"),
                // Not looked up at all.
                row(4, "12a"),
            )

        assertThat(rejected.rows.map { it.number }).containsExactly(2, 3, 4)
        assertThat(rejected.noKnownMatrikelnummer).isTrue()
    }

    @Test
    fun `a known Matrikelnummer in a row with another error still counts as known`() {
        val rejected = rejected(row(2, bewertung = "6"), row(3, "999999", "Erika", "Muster"))

        assertThat(rejected.noKnownMatrikelnummer).isFalse()
    }

    @Test
    fun `a Matrikelnummer that occurs again is an error of the later row`() {
        val rejected =
            rejected(
                row(2),
                lefevre(3),
                row(5, bewertung = "2,0"),
                row(6),
                row(7, "999999", "Erika", "Muster"),
                row(8, "999999", "Erika", "Muster"),
            )

        assertThat(rejected.rows.map { it.number to it.errors }).containsExactly(
            5 to listOf(error(MATRIKELNUMMER_TWICE, MATRIKELNUMMER, "100001", row = 2)),
            6 to listOf(error(MATRIKELNUMMER_TWICE, MATRIKELNUMMER, "100001", row = 2)),
            7 to listOf(error(MATRIKELNUMMER_UNKNOWN, MATRIKELNUMMER, "999999")),
            8 to
                listOf(
                    error(MATRIKELNUMMER_TWICE, MATRIKELNUMMER, "999999", row = 7),
                    error(MATRIKELNUMMER_UNKNOWN, MATRIKELNUMMER, "999999"),
                ),
        )
    }

    @Test
    fun `an invalid Bewertung says what is wrong with it`() {
        val values =
            mapOf(
                "1,5" to BEWERTUNG_INVALID,
                "6" to BEWERTUNG_INVALID,
                "0,7" to BEWERTUNG_INVALID,
                "6,00" to BEWERTUNG_INVALID,
                "sehr gut" to BEWERTUNG_INVALID,
                "nb" to BEWERTUNG_INVALID,
                "WAHR" to BEWERTUNG_INVALID,
                "-1,3" to BEWERTUNG_INVALID,
                "1,3 " + "x".repeat(30) to BEWERTUNG_INVALID,
                "1,34" to BEWERTUNG_DECIMALS,
                "1.2999999999999998" to BEWERTUNG_DECIMALS,
                "2,05" to BEWERTUNG_DECIMALS,
                "1,300001" to BEWERTUNG_DECIMALS,
                "1,3333333333333333333333333" to BEWERTUNG_DECIMALS,
                "bestanden" to BEWERTUNG_OTHER_ART,
                "Nicht  Bestanden" to BEWERTUNG_OTHER_ART,
            )

        values.forEach { (text, kind) ->
            val rejected = rejected(row(2, bewertung = text))

            assertThat(rejected.rows.single().errors)
                .describedAs(text)
                .containsExactly(error(kind, BEWERTUNG, text))
            assertThat(rejected.rows.single().bewertung).isEqualTo(text)
        }
    }

    @Test
    fun `a Note is an error for an unbenoteter Pruefungsblock, also with too many decimals`() {
        files.rows =
            listOf(
                row(2, bewertung = "1,3"),
                lefevre(3, "1,34"),
                row(4, "100005", "Jörg", "Groß", "1,5"),
            )

        val rejected = upload.check(PRUEFER, PROJEKT_ID, FILE) as UploadCheck.Rejected

        assertThat(rejected.rows.map { it.errors.first().kind })
            .containsExactly(BEWERTUNG_OTHER_ART, BEWERTUNG_DECIMALS, BEWERTUNG_INVALID)
    }

    @Test
    fun `every empty cell is an error, also Vorname and Nachname`() {
        val rejected =
            rejected(
                row(2, matrikelnummer = null),
                row(3, vorname = null),
                row(4, "100002", "René", null),
                row(5, "100003", "Karl-Heinz", "Schmidt-Schulz", null),
                row(6, null, null, null, "1,0"),
            )

        assertThat(rejected.rows.map { it.number to it.errors }).containsExactly(
            2 to listOf(error(MISSING, MATRIKELNUMMER)),
            3 to listOf(error(MISSING, VORNAME)),
            4 to listOf(error(MISSING, NACHNAME)),
            5 to listOf(error(MISSING, BEWERTUNG)),
            6 to
                listOf(
                    error(MISSING, MATRIKELNUMMER),
                    error(MISSING, VORNAME),
                    error(MISSING, NACHNAME),
                ),
        )
        assertThat(rejected.rows.first())
            .isEqualTo(RejectedRow(2, "", "Anna", "Müller", "1,3", rejected.rows.first().errors))
    }

    @Test
    fun `a file that has no rows is rejected with the reason of the reader`() {
        val errors =
            listOf(
                UploadFileError.MissingColumns(listOf(MATRIKELNUMMER, BEWERTUNG)),
                UploadFileError.DuplicateColumns(listOf(NACHNAME)),
                UploadFileError.NoRows,
                UploadFileError.NotXlsx,
                UploadFileError.OldExcel,
                UploadFileError.Encrypted,
                UploadFileError.UnpackedTooLarge,
                UploadFileError.TooManyRows,
                UploadFileError.TooMuchText,
            )

        errors.forEach {
            files.error = it
            val result = upload.check(PRUEFER, KLAUSUR_ID, FILE) as UploadCheck.Unreadable

            assertThat(result.error).isEqualTo(it)
            assertThat(result.target.stammdaten).isEqualTo(KLAUSUR)
        }
        assertThat(directory.requests).isEmpty()
    }

    // ---------- All errors at once ----------

    @Test
    fun `all errors of all rows appear at once, with the numbers of their rows`() {
        val rejected =
            rejected(
                row(2),
                row(3, "100001.5", "", "Lefèvre", "1,34"),
                lefevre(4, "bestanden"),
                emptyRow(7),
                row(9, "999999", "Erika", "Muster", UploadCell.Date),
                row(12, bewertung = "2,0"),
                row(13, "0815", "A\u200BB", "x".repeat(101), UploadCell.ErrorValue("#DIV/0!")),
            )

        assertThat(rejected.rows).containsExactly(
            RejectedRow(
                3,
                "100001.5",
                "",
                "Lefèvre",
                "1,34",
                listOf(
                    error(MATRIKELNUMMER_DECIMALS, MATRIKELNUMMER, "100001.5"),
                    error(MISSING, VORNAME),
                    error(BEWERTUNG_DECIMALS, BEWERTUNG, "1,34"),
                ),
            ),
            RejectedRow(
                4,
                "100002",
                "René",
                "Lefèvre",
                "bestanden",
                listOf(error(BEWERTUNG_OTHER_ART, BEWERTUNG, "bestanden")),
            ),
            RejectedRow(
                7,
                "",
                "",
                "",
                "",
                UploadColumn.entries.map { error(MISSING, it) },
            ),
            RejectedRow(
                9,
                "999999",
                "Erika",
                "Muster",
                "",
                listOf(
                    error(MATRIKELNUMMER_UNKNOWN, MATRIKELNUMMER, "999999"),
                    error(DATE_FORMAT, BEWERTUNG),
                ),
            ),
            RejectedRow(
                12,
                "100001",
                "Anna",
                "Müller",
                "2,0",
                listOf(error(MATRIKELNUMMER_TWICE, MATRIKELNUMMER, "100001", row = 2)),
            ),
            RejectedRow(
                13,
                "0815",
                "A\u200BB",
                "x".repeat(101),
                "#DIV/0!",
                listOf(
                    error(MATRIKELNUMMER_INVALID, MATRIKELNUMMER, "0815"),
                    error(NAME_INVISIBLE, VORNAME, "A\u200BB"),
                    error(NAME_TOO_LONG, NACHNAME, "x".repeat(101)),
                    error(ERROR_VALUE, BEWERTUNG, "#DIV/0!"),
                ),
            ),
        )
        assertThat(rejected.noKnownMatrikelnummer).isFalse()
    }

    // ---------- Cells ----------

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `a cell that is no text is an error in every column`(column: UploadColumn) {
        fun rowWith(
            number: Int,
            cell: UploadCell,
        ): UploadRow {
            val row = if (number == 2) row(2) else lefevre(number)
            return when (column) {
                MATRIKELNUMMER -> row.copy(matrikelnummer = cell)
                VORNAME -> row.copy(vorname = cell)
                NACHNAME -> row.copy(nachname = cell)
                BEWERTUNG -> row.copy(bewertung = cell)
            }
        }

        val rejected =
            rejected(
                rowWith(2, UploadCell.FormulaWithoutValue),
                rowWith(3, UploadCell.ErrorValue("#REF!")),
                // The same Matrikelnummer again is an error of its own.
                rowWith(4, UploadCell.Date).copy(matrikelnummer = cell("100003")).let {
                    if (column == MATRIKELNUMMER) rowWith(4, UploadCell.Date) else it
                },
            )

        assertThat(rejected.rows.map { it.errors }).containsExactly(
            listOf(error(FORMULA_WITHOUT_VALUE, column)),
            listOf(error(ERROR_VALUE, column, "#REF!")),
            listOf(error(DATE_FORMAT, column)),
        )
        val shown =
            rejected.rows.map {
                UploadRow(
                    it.number,
                    cell(it.matrikelnummer),
                    cell(it.vorname),
                    cell(it.nachname),
                    cell(it.bewertung),
                ).cell(column)
            }
        assertThat(shown).containsExactly(cell(""), cell("#REF!"), cell(""))
    }

    @Test
    fun `an invalid Matrikelnummer says what is wrong with it`() {
        val values =
            mapOf(
                "100001.5" to MATRIKELNUMMER_DECIMALS,
                "100001,5" to MATRIKELNUMMER_DECIMALS,
                "100001.0" to MATRIKELNUMMER_DECIMALS,
                "12a" to MATRIKELNUMMER_INVALID,
                "0100001" to MATRIKELNUMMER_INVALID,
                "0" to MATRIKELNUMMER_INVALID,
                "-100001" to MATRIKELNUMMER_INVALID,
                "1.0E+20" to MATRIKELNUMMER_INVALID,
                "100 001" to MATRIKELNUMMER_INVALID,
                "１００００１" to MATRIKELNUMMER_INVALID,
                // Excel keeps 15 digits of a number.
                "1234567890123456" to MATRIKELNUMMER_INVALID,
            )

        values.forEach { (text, kind) ->
            val rejected = rejected(row(2, matrikelnummer = text))

            assertThat(rejected.rows.single().errors)
                .describedAs(text)
                .containsExactly(error(kind, MATRIKELNUMMER, text))
        }
        // None of them is looked up.
        assertThat(directory.requests).isEmpty()
    }

    @Test
    fun `a Matrikelnummer with 15 digits is looked up`() {
        val rejected = rejected(row(2, matrikelnummer = "123456789012345"))

        assertThat(rejected.rows.single().errors)
            .containsExactly(error(MATRIKELNUMMER_UNKNOWN, MATRIKELNUMMER, "123456789012345"))
        assertThat(directory.requests).containsExactly(setOf("123456789012345"))
    }

    // ---------- Names ----------

    @Test
    fun `a name has at most 100 characters and no invisible ones`() {
        // Two Chars each, which count as one character.
        val long = "😀".repeat(100)
        val accepted = accepted(row(2, vorname = long, nachname = "y".repeat(100)))
        val rejected =
            rejected(
                row(2, vorname = "$long!"),
                lefevre(3).copy(nachname = cell("y".repeat(101))),
                row(4, "100003", "Karl\u00ADHeinz", "Schmidt-Schulz"),
                row(5, "100004", "Maria Luisa", "Weber\u0007"),
                row(6, "100005", "Jörg\u202E", "Groß"),
                row(7, "100006", "Ayşe", "\u3164"),
            )

        assertThat(
            accepted.rows
                .single()
                .eintrag.nameInDatei.vorname,
        ).isEqualTo(long)
        assertThat(
            accepted.rows
                .single()
                .eintrag.nameDeviates,
        ).isTrue()
        assertThat(rejected.rows.map { it.errors.map { error -> error.kind to error.column } })
            .containsExactly(
                listOf(NAME_TOO_LONG to VORNAME),
                listOf(NAME_TOO_LONG to NACHNAME),
                listOf(NAME_INVISIBLE to VORNAME),
                listOf(NAME_INVISIBLE to NACHNAME),
                listOf(NAME_INVISIBLE to VORNAME),
                listOf(NAME_INVISIBLE to NACHNAME),
            )
        // A name with an error is not compared.
        assertThat(rejected.deviations).isEmpty()
    }

    @Test
    fun `names that are too long are rejected at once, because nobody normalizes them`() {
        // Marks in an order that normalizing would have to sort.
        val name = "a" + "\u0301\u0323".repeat(15_000)
        val rows =
            (0 until 30).map { row(it + 2, "${100001 + it % 16}", vorname = name, nachname = name) }

        val rejected =
            assertTimeoutPreemptively(
                Duration.ofSeconds(10),
                ThrowingSupplier { rejected(*rows.toTypedArray()) },
            )

        assertThat(rejected.rows).hasSize(30)
        assertThat(
            rejected.rows
                .first()
                .errors
                .map { it.kind },
        ).containsExactly(NAME_TOO_LONG, NAME_TOO_LONG)
        assertThat(rejected.deviations).isEmpty()
    }

    // ---------- Namensabgleich ----------

    @Test
    fun `a name that does not fit the Matrikelnummer is marked in a file without errors`() {
        val accepted =
            accepted(
                // Another person.
                row(2, "100001", "René", "Lefèvre"),
                // Spellings that are no Abweichung.
                row(3, "100002", "Rene", "LEFEVRE"),
                row(4, "100003", "K.-H.", "Schmidt Schulz"),
                row(5, "100004", "Weber", "Maria"),
                row(6, "100005", "Joerg", "Gross"),
                // A part of a double surname is an Abweichung.
                row(7, "100008", "Lars", "Berg"),
            )

        assertThat(accepted.rows.map { it.number to it.eintrag.nameDeviates }).containsExactly(
            2 to true,
            3 to false,
            4 to false,
            5 to false,
            6 to false,
            7 to true,
        )
        assertThat(
            accepted.rows
                .first()
                .eintrag.nameImVerzeichnis,
        ).isEqualTo(person("amueller").name)
        assertThat(
            accepted.rows
                .first()
                .eintrag.nameInDatei,
        ).isEqualTo(PersonName("René", "Lefèvre"))
        assertThat(accepted.deviations.map { it.number }).containsExactly(2, 7)
    }

    @Test
    fun `a rejected file names the rows whose name does not fit, with both names`() {
        val rejected =
            rejected(
                // No error, but another name.
                row(2, "100001", "Emma", "Maier"),
                // An error in another column, and another name.
                row(3, "100002", "Rene", "Lefevre-Lang", "6"),
                // An error, and the name fits.
                row(4, "100003", "Karlheinz", "Schmidt-Schulz", "6"),
                // Nobody to compare with.
                row(5, "999999", "Erika", "Muster"),
                // The second row of a Matrikelnummer is compared as well.
                row(6, "100001", "Anna", "Mueller"),
                row(7, "100001", "Hanna", "Müller"),
            )

        assertThat(rejected.rows.map { it.number }).containsExactly(3, 4, 5, 6, 7)
        assertThat(rejected.deviations).containsExactly(
            deviation(2, "100001", "Emma", "Maier", "amueller"),
            deviation(3, "100002", "Rene", "Lefevre-Lang", "rlefevre"),
            deviation(7, "100001", "Hanna", "Müller", "amueller"),
        )
        assertThat(
            rejected.deviations
                .first()
                .student.nachname,
        ).isEqualTo("Müller")
    }

    // ---------- Benutzerverzeichnis ----------

    @Test
    fun `the Benutzerverzeichnis is asked once for all rows of a file`() {
        val rows =
            (0 until 16).map { row(it + 2, "${100001 + it}") } +
                (0 until 500).map { row(it + 20, "${200000 + it}") } +
                row(600, "100001") + row(601, "12a")

        val rejected = rejected(*rows.toTypedArray())

        assertThat(rejected.rows).hasSize(502)
        assertThat(directory.requests).hasSize(1)
        assertThat(directory.requests.single()).hasSize(516).doesNotContain("12a")
    }

    @Test
    fun `a file without a valid Matrikelnummer does not ask the Benutzerverzeichnis`() {
        val rejected = rejected(row(2, matrikelnummer = null), row(3, matrikelnummer = "x"))

        assertThat(rejected.noKnownMatrikelnummer).isTrue()
        assertThat(directory.requests).isEmpty()
    }

    // ---------- Permissions and Abschluss ----------

    @Test
    fun `an assigned Pruefer and the Pruefungsamt may upload`() {
        files.rows = listOf(row(2))

        listOf(PRUEFER, PRUEFUNGSAMT).forEach {
            val target = upload.find(it, KLAUSUR_ID)

            assertThat(target?.id).isEqualTo(KLAUSUR_ID)
            assertThat(target?.stammdaten).isEqualTo(KLAUSUR)
            assertThat(target?.abgeschlossen).isFalse()
            assertThat(
                upload.check(it, KLAUSUR_ID, FILE),
            ).isInstanceOf(UploadCheck.Accepted::class.java)
        }
        assertThat(files.reads).isEqualTo(2)
    }

    @Test
    fun `a student and a Pruefer who is not assigned find nothing, and no file is read`() {
        files.rows = listOf(row(2))

        listOf(STUDENT, OTHER_PRUEFER).forEach {
            assertThat(upload.find(it, KLAUSUR_ID)).isNull()
            assertThat(upload.check(it, KLAUSUR_ID, FILE)).isEqualTo(UploadCheck.NotFound)
        }
        assertThat(files.reads).isZero()
        assertThat(directory.requests).isEmpty()
    }

    @Test
    fun `a Pruefer who was assigned once finds nothing any more`() {
        files.rows = listOf(row(2))
        val without = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        store(KLAUSUR_ID, sigma.domain.PruefungsblockStammdatenGeaendert(KLAUSUR, without))

        assertThat(upload.find(PRUEFER, KLAUSUR_ID)).isNull()
        assertThat(upload.check(PRUEFER, KLAUSUR_ID, FILE)).isEqualTo(UploadCheck.NotFound)
        assertThat(upload.find(OTHER_PRUEFER, KLAUSUR_ID)?.stammdaten).isEqualTo(without)
        assertThat(files.reads).isZero()
    }

    @Test
    fun `an unknown and a removed Pruefungsblock look like a missing permission`() {
        files.rows = listOf(row(2))
        store(PROJEKT_ID, PruefungsblockEntfernt(PROJEKT))

        listOf(pruefungsblockId(99), PROJEKT_ID).forEach { id ->
            listOf(PRUEFER, PRUEFUNGSAMT, STUDENT).forEach {
                assertThat(upload.find(it, id)).isNull()
                assertThat(upload.check(it, id, FILE)).isEqualTo(UploadCheck.NotFound)
            }
        }
        assertThat(files.reads).isZero()
    }

    @Test
    fun `after the Abschluss nobody uploads, and no file is read`() {
        files.rows = listOf(row(2))
        store(
            KLAUSUR_ID,
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
            PruefungsblockAbgeschlossen(1),
        )

        listOf(PRUEFER, PRUEFUNGSAMT).forEach {
            val result = upload.check(it, KLAUSUR_ID, FILE) as UploadCheck.Abgeschlossen

            assertThat(result.target.abgeschlossen).isTrue()
            assertThat(result.target.stammdaten).isEqualTo(KLAUSUR)
            assertThat(upload.find(it, KLAUSUR_ID)?.abgeschlossen).isTrue()
        }
        // The missing permission comes first.
        assertThat(upload.check(OTHER_PRUEFER, KLAUSUR_ID, FILE)).isEqualTo(UploadCheck.NotFound)
        assertThat(files.reads).isZero()
        assertThat(directory.requests).isEmpty()
    }

    @Test
    fun `a Pruefungsblock with Bewertungen that is not abgeschlossen takes a file`() {
        store(KLAUSUR_ID, BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0))

        assertThat(accepted(row(2)).target.abgeschlossen).isFalse()
    }

    @Test
    fun `checking a file saves nothing`() {
        val before = snapshot()

        accepted(row(2))
        rejected(row(2, bewertung = "6"))
        files.error = UploadFileError.NoRows
        upload.check(PRUEFER, KLAUSUR_ID, FILE)

        assertThat(snapshot()).isEqualTo(before)
    }

    @Test
    fun `nothing of a file appears when a result is written as text`() {
        val secret = "Geheim"
        val rejected =
            rejected(row(2, "999999", secret, secret, "1,34"), row(3, "100001", secret, secret))
        val accepted = accepted(row(2, "100001", secret, secret))

        val texts =
            listOf(
                rejected.rows,
                rejected.deviations,
                rejected.rows.map { it.errors },
                accepted.rows,
            )
        assertThat(texts.joinToString())
            .doesNotContain(secret, "999999", "100001", "1,34", "Müller")
            .contains("RejectedRow(2)", "NameDeviation(3)", "PreviewedRow(2)")
            .contains("UploadRowError(BEWERTUNG_DECIMALS, BEWERTUNG)")
    }

    // ---------- Helpers ----------

    /** What checking a file with these [rows] gives, for an assigned Pruefer. */
    private fun check(vararg rows: UploadRow): UploadCheck {
        files.error = null
        files.rows = rows.toList()
        return upload.check(PRUEFER, KLAUSUR_ID, FILE)
    }

    private fun accepted(vararg rows: UploadRow) = (check(*rows) as UploadCheck.Accepted).preview

    private fun rejected(vararg rows: UploadRow) = check(*rows) as UploadCheck.Rejected

    private fun emptyRow(number: Int) = row(number, null, null, null, null)

    private fun checked(
        number: Int,
        matrikelnummer: String,
        bewertung: Bewertung,
        vorname: String,
        nachname: String,
        kennung: String,
    ) = PreviewedRow(
        number,
        HochgeladeneBewertung(
            matrikelnummer(matrikelnummer),
            bewertung,
            nameInDatei = PersonName(vorname, nachname),
            nameImVerzeichnis = person(kennung).name,
        ),
        BewertungChange.New,
    )

    private fun deviation(
        row: Int,
        matrikelnummer: String,
        vorname: String,
        nachname: String,
        kennung: String,
    ) = NameDeviation(row, matrikelnummer(matrikelnummer), vorname, nachname, person(kennung))

    private fun person(kennung: String): Benutzer =
        checkNotNull(JooqBenutzerDirectory(database.asApplication()).find(kennung(kennung)))

    private fun store(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun snapshot(): List<String> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "bewertung",
        ).flatMap { table ->
            database.asApplication().connection.use { connection ->
                connection
                    .createStatement()
                    .executeQuery("SELECT '$table ' || t::text FROM $table t ORDER BY 1")
                    .use { generateSequence { if (it.next()) it.getString(1) else null }.toList() }
            }
        }

    private companion object {
        val database = TestDatabase().withBenutzer()

        /** The reader of the tests does not look at it. */
        val FILE = ByteArray(0)
    }
}

/** Returns the rows of the test instead of reading a file, and counts how often it is asked. */
private class RowsAsUpload : UploadFileReader {
    var rows: List<UploadRow> = emptyList()
    var error: UploadFileError? = null
    var reads = 0

    override fun read(file: ByteArray): UploadFile {
        reads++
        return error?.let { UploadFile.Unreadable(it) } ?: UploadFile.Rows(rows)
    }
}

/** Remembers the Matrikelnummern of every request for students. Nothing else may be asked. */
private class CountingDirectory(
    private val directory: BenutzerDirectory,
) : BenutzerDirectory {
    val requests = mutableListOf<Set<String>>()

    override fun find(kennung: Benutzerkennung) = error("The upload only asks for students")

    override fun findMany(kennungen: Set<Benutzerkennung>) =
        error("The upload only asks for students")

    override fun findStudenten(
        matrikelnummern: Set<Matrikelnummer>,
    ): Map<Matrikelnummer, Benutzer> {
        requests += matrikelnummern.map { it.value }.toSet()
        return directory.findStudenten(matrikelnummern)
    }

    override fun searchPruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ) = error("The upload only asks for students")

    override fun searchStudenten(
        words: List<String>,
        limit: Int,
    ) = error("The upload only asks for Matrikelnummern")
}
