package sigma.adapter.excel

import org.apache.poi.poifs.crypt.EncryptionMode
import org.apache.poi.ss.usermodel.FormulaError
import org.apache.poi.xssf.usermodel.XSSFWorkbookType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import sigma.Formula
import sigma.UPLOAD_HEADERS
import sigma.bewertungen
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadColumn.BEWERTUNG
import sigma.domain.UploadColumn.MATRIKELNUMMER
import sigma.domain.UploadColumn.NACHNAME
import sigma.domain.UploadColumn.VORNAME
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import sigma.domain.UploadRow
import sigma.entry
import sigma.inlineCell
import sigma.rawXlsx
import sigma.styleWithOwnFormat
import sigma.unzip
import sigma.withEntries
import sigma.withPassword
import sigma.xls
import sigma.xlsx
import sigma.zip
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private const val SHEET = "xl/worksheets/sheet1.xml"
private val ROW = listOf("100001", "Anna", "Müller", "1,3")

/** The first row of a workbook that is written as text. */
private val HEADERS = "<row>${UPLOAD_HEADERS.joinToString("", transform = ::inlineCell)}</row>"

/** A row with these texts, in the order of [UPLOAD_HEADERS]. */
private fun row(
    number: Int,
    matrikelnummer: String,
    vorname: String,
    nachname: String,
    bewertung: String,
) = UploadRow(
    number,
    UploadCell.Text(matrikelnummer),
    UploadCell.Text(vorname),
    UploadCell.Text(nachname),
    UploadCell.Text(bewertung),
)

/**
 * Reading a file with Bewertungen that nobody has prepared to do harm (user story U8). Every case
 * of the story has a file here, which the test writes.
 */
class ExcelUploadFileReaderTest {
    private val reader = ExcelUploadFileReader()

    // ---------- Format ----------

    @Test
    fun `reads the four columns of every row`() {
        val file = bewertungen(ROW, listOf("100002", "René", "Lefèvre", "bestanden"))

        assertThat(rows(file)).containsExactly(
            row(2, "100001", "Anna", "Müller", "1,3"),
            row(3, "100002", "René", "Lefèvre", "bestanden"),
        )
    }

    @Test
    fun `every allowed header names its column`() {
        UploadColumn.entries.forEach { column ->
            column.headers.forEach { header ->
                val headers = UploadColumn.entries.map { if (it == column) header else it.name }
                val values = UploadColumn.entries.map { it.name.lowercase() }

                val row = rows(xlsx(listOf(headers, values))).single()

                assertThat(row).describedAs(header).isEqualTo(
                    row(2, "matrikelnummer", "vorname", "nachname", "bewertung"),
                )
            }
        }
        assertThat(UploadColumn.entries.flatMap { it.headers }).containsExactly(
            "Matrikelnummer",
            "Matrikelnr.",
            "Matr.-Nr.",
            "Vorname",
            "Nachname",
            "Name",
            "Bewertung",
            "Note",
        )
    }

    @Test
    fun `headers are read without regard to case and spaces at the edges`() {
        val notations =
            listOf(
                listOf("matrikelnummer", "VORNAME", " Nachname ", "bewertung\u00a0"),
                listOf("MATR.-NR.", "vorname", "NAME", "\tnote"),
                listOf("matrikelNR.", "Vorname", "name", "NOTE"),
            )

        notations.forEach { headers ->
            assertThat(rows(xlsx(listOf(headers, ROW))))
                .describedAs("$headers")
                .containsExactly(row(2, "100001", "Anna", "Müller", "1,3"))
        }
    }

    @Test
    fun `the columns may have any order, and other columns are skipped`() {
        val headers =
            listOf("Nr.", "Note", "Punkte", "Name", null, "Vorname", "Studiengang", "Matr.-Nr.")
        val values = listOf(1, "2,0", 78.5, "Müller", "zwischen", "Anna", "AI-B", 100001)

        assertThat(rows(xlsx(listOf(headers, values))))
            .containsExactly(row(2, "100001", "Anna", "Müller", "2,0"))
    }

    @Test
    fun `empty rows are skipped, and the numbers are those of Excel`() {
        val onlyOtherColumn = List(4) { null } + "Bemerkung ohne Bewertung"
        val file =
            xlsx(
                listOf(
                    UPLOAD_HEADERS + "Bemerkung",
                    emptyList(),
                    ROW,
                    List(4) { " " },
                    onlyOtherColumn,
                    emptyList(),
                    emptyList(),
                    // One value is enough for a row that counts.
                    listOf(null, null, null, "krank"),
                ),
            )

        assertThat(rows(file)).containsExactly(
            row(3, "100001", "Anna", "Müller", "1,3"),
            row(8, "", "", "", "krank"),
        )
    }

