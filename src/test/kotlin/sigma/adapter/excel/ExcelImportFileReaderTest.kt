package sigma.adapter.excel

import org.apache.poi.xssf.usermodel.XSSFWorkbookType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.Formula
import sigma.IMPORT_HEADERS
import sigma.domain.ImportColumn
import sigma.domain.ImportFile
import sigma.domain.ImportFileError
import sigma.domain.ImportRow
import sigma.entry
import sigma.importList
import sigma.inlineCell
import sigma.rawXlsx
import sigma.styleWithOwnFormat
import sigma.unzip
import sigma.withEntries
import sigma.xlsx
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private const val ID = "0b0e7a52-5d3c-4f0e-9a51-2f6f1c1d0a01"
private val ROW =
    listOf(ID, "26.01.2027", "08:00", "Algebra|Analysis", "tfischer", "benotet", "AI-B")

/** The first row of a workbook that is written as text. */
private val HEADERS = "<row>${IMPORT_HEADERS.joinToString("", transform = ::inlineCell)}</row>"

/** Reading a list of Pruefungsbloecke that nobody has prepared to do harm. */
class ExcelImportFileReaderTest {
    private val reader = ExcelImportFileReader()

    // ---------- Format ----------

    @Test
    fun `reads the seven columns of every row as text`() {
        val file =
            importList(
                ROW,
                listOf(null, "27.01.2027", "10:30", "Compilerbau", null, "unbenotet", null),
            )

        assertThat(rows(file)).containsExactly(
            ImportRow(
                2,
                ID,
                "26.01.2027",
                "08:00",
                "Algebra|Analysis",
                "tfischer",
                "benotet",
                "AI-B",
            ),
            ImportRow(3, "", "27.01.2027", "10:30", "Compilerbau", "", "unbenotet", ""),
        )
    }

    @Test
    fun `the columns may have any order, and other columns are skipped`() {
        val headers =
            listOf("Bemerkung", "Art", "Namen", "Studiengänge", "ID", "Zuordnung", "Beginn") +
                listOf("Prüfer*innen", null, "Datum", "Datum alt")
        val values =
            listOf("stimmt", "benotet", "Algebra", "AI-B", ID, "sicher", "08:00") +
                listOf("tfischer", "zwischen", "26.01.2027", "01.01.2027")

        assertThat(rows(xlsx(listOf(headers, values)))).containsExactly(
            ImportRow(2, ID, "26.01.2027", "08:00", "Algebra", "tfischer", "benotet", "AI-B"),
        )
    }

    @Test
    fun `headers are read without regard to case and spaces at the edges`() {
        val headers =
            listOf("id", " DATUM ", "beginn\u00a0", "\tNamen", "PRÜFER*INNEN", "aRT") +
                // The umlaut as a letter and a combining mark.
                "Studienga\u0308nge"

        assertThat(rows(xlsx(listOf(headers, ROW)))).hasSize(1)
    }

    @Test
    fun `empty rows are skipped, and the numbers are those of Excel`() {
        val onlyOtherColumn = List(7) { null } + "Bemerkung ohne Prüfungsblock"
        val file =
            xlsx(
                listOf(
                    IMPORT_HEADERS + "Bemerkung",
                    emptyList(),
                    ROW,
                    List(7) { " " },
                    onlyOtherColumn,
                    emptyList(),
                    emptyList(),
                    // One value is enough for a row that counts.
                    listOf(null, null, null, "Compilerbau"),
                ),
            )

        assertThat(rows(file).map { it.number to it.namen })
            .containsExactly(3 to "Algebra|Analysis", 8 to "Compilerbau")
    }

    @Test
    fun `only the first sheet in the order of the workbook is read`() {
        val file =
            xlsx(listOf(listOf("Etwas anderes"), listOf("ohne Überschriften"))) { workbook ->
                val list = workbook.createSheet("Liste")
                list.createRow(0).apply {
                    IMPORT_HEADERS.forEachIndexed {
                        i,
                        header,
                        ->
                        createCell(i).setCellValue(header)
                    }
                }
                list.createRow(1).apply {
                    ROW.forEachIndexed { i, value -> createCell(i).setCellValue(value) }
                }
                // The sheet that was created second becomes the first one, and it is hidden.
                workbook.setSheetOrder("Liste", 0)
                workbook.setSheetHidden(0, true)
            }

        assertThat(rows(file).map { it.namen }).containsExactly("Algebra|Analysis")
    }

