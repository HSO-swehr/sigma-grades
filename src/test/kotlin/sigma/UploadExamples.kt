package sigma

import org.apache.poi.xssf.usermodel.XSSFWorkbook
import sigma.domain.UploadCell
import sigma.domain.UploadColumn
import sigma.domain.UploadRow
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

/** The width of the columns of the template, in characters. */
private const val TEMPLATE_WIDTH = 20

/** POI measures the width of a column in 256th parts of a character. */
private const val WIDTH_UNIT = 256

/**
 * The source of the Excel files of the user stories U8 and U9 that are stored in the repository:
 * the empty template that the page for the upload offers, and three example files for trying the
 * upload by hand. The examples name only people of the test data (`test_users.csv`) and fit the
 * Pruefungsblock "Algorithmen und Datenstrukturen" of the test data, which is benotet.
 *
 * The examples are in `test-data/bewertungen/4-beispiele`, the template is part of the application.
 * To write all four again after a change here, run:
 *
 *     SIGMA_WRITE_UPLOAD_EXAMPLES=1 ./gradlew test --tests 'sigma.UploadExamplesTest'
 */
object UploadExamples {
    const val VALID = "bewertungen.xlsx"
    const val ERRORS = "bewertungen-fehler.xlsx"
    const val CHANGED = "bewertungen-geaendert.xlsx"
    const val TEMPLATE_SHEET = "Bewertungen"

    /** The format of a cell that keeps what is typed, so `1.3` does not become a date. */
    const val TEXT_FORMAT = "@"
    val directory: Path = Path.of("test-data/bewertungen/4-beispiele")
    val templateFile: Path = Path.of("src/main/resources/static/assets/bewertungen-vorlage.xlsx")

    /**
     * A file without errors, with ten Bewertungen. It shows the notations of a Bewertung and the
     * spellings of a name that are no Abweichung. Its headers are the other ones that are allowed,
     * a further column and an empty row are skipped, and some Matrikelnummern are numbers, others
     * texts.
     */
    val valid: List<List<Any?>> =
        listOf(
            listOf("Matr.-Nr.", "Name", "Vorname", "Punkte", "Note"),
            listOf(100001, "Ahorn", "Anna", 88, "1,3"),
            // Umlaut and ß written out, the Note as a number.
            listOf("100002", "Suesskirsche", "Joerg", 79.5, 2),
            // Without the accent.
            listOf(100003, "Linde", "Rene", 75, 2.3),
            // One of two Vornamen.
            listOf("100004", "Eiche", "Karl", 52, "3,7"),
            emptyList(),
            // An abbreviated Vorname, the Note with a dot.
            listOf(100005, "Buche", "M.", 50, "4.0"),
            // A formula with the value that Excel has stored for it.
            listOf(100006, "Birke", "Ayse", 83, Formula("ROUND(1.66,1)", 1.7)),
            listOf(100007, "Fichte", "Paul", null, "krank"),
            listOf("100008", "Kiefer", "Lena", null, "FEHLT"),
            // A space for the hyphen.
            listOf(100009, "Schwarz Erle", "Vera", 12, "Täuschung"),
            // Vorname and Nachname swapped.
            listOf(100010, "Tim", "Tanne", 31, "5,0"),
        )

    /**
     * A file that is rejected: eight rows have errors, one of them an unknown Matrikelnummer. Row
     * 8 has no error, but the name of another student.
     */
    val errors: List<List<Any?>> =
        listOf(
            UPLOAD_HEADERS,
            // Too many decimal places.
            listOf(100001, "Anna", "Ahorn", "1,34"),
            // A Bewertung of the other Art.
            listOf(100002, "Jörg", "Süßkirsche", "bestanden"),
            // Excel has made a date of the input 1.3.
            listOf(100003, "René", "Linde", LocalDate.of(2027, 3, 1)),
            // Nobody has this Matrikelnummer.
            listOf(999999, "Erika", "Muster", "2,0"),
            // The Matrikelnummer of row 2.
            listOf(100001, "Anna", "Ahorn", "2,0"),
            // No Bewertung.
            listOf(100005, "Maria", "Buche", null),
            // The name of the student with the Matrikelnummer 100008.
            listOf(100007, "Lena", "Kiefer", "1,0"),
            // Decimal places in a cell with a number.
            listOf(100004.5, "Karl-Heinz", "Eiche", "3,0"),
            // No Note.
            listOf(100010, "Tim", "Tanne", "1,5"),
        )