    @Test
    fun `only the first sheet in the order of the workbook is read`() {
        val second =
            xlsx(listOf(UPLOAD_HEADERS, ROW)) { workbook ->
                val other = workbook.createSheet("Nachschreiber")
                UPLOAD_HEADERS.forEachIndexed { i, header ->
                    other.createRow(0).createCell(i).setCellValue(header)
                }
                other.createRow(1).createCell(0).setCellValue("100002")
            }
        val first =
            xlsx(listOf(listOf("Etwas anderes"), listOf("ohne Überschriften"))) { workbook ->
                val list = workbook.createSheet("Noten")
                val headers = list.createRow(0)
                UPLOAD_HEADERS.forEachIndexed { i, header ->
                    headers.createCell(i).setCellValue(header)
                }
                val values = list.createRow(1)
                ROW.forEachIndexed { i, value -> values.createCell(i).setCellValue(value) }
                // The sheet that was created second becomes the first one, and it is hidden.
                workbook.setSheetOrder("Noten", 0)
                workbook.setSheetHidden(0, true)
            }

        assertThat(rows(second)).containsExactly(row(2, "100001", "Anna", "Müller", "1,3"))
        assertThat(rows(first)).containsExactly(row(2, "100001", "Anna", "Müller", "1,3"))
    }

    // ---------- Cells ----------

    @Test
    fun `a Note is read as a number or as a text`() {
        val file =
            bewertungen(
                listOf("100001", "A", "A", 1.3),
                listOf("100002", "B", "B", 2),
                listOf("100003", "C", "C", "1,3"),
                listOf("100004", "D", "D", "1.3"),
                listOf("100005", "E", "E", 5.0),
                listOf("100006", "F", "F", 1.34),
            )

        // A number reads as Excel shows it without a format.
        assertThat(rows(file).map { text(it.bewertung) })
            .containsExactly("1.3", "2", "1,3", "1.3", "5", "1.34")
    }

    @Test
    fun `a tiny error of the arithmetic of Excel is removed`() {
        // What Excel stores for the result of 4,3 - 3.
        val stored = "1.2999999999999998"
        assertThat(4.3 - 3.0).isEqualTo(stored.toDouble()).isNotEqualTo(1.3)
        val cells = UPLOAD_HEADERS.take(3).joinToString("", transform = ::inlineCell)
        val asText = rawXlsx("$HEADERS<row>$cells<c><v>$stored</v></c></row>")
        val calculated =
            bewertungen(
                listOf("100001", "A", "A", Formula("4.3-3", 4.3 - 3.0)),
                listOf("100002", "B", "B", 1.1 * 3),
                listOf("100003", "C", "C", 0.1 * 3 + 2),
            )
        assertThat(calculated.entry(SHEET))
            .contains("<v>$stored</v>", "<v>3.3000000000000003</v>", "<v>2.3</v>")

        assertThat(text(rows(asText).single().bewertung)).isEqualTo("1.3")
        assertThat(rows(calculated).map { text(it.bewertung) }).containsExactly("1.3", "3.3", "2.3")
    }

    @Test
    fun `a Matrikelnummer is read as a text or as a number, also with decimal places`() {
        val file =
            bewertungen(
                listOf("100001", "A", "A", "1,0"),
                listOf(100002, "B", "B", "1,0"),
                listOf(100003.0, "C", "C", "1,0"),
                listOf(100004.5, "D", "D", "1,0"),
                listOf(" 100005 ", "E", "E", "1,0"),
                listOf("0100006", "F", "F", "1,0"),
                listOf(123456789012345, "G", "G", "1,0"),
                // Excel keeps 15 digits of a number, so the last ones are lost.
                listOf(12345678901234567, "H", "H", "1,0"),
                listOf(1e20, "I", "I", "1,0"),
            )

        assertThat(rows(file).map { text(it.matrikelnummer) }).containsExactly(
            "100001",
            "100002",
            "100003",
            "100004.5",
            "100005",
            "0100006",
            "123456789012345",
            "12345678901234600",
            "1E+20",
        )
    }