    // ---------- Cells ----------

    @Test
    fun `a date cell reads like a date as text, and its time does not count`() {
        val file =
            importList(
                listOf(null, LocalDate.of(2027, 1, 26), null, "A"),
                listOf(null, LocalDateTime.of(2027, 2, 3, 14, 45), null, "B"),
                listOf(null, "26.01.2027", null, "C"),
                listOf(null, " 3.2.2027 ", null, "D"),
            )

        assertThat(rows(file).map { it.datum })
            .containsExactly("26.01.2027", "03.02.2027", "26.01.2027", "3.2.2027")
    }

    @Test
    fun `a time cell reads like a time as text, with its seconds if it has any`() {
        val file =
            importList(
                listOf(null, null, LocalTime.of(8, 0), "A"),
                listOf(null, null, LocalTime.of(13, 30), "B"),
                listOf(null, null, "08:00", "C"),
                listOf(null, null, LocalTime.of(8, 0, 30), "D"),
                listOf(null, null, LocalTime.of(23, 59), "E"),
                listOf(null, null, LocalTime.of(0, 0), "F"),
            )

        assertThat(rows(file).map { it.beginn })
            .containsExactly("08:00", "13:30", "08:00", "08:00:30", "23:59", "00:00")
    }

    /** Excel stores a time as a fraction of a day, which is rarely exact. */
    @Test
    fun `a time that Excel has stored inexactly is rounded to the second`() {
        val file =
            xlsx(listOf(IMPORT_HEADERS, listOf(null, null, 0.3333333, "A"))) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).getCell(2)
                cell.cellStyle =
                    workbook.createCellStyle().apply {
                        dataFormat = workbook.createDataFormat().getFormat("hh:mm")
                    }
            }

        assertThat(rows(file).single().beginn).isEqualTo("08:00")
    }

    /**
     * Excel brings along formats for dates and times in Chinese, Japanese, Korean and Thai. A
     * file names them by their number only (ECMA-376, part 1, section 18.8.30).
     */
    @Test
    fun `a date and a time in a format that Excel brings along for another language are read`() {
        // 31 is a Chinese date with year, month and day, 32 a time with hours and minutes.
        val file =
            xlsx(
                listOf(
                    IMPORT_HEADERS,
                    listOf(null, 46413, 0.5, "A"),
                    listOf(null, 46413, 0.5, "B"),
                ),
            ) { workbook ->
                listOf(31 to 32, 58 to 76).forEachIndexed { i, (date, time) ->
                    val row = workbook.getSheetAt(0).getRow(i + 1)
                    row.getCell(1).cellStyle =
                        workbook.createCellStyle().apply { dataFormat = date.toShort() }
                    row.getCell(2).cellStyle =
                        workbook.createCellStyle().apply { dataFormat = time.toShort() }
                }
            }

        val rows = rows(file)

        assertThat(rows.map { it.datum }).containsExactly("26.01.2027", "26.01.2027")
        assertThat(rows.map { it.beginn }).containsExactly("12:00", "12:00")
    }

    /**
     * A format that the file defines itself can show the date of another calendar (ECMA-376,
     * part 1, section 18.8.31). What is read is the date that the cell holds.
     */
    @Test
    fun `a date and a time in a format of another calendar are read`() {
        // The Taiwanese and the Japanese calendar. A colour comes before the language.
        val formats =
            listOf(
                "[\$-404]e/m/d" to "[Red][\$-407]hh:mm",
                "[\$-411]ge.m.d" to "[\$-411]h\"時\"mm\"分\"",
            )
        val file =
            xlsx(
                listOf(
                    IMPORT_HEADERS,
                    listOf(null, 46413, 0.5, "A"),
                    listOf(null, 46413, 0.5, "B"),
                ),
            ) { workbook ->
                formats.forEachIndexed { i, (date, time) ->
                    val row = workbook.getSheetAt(0).getRow(i + 1)
                    row.getCell(1).cellStyle = workbook.styleWithOwnFormat(date)
                    row.getCell(2).cellStyle = workbook.styleWithOwnFormat(time)
                }
            }

        val rows = rows(file)

        assertThat(rows.map { it.datum }).containsExactly("26.01.2027", "26.01.2027")
        assertThat(rows.map { it.beginn }).containsExactly("12:00", "12:00")
    }

    @Test
    fun `a number is no Datum and no Beginn, whatever its format is`() {
        val file =
            importList(
                // Numbers without a format for dates.
                listOf(null, 46413, 0.5, "A"),
                // A time in the column for the Datum and a date in the column for the Beginn.
                listOf(null, LocalTime.of(8, 0), LocalDate.of(2027, 1, 26), "B"),
                listOf(null, null, LocalDateTime.of(2027, 1, 26, 8, 0), "C"),
            )

        val rows = rows(file)

        // As precise as Excel shows a number.
        assertThat(rows.map { it.datum }).containsExactly("46413", "0.333333333333333", "")
        assertThat(rows.map { it.beginn }).containsExactly("0.5", "46413", "46413.3333333333")
    }

    @Test
    fun `dates, numbers and truth values in other columns are written plainly`() {
        val file =
            importList(
                listOf(4711, null, null, LocalDate.of(2027, 1, 26), 1.5, true, false),
            )

        assertThat(rows(file).single())
            .isEqualTo(ImportRow(2, "4711", "", "", "46413", "1.5", "WAHR", "FALSCH"))
    }

    @Test
    fun `a formula gives the value that was calculated last`() {
        val file =
            importList(
                listOf(
                    null,
                    Formula("DATE(2027,1,26)", LocalDate.of(2027, 1, 26)),
                    Formula("TIME(8,0,0)", LocalTime.of(8, 0)),
                    Formula("\"Alge\"&\"bra\"", "Algebra"),
                    Formula("LOWER(\"TFISCHER\")", "tfischer"),
                    // Nothing is calculated here: the stored value counts, also a wrong one.
                    Formula("\"un\"&\"benotet\"", "benotet"),
                    Formula("1+1", 2),
                ),
            )

        assertThat(rows(file).single())
            .isEqualTo(
                ImportRow(2, "", "26.01.2027", "08:00", "Algebra", "tfischer", "benotet", "2"),
            )
    }

    @Test
    fun `a formula without a value makes the file unreadable, in every column`() {
        // Excel stores the value of every formula. A program that writes a file may leave it out.
        val calculated =
            importList(
                ROW,
                listOf(
                    Formula("LOWER(\"$ID\")", ID),
                    Formula("DATE(2027,1,27)", LocalDate.of(2027, 1, 27)),
                    Formula("TIME(8,0,0)", LocalTime.of(8, 0)),
                    Formula("\"Alge\"&\"bra\"", "Algebra"),
                    Formula("LOWER(\"TFISCHER\")", "tfischer"),
                    Formula("\"be\"&\"notet\"", "benotet"),
                    Formula("\"AI\"&\"-B\"", "AI-B"),
                ),
            )
        val sheet = "xl/worksheets/sheet1.xml"
        val formulas =
            Regex(
                "<f>[^<]*</f>",
            ).findAll(calculated.entry(sheet)).map { it.value }.toList()
        assertThat(formulas).hasSize(7)
        assertThat(rows(calculated)).hasSize(2)

        ImportColumn.entries.zip(formulas).forEach { (column, formula) ->
            val value = Regex("(${Regex.escape(formula)})<v>[^<]*</v>")
            val changed = calculated.entry(sheet).replace(value, "$1")
            assertThat(changed).contains("$formula</c>")

            // Otherwise the Beginn would read 00:00, and the Pruefungsblock would lose its
            // Pruefer, because their cell would be empty.
            assertThat(error(calculated.withEntries(sheet to changed.toByteArray())))
                .isEqualTo(ImportFileError.FormulaWithoutValue(3, column))
        }
    }

    @Test
    fun `a formula with an empty value that is no text has no value`() {
        // Some programs write every formula like this: without a type and with an empty value.
        val calculated =
            importList(
                listOf(
                    null,
                    "27.01.2027",
                    Formula("TIME(8,0,0)", LocalTime.of(8, 0)),
                    "Compilerbau",
                    null,
                    "benotet",
                    null,
                ),
            )
        val sheet = "xl/worksheets/sheet1.xml"
        val cell = Regex("""<c r="C2" t="n"( s="[0-9]+")><f>TIME\(8,0,0\)</f><v>[^<]*</v>""")
        val changed =
            calculated.entry(sheet).replace(cell, """<c r="C2"$1><f>TIME(8,0,0)</f><v></v>""")
        assertThat(changed).contains("<f>TIME(8,0,0)</f><v></v>")

        assertThat(rows(calculated).single().beginn).isEqualTo("08:00")
        assertThat(error(calculated.withEntries(sheet to changed.toByteArray())))
            .isEqualTo(ImportFileError.FormulaWithoutValue(2, ImportColumn.BEGINN))
    }

    @Test
    fun `a formula that was calculated to zero or to an empty text is read`() {
        val file =
            importList(
                listOf(
                    null,
                    "27.01.2027",
                    Formula("TIME(0,0,0)", LocalTime.MIDNIGHT),
                    "Compilerbau",
                    Formula("\"\"", ""),
                    "benotet",
                    Formula("1-1", 0),
                ),
            )
        assertThat(file.entry("xl/worksheets/sheet1.xml")).contains("<f>\"\"</f><v/>")

        assertThat(rows(file).single())
            .isEqualTo(ImportRow(2, "", "27.01.2027", "00:00", "Compilerbau", "", "benotet", "0"))
    }

    @Test
    fun `a formula without a value in another column or in the first row does not count`() {
        val calculated =
            xlsx(
                listOf(
                    IMPORT_HEADERS + Formula("\"Bemer\"&\"kung\"", "Bemerkung"),
                    ROW + Formula("1+1", 2),
                ),
            )
        val sheet = "xl/worksheets/sheet1.xml"
        val changed = calculated.entry(sheet).replace(Regex("(</f>)<v>[^<]*</v>"), "$1")
        assertThat(Regex("</f></c>").findAll(changed).toList()).hasSize(2)

        assertThat(rows(calculated.withEntries(sheet to changed.toByteArray()))).hasSize(1)
    }

    /**
     * An array formula stands in the first cell of its range only, together with the range. The
     * other cells of the range have nothing but their values.
     */
    @Test
    fun `a cell in the range of an array formula needs a value as well`() {
        val name = "<c r=\"D@\" t=\"inlineStr\"><is><t>Algebra</t></is></c>"
        val first =
            "<c r=\"E2\" t=\"str\"><f t=\"array\" ref=\"E2:E3\">A1:A2</f><v>tfischer</v></c>"

        fun file(second: String) =
            rawXlsx(
                HEADERS +
                    "<row r=\"2\">${name.replace("@", "2")}$first</row>" +
                    "<row r=\"3\">${name.replace("@", "3")}$second</row>" +
                    "<row r=\"4\">${name.replace("@", "4")}</row>",
            )

        // The row below the range has no cell for the Pruefer, and that is no error.
        assertThat(rows(file("<c r=\"E3\" t=\"str\"><v>amueller</v></c>")).map { it.pruefer })
            .containsExactly("tfischer", "amueller", "")
        // A text that was calculated to be empty is a value.
        assertThat(rows(file("<c r=\"E3\" t=\"str\"><v></v></c>")).map { it.pruefer })
            .containsExactly("tfischer", "", "")
        val withoutValue =
            listOf(
                "<c r=\"E3\"/>",
                "<c r=\"E3\" t=\"str\"/>",
                "<c r=\"E3\"><v></v></c>",
                // The file does not even have the cell.
                "",
            )
        withoutValue.forEach {
            assertThat(error(file(it)))
                .describedAs(it)
                .isEqualTo(ImportFileError.FormulaWithoutValue(3, ImportColumn.PRUEFER))
        }
    }

    @Test
    fun `the range of an array formula can span columns and start in the first row`() {
        val name = "<c r=\"D2\" t=\"inlineStr\"><is><t>Algebra</t></is></c>"
        val wide = "<c r=\"D2\" t=\"str\"><f t=\"array\" ref=\"D2:F2\">A1:C1</f><v>Algebra</v></c>"
        val header =
            "<c r=\"E1\" t=\"str\"><f t=\"array\" ref=\"E1:E2\">A1:A2</f>" +
                "<v>Pr\u00fcfer*innen</v></c>"
        val headers = HEADERS.replace(inlineCell("Pr\u00fcfer*innen"), header)
        assertThat(headers).isNotEqualTo(HEADERS)
        // Another column than the seven, and a formula for a single cell.
        val elsewhere =
            "<c r=\"H2\"><f t=\"array\" ref=\"H2:I3\">A1:B2</f><v>1</v></c>" +
                "<c r=\"I2\"/></row><row r=\"3\">${name.replace("2", "3")}<c r=\"H3\"/>"
        val single = "<c r=\"E2\" t=\"str\"><f t=\"array\" ref=\"E2\">A1</f><v>tfischer</v></c>"

        assertThat(error(rawXlsx("$HEADERS<row r=\"2\">$wide<c r=\"F2\"/></row>")))
            .isEqualTo(ImportFileError.FormulaWithoutValue(2, ImportColumn.PRUEFER))
        assertThat(error(rawXlsx("$headers<row r=\"2\">$name</row>")))
            .isEqualTo(ImportFileError.FormulaWithoutValue(2, ImportColumn.PRUEFER))
        assertThat(rows(rawXlsx("$HEADERS<row r=\"2\">$name$elsewhere</row>"))).hasSize(2)
        assertThat(rows(rawXlsx("$HEADERS<row r=\"2\">$name$single</row><row>$name</row>")))
            .hasSize(2)
    }

    @Test
    fun `a formula with an error gives the text of the error`() {
        val file =
            xlsx(listOf(IMPORT_HEADERS, listOf(null, null, null, "A"))) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).createCell(5)
                cell.cellFormula = "1/0"
                cell.setCellErrorValue(org.apache.poi.ss.usermodel.FormulaError.DIV0.code)
            }

        assertThat(rows(file).single().art).isEqualTo("#DIV/0!")
    }

    @Test
    fun `texts lose the spaces at their edges only`() {
        val file =
            importList(
                listOf(
                    " $ID\u00a0",
                    null,
                    null,
                    "  Algebra 1 | Analysis  ",
                    "\ttfischer , cdupont\n",
                ),
            )

        val row = rows(file).single()

        assertThat(row.id).isEqualTo(ID)
        assertThat(row.namen).isEqualTo("Algebra 1 | Analysis")
        assertThat(row.pruefer).isEqualTo("tfischer , cdupont")
    }

    // ---------- File errors ----------

    @ParameterizedTest
    @ValueSource(
        strings = [
            "ID",
            "Datum",
            "Beginn",
            "Namen",
            "Prüfer*innen",
            "Art",
            "Studiengänge",
        ],
    )
    fun `a missing column is named`(header: String) {
        val file = xlsx(listOf(IMPORT_HEADERS - header, ROW))

        val column = ImportColumn.entries.single { it.header == header }
        assertThat(error(file)).isEqualTo(ImportFileError.MissingColumns(listOf(column)))
    }

    @Test
    fun `several missing columns are named in the order of the story`() {
        val file = xlsx(listOf(listOf("Art", "Namen", "Kennungen", "Datum "), ROW))

        assertThat(error(file)).isEqualTo(
            ImportFileError.MissingColumns(
                listOf(
                    ImportColumn.ID,
                    ImportColumn.BEGINN,
                    ImportColumn.PRUEFER,
                    ImportColumn.STUDIENGAENGE,
                ),
            ),
        )
    }

    @Test
    fun `a sheet without a first row misses all columns`() {
        val empty = xlsx(emptyList())
        val headersInSecondRow = xlsx(listOf(emptyList(), IMPORT_HEADERS, ROW))

        listOf(empty, headersInSecondRow).forEach {
            assertThat(error(it))
                .isEqualTo(ImportFileError.MissingColumns(ImportColumn.entries.toList()))
        }
    }

    @Test
    fun `a column that occurs twice is named, also in another notation`() {
        val file = xlsx(listOf(IMPORT_HEADERS + listOf(" datum", "ART", "Art", "Bemerkung"), ROW))

        assertThat(error(file))
            .isEqualTo(
                ImportFileError.DuplicateColumns(listOf(ImportColumn.DATUM, ImportColumn.ART)),
            )
    }

    @Test
    fun `a file without rows is rejected`() {
        val onlyHeaders = importList()
        val onlyEmptyRows = importList(List(7) { "" }, List(7) { null } + "Bemerkung")

        listOf(onlyHeaders, onlyEmptyRows).forEach {
            assertThat(error(it)).isEqualTo(ImportFileError.NoRows)
        }
    }

    @Test
    fun `2000 rows are read and 2001 rows are rejected`() {
        fun file(count: Int) =
            importList(*Array(count) { listOf(null, "26.01.2027", "08:00", "Prüfung ${it + 1}") })

        val rows = rows(file(2000))
        assertThat(rows).hasSize(2000)
        assertThat(rows.last().number).isEqualTo(2001)
        assertThat(rows.last().namen).isEqualTo("Prüfung 2000")
        assertThat(error(file(2001))).isEqualTo(ImportFileError.TooManyRows)
    }

    @Test
    fun `empty rows do not count for the limit`() {
        val rows = List(4001) { if (it % 2 == 0) emptyList() else listOf(null, null, null, "P") }

        assertThat(rows(xlsx(listOf(IMPORT_HEADERS) + rows))).hasSize(2000)
    }

    @Test
    fun `a million characters are read, one more is rejected`() {
        val long = "a".repeat(1000)
        // The headers count as well.
        val last = long.drop(IMPORT_HEADERS.sumOf { it.length })

        fun file(last: String) =
            importList(
                *Array(999) { listOf(null, null, null, long) },
                listOf(null, null, null, last),
            )

        assertThat(rows(file(last))).hasSize(1000)
        assertThat(error(file(last + "b"))).isEqualTo(ImportFileError.TooMuchText)
    }

    @Test
    fun `text in other columns does not count for the limit, except in the first row`() {
        val long = "a".repeat(30_000)

        fun file(inFirstRow: Int) =
            xlsx(listOf(IMPORT_HEADERS + List(inFirstRow) { long }) + List(50) { ROW + long })

        assertThat(rows(file(inFirstRow = 33))).hasSize(50)
        assertThat(error(file(inFirstRow = 34))).isEqualTo(ImportFileError.TooMuchText)
    }

    /** `&`, `<`, `>` and quotation marks are written as references in XML, like `&amp;`. */
    @Test
    fun `texts may contain any number of characters that XML escapes`() {
        val names = List(2000) { "${"&".repeat(30)} $it" }
        val file =
            xlsx(
                listOf(IMPORT_HEADERS + "Bemerkung") +
                    names.map {
                        listOf(
                            null,
                            null,
                            null,
                            it,
                            null,
                            null,
                            null,
                            "<&>'\"$it".repeat(9),
                        )
                    },
            )
        assertThat(Regex("&(amp|lt|gt);").findAll(file.entry("xl/sharedStrings.xml")).count())
            .isGreaterThan(100_000)

        assertThat(rows(file).map { it.namen }).isEqualTo(names)
    }

    @Test
    fun `a part that consists of escaped characters is read`() {
        val list = "$HEADERS<row><c r=\"D2\" t=\"inlineStr\"><is><t>Algebra</t></is></c>"
        val files =
            listOf(
                // In a cell of another column, in a text that no cell uses and in a format.
                rawXlsx(
                    "$list<c r=\"H2\" t=\"inlineStr\"><is><t>${"&lt;".repeat(
                        1_000_000,
                    )}</t></is></c></row>",
                ),
                rawXlsx("$list</row>", strings = "<si><t>${"&amp;".repeat(800_000)}</t></si>"),
                rawXlsx("$list</row>", styles = listOf("&quot;".repeat(600_000))),
            )

        files.forEach { file ->
            assertThat(unzip(file).values.sumOf { it.size }).isGreaterThan(3_500_000)
            assertThat(rows(file).map { it.namen }).containsExactly("Algebra")
        }
    }

    @Test
    fun `the spaces at the edges of a text count for the limit`() {
        val spaces = " ".repeat(499)

        fun file(rows: Int) =
            importList(*Array(rows) { listOf(null, null, null, "${spaces}a$spaces") })

        assertThat(rows(file(rows = 1000)).map { it.namen }.distinct()).containsExactly("a")
        assertThat(error(file(rows = 1001))).isEqualTo(ImportFileError.TooMuchText)
    }

    @Test
    fun `cells of rows that turn out to be empty count for the limit`() {
        val spaces = " ".repeat(1000)

        fun file(empty: Int) = importList(*Array(empty) { listOf(null, null, null, spaces) }, ROW)

        assertThat(rows(file(empty = 999)).map { it.number }).containsExactly(1001)
        assertThat(error(file(empty = 1000))).isEqualTo(ImportFileError.TooMuchText)
    }

    @Test
    fun `a file with macros enabled and a template are no xlsx files`() {
        val xlsx = xlsx(listOf(IMPORT_HEADERS, ROW))
        val withMacros = xlsx(listOf(IMPORT_HEADERS, ROW), type = XSSFWorkbookType.XLSM)
        val types = "[Content_Types].xml"
        val workbook = "spreadsheetml.sheet.main+xml"
        assertThat(xlsx.entry(types)).contains(workbook)
        val template =
            xlsx.withEntries(
                types to
                    xlsx
                        .entry(types)
                        .replace(workbook, "spreadsheetml.template.main+xml")
                        .toByteArray(),
            )

        assertThat(rows(xlsx)).hasSize(1)
        assertThat(error(withMacros)).isEqualTo(ImportFileError.NotXlsx)
        assertThat(error(template)).isEqualTo(ImportFileError.NotXlsx)
    }

    // ---------- Files that other programs write ----------

    @Test
    fun `rows and cells without a reference follow the ones before them`() {
        val file =
            rawXlsx(
                HEADERS +
                    "<row r=\"5\"><c r=\"D5\" t=\"inlineStr\"><is><t>Algebra</t></is></c>" +
                    "${inlineCell("tfischer")}</row>" +
                    "<row>${inlineCell(ID)}</row>",
            )

        assertThat(rows(file).map { listOf(it.number, it.id, it.namen, it.pruefer) })
            .containsExactly(listOf(5, "", "Algebra", "tfischer"), listOf(6, ID, "", ""))
    }

    @Test
    fun `rows or cells that go back make the file unreadable`() {
        val name = "<c r=\"D2\" t=\"inlineStr\"><is><t>Algebra</t></is></c>"
        val art = "<c r=\"F2\" t=\"inlineStr\"><is><t>benotet</t></is></c>"
        assertThat(rows(rawXlsx("$HEADERS<row r=\"2\">$name$art</row><row r=\"3\">$name</row>")))
            .hasSize(2)
        val files =
            listOf(
                "<row r=\"3\">$name</row><row r=\"2\">$name</row>",
                "<row r=\"2\">$name</row><row r=\"2\">$name</row>",
                "<row r=\"2\">$art$name</row>",
                "<row r=\"2\">$name$name</row>",
                "<row r=\"1048577\">$name</row>",
                "<row r=\"2\"><c r=\"XFE2\"/></row>",
                "<row r=\"2\"><c r=\"2\"/></row>",
            )

        files.forEach {
            assertThat(error(rawXlsx(HEADERS + it)))
                .describedAs(it)
                .isEqualTo(ImportFileError.NotXlsx)
        }
    }

    @Test
    fun `a text with formatted sections is one text, without hints for the pronunciation`() {
        val sections =
            "<r><rPr><b/></rPr><t>Alge</t></r><r><t xml:space=\"preserve\">bra 1</t></r>" +
                "<rPh sb=\"0\" eb=\"1\"><t>NICHT</t></rPh><phoneticPr fontId=\"1\"/>"
        val file =
            rawXlsx(
                HEADERS +
                    "<row><c r=\"D2\" t=\"s\"><v>1</v></c>" +
                    "<c r=\"E2\" t=\"inlineStr\"><is>$sections</is></c></row>",
                strings = "<si><t>unbenutzt</t></si><si>$sections</si>",
            )

        assertThat(rows(file).map { it.namen to it.pruefer })
            .containsExactly("Algebra 1" to "Algebra 1")
    }

    @Test
    fun `a character that Excel has written as an escape is that character`() {
        val file =
            rawXlsx(
                HEADERS +
                    "<row><c r=\"D2\" t=\"s\"><v>0</v></c>" +
                    "<c r=\"E2\" t=\"inlineStr\"><is><t>a_x005F_x000A_b</t></is></c>" +
                    "<c r=\"F2\" t=\"str\"><f>A1</f><v>a_x0009_b</v></c></row>",
                strings = "<si><t>Algebra_x000A_Analysis</t></si>",
            )

        assertThat(rows(file).map { listOf(it.namen, it.pruefer, it.art) })
            .containsExactly(listOf("Algebra\nAnalysis", "a_x000A_b", "a\tb"))
    }

    @Test
    fun `a workbook with prefixes, absolute links and other case in names is read`() {
        val sheet = "xl/worksheets/sheet1.xml"
        val links = "xl/_rels/workbook.xml.rels"
        val plain = rawXlsx("$HEADERS<row>${ROW.joinToString("", transform = ::inlineCell)}</row>")
        assertThat(plain.entry(links)).contains("Target=\"worksheets/sheet1.xml\"")
        val file =
            plain.withEntries(
                sheet to
                    plain
                        .entry(sheet)
                        .replace(Regex("<(/?)(\\w)"), "<\$1x:\$2")
                        .replace("xmlns=", "xmlns:x=")
                        .toByteArray(),
                links to
                    plain
                        .entry(links)
                        .replace(
                            "Target=\"worksheets/sheet1.xml\"",
                            "Target=\"/XL/Worksheets/Sheet1.xml\"",
                        ).toByteArray(),
            )
        assertThat(file.entry(sheet)).startsWith("<x:worksheet xmlns:x=").contains("<x:c t=")

        assertThat(rows(file)).isEqualTo(rows(plain)).hasSize(1)
    }

    @Test
    fun `a workbook that counts its days from 1904 gives the same date`() {
        val workbook = "xl/workbook.xml"
        val since1900 =
            rawXlsx(
                HEADERS + "<row><c r=\"B2\" s=\"0\"><v>46413</v></c></row>",
                styles = listOf("dd.mm.yyyy"),
            )
        val since1904 =
            rawXlsx(
                HEADERS + "<row><c r=\"B2\" s=\"0\"><v>44951</v></c></row>",
                styles = listOf("dd.mm.yyyy"),
            ).let {
                it.withEntries(
                    workbook to
                        it
                            .entry(workbook)
                            .replace("<sheets>", "<workbookPr date1904=\"1\"/><sheets>")
                            .toByteArray(),
                )
            }

        assertThat(rows(since1900).map { it.datum }).containsExactly("26.01.2027")
        assertThat(rows(since1904).map { it.datum }).containsExactly("26.01.2027")
    }

    @Test
    fun `a date and a time in the formats that Excel brings along are read as such`() {
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        // As Excel writes it. The formats 14 and 20 are a date and a time without being defined,
        // and the styles of cells come after those that they are based on.
        val styles =
            "<styleSheet xmlns=\"$main\"><fonts count=\"1\"><font><sz val=\"11\"/></font></fonts>" +
                "<cellStyleXfs count=\"2\"><xf numFmtId=\"14\"/><xf numFmtId=\"14\"/>" +
                "</cellStyleXfs><cellXfs count=\"3\"><xf numFmtId=\"0\" xfId=\"0\"/>" +
                "<xf numFmtId=\"14\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
                "<xf numFmtId=\"20\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs>" +
                "</styleSheet>"
        val file =
            rawXlsx(
                HEADERS +
                    "<row r=\"2\" spans=\"1:7\"><c r=\"B2\" s=\"1\"><v>46413</v></c>" +
                    "<c r=\"C2\" s=\"2\"><v>0.33333333333333331</v></c></row>" +
                    "<row r=\"3\" spans=\"1:7\"><c r=\"B3\" s=\"0\"><v>46413</v></c>" +
                    "<c r=\"C3\"><v>0.5</v></c></row>",
            ).withEntries("xl/styles.xml" to styles.toByteArray())

        assertThat(rows(file).map { it.datum to it.beginn })
            .containsExactly("26.01.2027" to "08:00", "46413" to "0.5")
    }

    @Test
    fun `a first sheet that is a chart misses all columns`() {
        val links = "xl/_rels/workbook.xml.rels"
        val list = rawXlsx("$HEADERS<row>${ROW.joinToString("", transform = ::inlineCell)}</row>")
        assertThat(list.entry(links)).contains("relationships/worksheet\"")
        val chart =
            list.withEntries(
                links to
                    list
                        .entry(links)
                        .replace("relationships/worksheet\"", "relationships/chartsheet\"")
                        .toByteArray(),
            )

        assertThat(error(chart))
            .isEqualTo(ImportFileError.MissingColumns(ImportColumn.entries.toList()))
    }

    @Test
    fun `a cell of an unknown kind makes the file unreadable, in another column it is skipped`() {
        fun file(reference: String) =
            rawXlsx(
                HEADERS +
                    "<row r=\"2\"><c r=\"D2\" t=\"inlineStr\"><is><t>Algebra</t></is></c>" +
                    "<c r=\"$reference\" t=\"d\"><v>2027-01-26T08:00:00</v></c></row>",
            )

        assertThat(rows(file("H2")).map { it.namen }).containsExactly("Algebra")
        assertThat(error(file("E2"))).isEqualTo(ImportFileError.NotXlsx)
    }

    private fun rows(file: ByteArray): List<ImportRow> =
        when (val result = reader.read(file)) {
            is ImportFile.Rows -> result.rows
            is ImportFile.Unreadable -> error("Unreadable: ${result.error}")
        }

    private fun error(file: ByteArray): ImportFileError =
        when (val result = reader.read(file)) {
            is ImportFile.Rows -> error("Read ${result.rows.size} rows")
            is ImportFile.Unreadable -> result.error
        }
}