    /**
     * A file for an upload after [valid]. Two Bewertungen are different, two are missing (the ones
     * of 100007 and 100009), and the other six stay the same. One name deviates.
     */
    val changed: List<List<Any?>> =
        listOf(
            UPLOAD_HEADERS,
            listOf(100001, "Anna", "Ahorn", "1,3"),
            // Was 2,0.
            listOf(100002, "Jörg", "Süßkirsche", "1,7"),
            listOf(100003, "René", "Linde", "2,3"),
            listOf(100004, "Karl-Heinz", "Eiche", "3,7"),
            // Was 4,0.
            listOf(100005, "Maria Luisa", "Buche", "2,0"),
            listOf(100006, "Ayşe", "Birke", "1,7"),
            // The Nachname of the student with the Matrikelnummer 100007.
            listOf(100008, "Lena", "Fichte", "fehlt"),
            listOf(100010, "Tim", "Tanne", "5,0"),
        )

    /** The valid example as a file, with a second sheet that is not read. */
    fun validFile(): ByteArray =
        xlsx(valid) { workbook ->
            val sheet = workbook.createSheet("Notenschlüssel")
            listOf("ab 95 Punkten", "1,0").forEachIndexed { column, text ->
                sheet.createRow(column).createCell(0).setCellValue(text)
            }
        }

    fun errorsFile(): ByteArray = xlsx(errors)

    fun changedFile(): ByteArray = xlsx(changed)

    /**
     * The empty template: one sheet with the four headers. The whole column of the Bewertung has
     * the text format, so that Excel keeps `1.3` and `1,3` as they are typed.
     */
    fun template(): ByteArray =
        XSSFWorkbook().use { workbook ->
            val sheet = workbook.createSheet(TEMPLATE_SHEET)
            val text =
                workbook.createCellStyle().apply {
                    dataFormat = workbook.createDataFormat().getFormat(TEXT_FORMAT)
                }
            val row = sheet.createRow(0)
            UPLOAD_HEADERS.forEachIndexed { column, header ->
                row.createCell(column).setCellValue(header)
                sheet.setColumnWidth(column, TEMPLATE_WIDTH * WIDTH_UNIT)
            }
            val bewertung = UPLOAD_HEADERS.indexOf(UploadColumn.BEWERTUNG.headers.first())
            sheet.setDefaultColumnStyle(bewertung, text)
            row.getCell(bewertung).cellStyle = text
            ByteArrayOutputStream().also(workbook::write).toByteArray()
        }

    /** The rows that reading the file with these [rows] must give. */
    fun expected(rows: List<List<Any?>>): List<UploadRow> {
        val headers = rows.first().map { "$it" }

        fun cell(
            row: List<Any?>,
            column: UploadColumn,
        ): UploadCell =
            when (val value = row.getOrNull(headers.indexOfFirst { it in column.headers })) {
                null -> UploadCell.Text("")
                is LocalDate -> UploadCell.Date
                // A whole number is an Int here, so it has no decimal places.
                is Formula -> UploadCell.Text("${value.value}")
                else -> UploadCell.Text("$value")
            }
        return rows.withIndex().drop(1).filter { it.value.isNotEmpty() }.map { (index, row) ->
            UploadRow(
                number = index + 1,
                matrikelnummer = cell(row, UploadColumn.MATRIKELNUMMER),
                vorname = cell(row, UploadColumn.VORNAME),
                nachname = cell(row, UploadColumn.NACHNAME),
                bewertung = cell(row, UploadColumn.BEWERTUNG),
            )
        }
    }

    /** The file as it is stored in the repository. */
    fun file(name: String): ByteArray = Files.readAllBytes(directory.resolve(name))

    fun write() {
        Files.createDirectories(directory)
        Files.write(directory.resolve(VALID), validFile())
        Files.write(directory.resolve(ERRORS), errorsFile())
        Files.write(directory.resolve(CHANGED), changedFile())
        Files.write(templateFile, template())
    }
}