    @Test
    fun `a formula gives the value that was stored for it`() {
        val file =
            bewertungen(
                listOf(
                    Formula("100000+1", 100001),
                    Formula("\"An\"&\"na\"", "Anna"),
                    Formula("UPPER(\"müller\")", "MÜLLER"),
                    Formula("ROUND(1.26,1)", 1.3),
                ),
                // Nothing is calculated here: the stored value counts, also a wrong one.
                listOf("100002", "B", "B", Formula("1+1", "krank")),
            )

        assertThat(rows(file)).containsExactly(
            row(2, "100001", "Anna", "MÜLLER", "1.3"),
            row(3, "100002", "B", "B", "krank"),
        )
    }

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `a formula without a stored value is said for its cell, in every column`(
        column: UploadColumn,
    ) {
        // Excel stores the value of every formula. A program that writes a file may leave it out.
        val calculated =
            bewertungen(
                ROW,
                listOf(
                    Formula("100000+2", 100002),
                    Formula("\"Re\"&\"né\"", "René"),
                    Formula("\"Lefèvre\"&\"\"", "Lefèvre"),
                    Formula("ROUND(1.26,1)", 1.3),
                ),
                listOf("100003", "C", "C", "2,0"),
            )
        val formulas =
            Regex("<f>[^<]*</f>").findAll(calculated.entry(SHEET)).map { it.value }.toList()
        assertThat(formulas).hasSize(4)
        val value = Regex("(${Regex.escape(formulas[column.ordinal])})<v>[^<]*</v>")
        val changed = calculated.entry(SHEET).replace(value, "$1")
        assertThat(changed).contains("${formulas[column.ordinal]}</c>")

        val rows = rows(calculated.withEntries(SHEET to changed.toByteArray()))

        // The other cells and the other rows are read as before.
        val complete = row(3, "100002", "René", "Lefèvre", "1.3")
        assertThat(rows(calculated)[1]).isEqualTo(complete)
        assertThat(rows).hasSize(3)
        assertThat(rows[0]).isEqualTo(row(2, "100001", "Anna", "Müller", "1,3"))
        assertThat(rows[2]).isEqualTo(row(4, "100003", "C", "C", "2,0"))
        UploadColumn.entries.forEach {
            val expected = if (it == column) UploadCell.FormulaWithoutValue else complete.cell(it)
            assertThat(rows[1].cell(it)).describedAs("$it").isEqualTo(expected)
        }
    }

    /**
     * An array formula stands in the first cell of its range only, together with the range. The
     * other cells of the range have nothing but their values.
     */
    @Test
    fun `a cell in the range of an array formula needs a value as well`() {
        val others = listOf("A" to "100001", "B" to "Anna", "C" to "Müller")

        fun cells(row: Int) =
            others.joinToString("") { (column, text) ->
                "<c r=\"$column$row\" t=\"inlineStr\"><is><t>$text</t></is></c>"
            }
        val first = "<c r=\"D2\"><f t=\"array\" ref=\"D2:D3\">F2:F3</f><v>1.3</v></c>"

        fun file(second: String) =
            rawXlsx(
                HEADERS +
                    "<row r=\"2\">${cells(2)}$first</row>" +
                    "<row r=\"3\">${cells(3)}$second</row>" +
                    "<row r=\"4\">${cells(4)}</row>",
            )

        assertThat(rows(file("<c r=\"D3\"><v>2.7</v></c>")).map { it.bewertung })
            // The row below the range has no cell for the Bewertung, which reads as empty.
            .containsExactly(UploadCell.Text("1.3"), UploadCell.Text("2.7"), UploadCell.Text(""))
        listOf("<c r=\"D3\"/>", "<c r=\"D3\"><v></v></c>", "").forEach {
            assertThat(rows(file(it)).map { row -> row.bewertung })
                .describedAs(it)
                .containsExactly(
                    UploadCell.Text("1.3"),
                    UploadCell.FormulaWithoutValue,
                    UploadCell.Text(""),
                )
        }
    }

    @Test
    fun `a formula without a value in another column or in the first row does not count`() {
        val calculated =
            xlsx(
                listOf(
                    UPLOAD_HEADERS + Formula("\"Punk\"&\"te\"", "Punkte"),
                    ROW + Formula("40+38", 78),
                ),
            )
        val changed = calculated.entry(SHEET).replace(Regex("(</f>)<v>[^<]*</v>"), "$1")
        assertThat(Regex("</f></c>").findAll(changed).toList()).hasSize(2)

        assertThat(rows(calculated.withEntries(SHEET to changed.toByteArray())))
            .containsExactly(row(2, "100001", "Anna", "Müller", "1,3"))
    }

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `an error value is said for its cell, in every column`(column: UploadColumn) {
        val file =
            xlsx(listOf(UPLOAD_HEADERS, ROW, ROW)) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).getCell(column.ordinal)
                cell.cellFormula = "VLOOKUP(A1,F:G,2,FALSE)"
                cell.setCellErrorValue(FormulaError.NA.code)
                // Without a formula: somebody has pasted the values.
                workbook
                    .getSheetAt(0)
                    .getRow(2)
                    .getCell(column.ordinal)
                    .setCellErrorValue(FormulaError.REF.code)
            }

        val rows = rows(file)

        assertThat(rows.map { it.cell(column) })
            .containsExactly(UploadCell.ErrorValue("#N/A"), UploadCell.ErrorValue("#REF!"))
        val others = UploadColumn.entries - column
        assertThat(others.map { rows[0].cell(it) })
            .isEqualTo(others.map { UploadCell.Text(ROW[it.ordinal]) })
    }

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `a cell in a format for dates or times is said as such, in every column`(
        column: UploadColumn,
    ) {
        // Excel makes the 1 March of the input "1.3", and 01:03 of "1:3".
        val values =
            listOf(LocalDate.of(2027, 3, 1), LocalTime.of(1, 3), LocalDateTime.of(2027, 3, 1, 8, 0))
        val file =
            bewertungen(
                *values
                    .map { value ->
                        ROW.mapIndexed { i, text ->
                            if (i ==
                                column.ordinal
                            ) {
                                value
                            } else {
                                text
                            }
                        }
                    }.toTypedArray(),
            )

        val rows = rows(file)

        assertThat(rows.map { it.cell(column) }).containsOnly(UploadCell.Date).hasSize(3)
        val others = UploadColumn.entries - column
        assertThat(others.map { rows[0].cell(it) })
            .isEqualTo(others.map { UploadCell.Text(ROW[it.ordinal]) })
    }

    @Test
    fun `a date in a format that Excel brings along is said as a date`() {
        // Format 14 is the short date of Excel, which a file does not define itself.
        val file =
            xlsx(listOf(UPLOAD_HEADERS, listOf("100001", "Anna", "Müller", 46447))) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).getCell(3)
                cell.cellStyle = workbook.createCellStyle().apply { dataFormat = 14 }
            }

        assertThat(rows(file).single().bewertung).isEqualTo(UploadCell.Date)
    }

    /**
     * Excel brings along formats for dates and times in Chinese, Japanese, Korean and Thai. A
     * file names them by their number only (ECMA-376, part 1, section 18.8.30).
     */
    @Test
    fun `a number in a date format that Excel brings along for another language is a date`() {
        val formats = (27..36) + (50..58) + (71..81)
        // The number 2 in all four columns: read as a number, it would be the Note 2,0.
        val file =
            xlsx(listOf(UPLOAD_HEADERS) + formats.map { listOf(2, 2, 2, 2) }) { workbook ->
                formats.forEachIndexed { i, format ->
                    val style = workbook.createCellStyle().apply { dataFormat = format.toShort() }
                    workbook.getSheetAt(0).getRow(i + 1).forEach { it.cellStyle = style }
                }
            }

        val rows = rows(file)

        assertThat(rows).hasSize(30)
        rows.forEachIndexed { i, row ->
            assertThat(UploadColumn.entries.map(row::cell))
                .describedAs("format ${formats[i]}")
                .containsOnly(UploadCell.Date)
        }
        // The file itself does not say what the formats look like.
        assertThat(file.entry("xl/styles.xml")).doesNotContain("<numFmt ")
    }

    @Test
    fun `a number in a number format that Excel brings along stays a number`() {
        // Among them the Thai formats for numbers and numbers that have no format at all.
        val formats =
            (0..13) + (23..26) + (37..44) + (48..49) + (59..70) + listOf(82, 100, 163, 200)
        val file =
            xlsx(listOf(UPLOAD_HEADERS) + formats.map { listOf(2, 2, 2, 2) }) { workbook ->
                formats.forEachIndexed { i, format ->
                    val style = workbook.createCellStyle().apply { dataFormat = format.toShort() }
                    workbook.getSheetAt(0).getRow(i + 1).forEach { it.cellStyle = style }
                }
            }

        val rows = rows(file)

        assertThat(rows).hasSize(formats.size)
        rows.forEachIndexed { i, row ->
            assertThat(UploadColumn.entries.map(row::cell))
                .describedAs("format ${formats[i]}")
                .containsOnly(UploadCell.Text("2"))
        }
    }

    @Test
    fun `a format that the file defines itself counts, whatever its number is`() {
        // The numbers of a Korean date and of a Thai number, with other formats in this file.
        val formats = mapOf(55 to "0.0", 60 to "dd.mm.yyyy")
        val file =
            xlsx(
                listOf(UPLOAD_HEADERS) + formats.map { listOf("100001", "A", "A", 2) },
            ) { workbook ->
                formats.entries.forEachIndexed { i, (number, format) ->
                    workbook.stylesSource.putNumberFormat(number.toShort(), format)
                    val cell = workbook.getSheetAt(0).getRow(i + 1).getCell(3)
                    cell.cellStyle =
                        workbook.createCellStyle().apply { dataFormat = number.toShort() }
                }
            }

        assertThat(file.entry("xl/styles.xml"))
            .contains("numFmtId=\"55\" formatCode=\"0.0\"")
            .contains("numFmtId=\"60\" formatCode=\"dd.mm.yyyy\"")
        assertThat(rows(file).map { it.bewertung })
            .containsExactly(UploadCell.Text("2"), UploadCell.Date)
    }

    /**
     * A format that the file defines itself can show a date of another calendar, a weekday or a
     * time that has passed. Excel knows more letters for these than the Gregorian ones (ECMA-376,
     * part 1, section 18.8.31).
     */
    @Test
    fun `a number in a format for dates that the file defines itself is a date`() {
        val formats =
            listOf(
                // The Japanese and the Taiwanese calendar, with the era and its year.
                "[\$-411]ge.m.d",
                "[\$-404]e/m/d",
                "[\$-411]ge.m.d;@",
                "[\$-411]ggge\"年\"m\"月\"d\"日\"",
                "[\$-404]e-m-d",
                "e",
                "rr",
                // A date in Thai digits.
                "td/m/yyyy",
                // The Hijri calendar.
                "B2d/mm/yyyy",
                "[\$-1060401]B2d/mm/yyyy;@",
                // The weekday in East Asian languages, the week and the quarter of LibreOffice.
                "aaaa",
                "[\$-804]aaa;@",
                "\"KW\" ww",
                "q",
                // Year, month and day in Chinese without quotation marks.
                "yyyy年m月d日",
                // A colour comes before the language.
                "[Red][\$-407]dd.mm.yyyy",
                // A time that has passed, also with nothing but text around it.
                "[h]",
                "[mm]",
                "[ss].00",
                "[h]\" Std.\"",
                "[HH]\\ \\h",
                // A date for negative numbers only.
                "0.0;dd.mm.yyyy",
                // Longer than the 255 characters that Excel allows.
                "dd.mm.yyyy\"${"x".repeat(300)}\"",
            )

        val rows = rows(withOwnFormats(formats))

        assertThat(rows).hasSize(formats.size)
        rows.forEachIndexed { i, row ->
            assertThat(UploadColumn.entries.map(row::cell))
                .describedAs("format ${formats[i]}")
                .containsOnly(UploadCell.Date)
        }
    }

    /** Letters that a format only shows are no date: text, units, colours and currencies. */
    @Test
    fun `a number in a format for numbers that the file defines itself stays a number`() {
        val formats =
            listOf(
                "General",
                "GENERAL",
                "[\$-407]General",
                "[DBNum1][\$-804]General",
                // The exponent.
                "0.00E+00",
                "##0.0E+0",
                "0.0e-0",
                // Thai digits: the formats 59 to 62 and 67 to 70 that Excel brings along.
                "t0",
                "t0.00",
                "t#,##0",
                "t#,##0.00",
                "t0%",
                "t0.00%",
                "t# ?/?",
                "t# ??/??",
                "[Red]T0.0;-t0.0",
                // Currencies, as a text, as a sign and with a language.
                "#,##0.00\\ \"€\"",
                "#,##0.00 €",
                "#,##0.00\\ [\$€-407]",
                "[\$USD-409] #,##0.00",
                // The format for accounting of a German Excel, which only leaves room for "DM".
                "_-* #,##0.00\\ \"€\"_-;\\-* #,##0.00\\ \"€\"_-;_-* \"-\"??\\ \"€\"_-;_-@_-",
                "_-* #,##0.00\\ _D_M_-;\\-* #,##0.00\\ _D_M_-;_-* \"-\"??\\ _D_M_-;_-@_-",
                // Units, with letters that would stand for a day, a month or an hour.
                "0.0\" kg\"",
                "0 \"Punkte\"",
                "0.0\\ \\d",
                "0\\ \\h",
                "0*m",
                // Colours and conditions.
                "[<=4]0.0;[Red]0.0",
                "[Color3]0.0;[Blue]-0.0;\"null\";@",
                "# ?/?",
                "0.0%",
                "@",
            )

        val rows = rows(withOwnFormats(formats))

        assertThat(rows).hasSize(formats.size)
        rows.forEachIndexed { i, row ->
            assertThat(UploadColumn.entries.map(row::cell))
                .describedAs("format ${formats[i]}")
                .containsOnly(UploadCell.Text("2"))
        }
    }

    @Test
    fun `a number in another format is a number, also in the text format of the template`() {
        val formats = listOf("@", "0.0", "0.00", "General", "#,##0.0", "0%")
        val file =
            xlsx(listOf(UPLOAD_HEADERS) + formats.map { listOf("100001", "A", "A", 1.3) }) {
                formats.forEachIndexed { i, format ->
                    val cell = it.getSheetAt(0).getRow(i + 1).getCell(3)
                    cell.cellStyle =
                        it.createCellStyle().apply {
                            dataFormat = it.createDataFormat().getFormat(format)
                        }
                }
            }

        assertThat(rows(file).map { it.bewertung }).containsOnly(UploadCell.Text("1.3")).hasSize(6)
    }

    @Test
    fun `a text in a cell with a format for dates stays a text`() {
        val file =
            xlsx(listOf(UPLOAD_HEADERS, ROW)) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).getCell(3)
                cell.cellStyle =
                    workbook.createCellStyle().apply {
                        dataFormat = workbook.createDataFormat().getFormat("dd.mm.yyyy")
                    }
            }

        assertThat(rows(file).single().bewertung).isEqualTo(UploadCell.Text("1,3"))
    }

    @Test
    fun `truth values are written as Excel shows them`() {
        val file = bewertungen(listOf("100001", true, false, "1,0"))

        assertThat(rows(file)).containsExactly(row(2, "100001", "WAHR", "FALSCH", "1,0"))
    }

    @Test
    fun `texts lose the spaces at their edges only`() {
        val file =
            bewertungen(
                listOf(
                    " 100001\u00a0",
                    "  Maria  Luisa ",
                    "\tvan den Berg\n",
                    " nicht  bestanden ",
                ),
            )

        assertThat(rows(file))
            .containsExactly(row(2, "100001", "Maria  Luisa", "van den Berg", "nicht  bestanden"))
    }

    // ---------- Columns ----------

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `a missing column is named`(column: UploadColumn) {
        val headers = UPLOAD_HEADERS.filterIndexed { i, _ -> i != column.ordinal }

        assertThat(error(xlsx(listOf(headers, ROW))))
            .isEqualTo(UploadFileError.MissingColumns(listOf(column)))
    }

    @Test
    fun `several missing columns are named in the order of the story`() {
        val file = xlsx(listOf(listOf("Punkte", "Note ", "Vornamen", "Matrikel", "Name"), ROW))

        assertThat(error(file))
            .isEqualTo(UploadFileError.MissingColumns(listOf(MATRIKELNUMMER, VORNAME)))
    }

    @Test
    fun `a sheet without headers in its first row misses all columns`() {
        val all = UploadFileError.MissingColumns(UploadColumn.entries)

        // No first row, a title above the headers, and no rows at all.
        assertThat(error(xlsx(listOf(emptyList(), UPLOAD_HEADERS, ROW)))).isEqualTo(all)
        assertThat(error(xlsx(listOf(listOf("Klausur Algebra"), UPLOAD_HEADERS, ROW))))
            .isEqualTo(all)
        assertThat(error(xlsx(emptyList()))).isEqualTo(all)
        // The values without any headers.
        assertThat(error(xlsx(listOf(ROW, ROW)))).isEqualTo(all)
    }

    @ParameterizedTest
    @EnumSource(UploadColumn::class)
    fun `a column whose header occurs twice is named`(column: UploadColumn) {
        val header = UPLOAD_HEADERS[column.ordinal]
        val files =
            listOf(
                xlsx(listOf(UPLOAD_HEADERS + header, ROW + "x")),
                xlsx(listOf(listOf(header.uppercase(), "Punkte") + UPLOAD_HEADERS, ROW)),
            )

        files.forEach {
            assertThat(error(it)).isEqualTo(UploadFileError.DuplicateColumns(listOf(column)))
        }
    }

    @Test
    fun `two headers of the same column are that column twice`() {
        val pairs =
            listOf(
                listOf("Note") to listOf(BEWERTUNG),
                listOf("Name") to listOf(NACHNAME),
                listOf("Matr.-Nr.") to listOf(MATRIKELNUMMER),
                listOf("matrikelnr.") to listOf(MATRIKELNUMMER),
                listOf("NOTE", "name", "Vorname") to listOf(VORNAME, NACHNAME, BEWERTUNG),
            )

        pairs.forEach { (further, columns) ->
            assertThat(error(xlsx(listOf(UPLOAD_HEADERS + further, ROW))))
                .describedAs("$further")
                .isEqualTo(UploadFileError.DuplicateColumns(columns))
        }
        // "Matrikelnr." and "Matr.-Nr." without the header of the template.
        assertThat(
            error(xlsx(listOf(listOf("Matrikelnr.", "Matr.-Nr.", "Vorname", "Name", "Note")))),
        ).isEqualTo(UploadFileError.DuplicateColumns(listOf(MATRIKELNUMMER)))
    }

    @Test
    fun `a missing column is said before one that occurs twice`() {
        val file = xlsx(listOf(listOf("Note", "Bewertung", "Vorname", "Nachname"), ROW))

        assertThat(error(file)).isEqualTo(UploadFileError.MissingColumns(listOf(MATRIKELNUMMER)))
    }

    // ---------- Rows ----------

    @Test
    fun `a file without rows is rejected`() {
        val files =
            listOf(
                bewertungen(),
                bewertungen(emptyList(), List(4) { "  " }),
                xlsx(listOf(UPLOAD_HEADERS + "Bemerkung", List(4) { null } + "nur hier")),
            )

        files.forEach { assertThat(error(it)).isEqualTo(UploadFileError.NoRows) }
    }

    @Test
    fun `2000 rows are read and 2001 rows are rejected`() {
        fun file(count: Int) =
            bewertungen(*Array(count) { listOf(100001 + it, "Vorname", "Nachname", "2,0") })

        val rows = rows(file(2000))

        assertThat(rows).hasSize(2000)
        assertThat(rows.last()).isEqualTo(row(2001, "102000", "Vorname", "Nachname", "2,0"))
        assertThat(error(file(2001))).isEqualTo(UploadFileError.TooManyRows)
    }

    @Test
    fun `empty rows do not count for the limit`() {
        val rows = Array(4000) { if (it % 2 == 0) ROW else List(4) { " " } }

        assertThat(rows(bewertungen(*rows))).hasSize(2000)
        assertThat(error(bewertungen(*rows, ROW))).isEqualTo(UploadFileError.TooManyRows)
    }

    // ---------- Text ----------

    @Test
    fun `a million characters are read, one more is rejected`() {
        val headers = UPLOAD_HEADERS.sumOf { it.length }
        val long = "a".repeat(25_000)
        val rest = "b".repeat(1_000_000 - headers - 39 * long.length)

        fun file(last: String) =
            bewertungen(*Array(39) { listOf(null, long) }, listOf(null, null, last))

        assertThat(rest.length).isBetween(1, 30_000)
        // The file stores the long text once.
        assertThat(unzip(file(rest)).values.sumOf { it.size }).isLessThan(100_000)
        assertThat(rows(file(rest))).hasSize(40)
        assertThat(error(file(rest + "b"))).isEqualTo(UploadFileError.TooMuchText)
    }

    @Test
    fun `text in other columns does not count for the limit, except in the first row`() {
        val long = "a".repeat(30_000)
        val below = xlsx(listOf(UPLOAD_HEADERS + "Bemerkung") + List(40) { ROW + long })
        val headers = xlsx(listOf(UPLOAD_HEADERS + List(40) { long }, ROW))

        assertThat(rows(below)).hasSize(40)
        assertThat(error(headers)).isEqualTo(UploadFileError.TooMuchText)
    }

    @Test
    fun `the spaces at the edges and the cells of empty rows count for the limit`() {
        val spaces = " ".repeat(30_000)
        val edges = bewertungen(*Array(40) { listOf("100001", "Anna", "Müller", "$spaces 1,3") })
        val empty = bewertungen(ROW, *Array(40) { listOf(null, spaces, spaces) })

        assertThat(error(edges)).isEqualTo(UploadFileError.TooMuchText)
        assertThat(error(empty)).isEqualTo(UploadFileError.TooMuchText)
    }

    @Test
    fun `numbers and error values count for the limit as well`() {
        // 2000 rows fit, whatever kind their cells have.
        val numbers = bewertungen(*Array(2000) { listOf(100001 + it, 1.25, 2.75, 1.3) })
        // A prepared file can write anything as an error value.
        val code = "E".repeat(600_000)
        val error = "<c t=\"e\"><v>$code</v></c>"
        val prepared = rawXlsx(HEADERS + "<row>$error$error</row>")

        assertThat(rows(numbers)).hasSize(2000)
        assertThat(error(prepared)).isEqualTo(UploadFileError.TooMuchText)
    }

    // ---------- Other files ----------

    @Test
    fun `an old Excel file is recognized, with and without a password`() {
        assertThat(error(xls())).isEqualTo(UploadFileError.OldExcel)
        // The format of Excel before 2007 encrypts inside the file, without a part of its own.
        assertThat(error(xls(password = "geheim"))).isEqualTo(UploadFileError.OldExcel)
        // Only the beginning of such a file.
        assertThat(error(xls().copyOf(8))).isEqualTo(UploadFileError.OldExcel)
    }

    @ParameterizedTest
    @EnumSource(EncryptionMode::class, names = ["agile", "standard"])
    fun `an xlsx file with a password is recognized`(mode: EncryptionMode) {
        val file = withPassword(bewertungen(ROW), mode)

        // The content is encrypted, so no name or Bewertung is readable.
        assertThat(String(file, Charsets.ISO_8859_1)).doesNotContain("sheet1.xml")
        assertThat(error(file)).isEqualTo(UploadFileError.Encrypted)
    }

    @Test
    fun `a file in another format is no xlsx file`() {
        val csv = "Matrikelnummer;Vorname;Nachname;Bewertung\n100001;Anna;Müller;1,3\n"
        val files =
            listOf(
                csv.toByteArray(),
                csv.toByteArray(Charsets.UTF_16LE),
                ByteArray(0),
                "%PDF-1.7".toByteArray(),
                // The name of the encrypted part without the beginning of an old file.
                "EncryptedPackage".toByteArray(Charsets.UTF_16LE),
                zip(mapOf("noten.csv" to csv.toByteArray())),
                // The beginning of an archive without the rest.
                bewertungen(ROW).copyOf(200),
            )

        files.forEach { assertThat(error(it)).isEqualTo(UploadFileError.NotXlsx) }
    }

    @Test
    fun `a file with macros enabled and a template are no xlsx files`() {
        val xlsx = bewertungen(ROW)
        val withMacros = xlsx(listOf(UPLOAD_HEADERS, ROW), type = XSSFWorkbookType.XLSM)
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
        assertThat(error(withMacros)).isEqualTo(UploadFileError.NotXlsx)
        assertThat(error(template)).isEqualTo(UploadFileError.NotXlsx)
    }

    @Test
    fun `a file that is too large when it is unpacked is rejected`() {
        val file = bewertungen(ROW).withEntries("xl/media/bild.bin" to ByteArray(5 * 1024 * 1024))

        assertThat(file.size).isLessThan(100_000)
        assertThat(error(file)).isEqualTo(UploadFileError.UnpackedTooLarge)
    }

    // ---------- Logs ----------

    @Test
    fun `what is read hides its content from logs`() {
        val file =
            xlsx(listOf(UPLOAD_HEADERS, ROW)) { workbook ->
                workbook
                    .getSheetAt(0)
                    .getRow(1)
                    .getCell(3)
                    .setCellErrorValue(FormulaError.REF.code)
            }

        val result = reader.read(file)

        assertThat("$result").isEqualTo("Rows(1)")
        val row = (result as UploadFile.Rows).rows.single()
        assertThat("$row").isEqualTo("UploadRow(2)")
        assertThat(UploadColumn.entries.map { "${row.cell(it)}" }).containsExactly(
            "Text(6 characters)",
            "Text(4 characters)",
            "Text(6 characters)",
            "ErrorValue",
        )
    }

    private fun text(cell: UploadCell): String = (cell as UploadCell.Text).text

    /** A file in the format of Excel before 2007, with the same content as the other files. */
    private fun xls(password: String? = null): ByteArray =
        xls(listOf(UPLOAD_HEADERS, ROW), password)

    /**
     * One row for each format with the number 2 in all four columns. Read as a number, it would
     * be the Note 2,0. The file defines each of the formats itself.
     */
    private fun withOwnFormats(formats: List<String>): ByteArray =
        xlsx(listOf(UPLOAD_HEADERS) + formats.map { listOf(2, 2, 2, 2) }) { workbook ->
            formats.forEachIndexed { i, format ->
                val style = workbook.styleWithOwnFormat(format)
                workbook.getSheetAt(0).getRow(i + 1).forEach { it.cellStyle = style }
            }
            val defined = workbook.stylesSource.numberFormats.values
            check(defined.toList() == formats) { "The file defines $defined" }
        }

    private fun rows(file: ByteArray): List<UploadRow> =
        when (val result = reader.read(file)) {
            is UploadFile.Rows -> result.rows
            is UploadFile.Unreadable -> error("Unreadable: ${result.error}")
        }

    private fun error(file: ByteArray): UploadFileError =
        when (val result = reader.read(file)) {
            is UploadFile.Rows -> error("Read ${result.rows.size} rows")
            is UploadFile.Unreadable -> result.error
        }
}
