package sigma

import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import sigma.adapter.excel.ExcelUploadFileReader
import sigma.domain.PruefungsblockId
import sigma.domain.UploadCell
import sigma.domain.UploadFile
import sigma.domain.UploadFileError
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** The column of the Bewertung in the template. */
private const val BEWERTUNG = 3

/**
 * The Excel files of user story U8 in the repository are what their source in [UploadExamples]
 * says: the template that the page offers, and the two example files, which give their outcomes
 * when they are uploaded into the test data.
 */
class UploadExamplesTest {
    private val client = TestClient(server.url()).apply { login("sfink2") }
    private val reader = ExcelUploadFileReader()

    // ---------- Example files ----------

    @Test
    fun `the example files contain the rows of their source`() {
        assertThat(reader.read(UploadExamples.file(UploadExamples.VALID)))
            .isEqualTo(UploadFile.Rows(UploadExamples.expected(UploadExamples.valid)))
        assertThat(reader.read(UploadExamples.file(UploadExamples.ERRORS)))
            .isEqualTo(UploadFile.Rows(UploadExamples.expected(UploadExamples.errors)))
        // What the source says: the numbers as in Excel, and cells as they are read.
        val valid = UploadExamples.expected(UploadExamples.valid)
        assertThat(valid.map { it.number }).containsExactly(2, 3, 4, 5, 7, 8, 9, 10, 11, 12)
        assertThat(valid.map { it.bewertung }).containsExactly(
            *listOf("1,3", "2", "2.3", "3,7", "4.0", "1.7", "krank", "FEHLT", "Täuschung", "5,0")
                .map(UploadCell::Text)
                .toTypedArray(),
        )
        assertThat(valid.first().matrikelnummer).isEqualTo(UploadCell.Text("100001"))
        assertThat(valid.first().nachname).isEqualTo(UploadCell.Text("Ahorn"))
        val errors = UploadExamples.expected(UploadExamples.errors)
        assertThat(errors.map { it.number }).containsExactlyElementsOf(2..10)
        assertThat(errors[2].bewertung).isEqualTo(UploadCell.Date)
        assertThat(errors[5].bewertung).isEqualTo(UploadCell.Text(""))
        assertThat(errors[7].matrikelnummer).isEqualTo(UploadCell.Text("100004.5"))
    }

    @Test
    fun `the valid example has a second sheet that is not read`() {
        XSSFWorkbook(ByteArrayInputStream(UploadExamples.file(UploadExamples.VALID))).use {
            assertThat(it.numberOfSheets).isEqualTo(2)
            assertThat(
                it
                    .getSheetAt(1)
                    .getRow(0)
                    .getCell(0)
                    .stringCellValue,
            ).isEqualTo("ab 95 Punkten")
        }
    }

    @Test
    fun `the valid example is accepted with ten Bewertungen`() {
        val before = data()

        val response = upload(UploadExamples.file(UploadExamples.VALID))

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(
                "<p role=\"status\">Die Datei enthält keine Fehler: 10 Bewertungen. " +
                    "Es wurde nichts gespeichert.</p>",
            ).contains("<dd>Algorithmen und Datenstrukturen</dd>", "<dd>benotet</dd>")
            .doesNotContain("<table", "<div role=\"alert\">")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `the example with errors shows eight rows, the way out and one name that deviates`() {
        val before = data()

        val html = upload(UploadExamples.file(UploadExamples.ERRORS)).body()

        assertThat(html)
            .contains("<p>Die Datei wurde nicht angenommen: 8 Zeilen enthalten Fehler.</p>")
            .contains("<p>Unbekannte Matrikelnummern: Bitte lassen Sie diese Zeilen weg")
            .contains("Fehler in der Datei: 8 Zeilen", "Abweichende Namen: 1 Zeile")
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|100001|Anna|Ahorn|1,34|" +
                "Bewertung: „1,34“ hat zu viele Nachkommastellen. Gerundet wird nicht.",
            "3|100002|Jörg|Süßkirsche|bestanden|" +
                "Bewertung: „bestanden“ gibt es nur bei unbenoteten Prüfungsblöcken.",
            "4|100003|René|Linde||Bewertung: Die Zelle ist als Datum formatiert. Excel macht " +
                "zum Beispiel aus der Eingabe 1.3 den 1. März. Bitte formatieren Sie die " +
                "Spalte als Text und tragen Sie die Bewertung neu ein, oder verwenden Sie die " +
                "Vorlage.",
            "5|999999|Erika|Muster|2,0|Matrikelnummer: „999999“ ist nicht bekannt.",
            "6|100001|Anna|Ahorn|2,0|Matrikelnummer: Sie steht schon in Zeile 2.",
            "7|100005|Maria|Buche||Bewertung fehlt.",
            "9|100004.5|Karl-Heinz|Eiche|3,0|Matrikelnummer: „100004.5“ hat Nachkommastellen.",
            "10|100010|Tim|Tanne|1,5|Bewertung: „1,5“ ist keine zulässige Bewertung.",
            "Zeile|Matrikelnummer|Name in der Datei|Name im Benutzerverzeichnis",
            "8|100007|Lena Kiefer|Paul Fichte",
        )
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Template ----------

    @Test
    fun `the template is what its source says`() {
        val stored = shape(Files.readAllBytes(UploadExamples.templateFile))

        assertThat(stored).isEqualTo(shape(UploadExamples.template()))
        assertThat(stored).containsExactly(
            "sheet Bewertungen",
            "row 0: Matrikelnummer|Vorname|Nachname|Bewertung",
            "formats: General|General|General|@",
        )
    }

    @Test
    fun `the template is delivered as an xlsx file, also without a login`() {
        val request = HttpRequest.newBuilder(URI(server.url() + VORLAGE)).GET().build()

        val response =
            HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofByteArray())

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.headers().firstValue("Content-Type")).hasValue(XLSX)
        assertThat(response.body()).isEqualTo(Files.readAllBytes(UploadExamples.templateFile))
        // It contains no data, and it starts no Sitzung.
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty()
    }

    @Test
    fun `the template as it is contains no Bewertung, filled in it is accepted`() {
        val template = Files.readAllBytes(UploadExamples.templateFile)
        // As Excel fills the cells of a column in the text format: what is typed stays a text.
        val filled =
            XSSFWorkbook(ByteArrayInputStream(template)).use { workbook ->
                val sheet = workbook.getSheetAt(0)
                val rows =
                    listOf(
                        listOf(100001, "Anna", "Ahorn", "1,3"),
                        listOf(100002, "Jörg", "Süßkirsche", "1.3"),
                        listOf(100003, "René", "Linde", "krank"),
                    )
                rows.forEachIndexed { index, values ->
                    val row = sheet.createRow(index + 1)
                    row.createCell(0).setCellValue((values[0] as Int).toDouble())
                    (1..BEWERTUNG).forEach { row.createCell(it).setCellValue("${values[it]}") }
                    row.getCell(BEWERTUNG).setCellStyle(sheet.getColumnStyle(BEWERTUNG))
                }
                ByteArrayOutputStream().also(workbook::write).toByteArray()
            }

        assertThat(reader.read(template)).isEqualTo(UploadFile.Unreadable(UploadFileError.NoRows))
        assertThat(upload(template).body())
            .contains("<a href=\"#datei\">Die Datei enthält keine einzige Bewertung.</a>")
        assertThat(upload(filled).body())
            .contains("Die Datei enthält keine Fehler: 3 Bewertungen. Es wurde nichts gespeichert.")
    }

    // ---------- Helpers ----------

    /** Sends the file for the Pruefungsblock of the test data to which the examples refer. */
    private fun upload(file: ByteArray): HttpResponse<String> =
        client.uploadBewertungen(pruefungsblock, file)

    /** What a person sees of a workbook: sheets, texts and the formats of the columns. */
    private fun shape(file: ByteArray): List<String> =
        XSSFWorkbook(ByteArrayInputStream(file)).use { workbook ->
            workbook.flatMap { sheet ->
                val rows =
                    sheet.map { row -> "row ${row.rowNum}: " + row.joinToString("|") { "$it" } }
                val formats =
                    (0..BEWERTUNG).joinToString("|") { sheet.getColumnStyle(it).dataFormatString }
                listOf("sheet ${sheet.sheetName}") + rows + "formats: $formats"
            }
        }

    /** Everything that saving Bewertungen could change. */
    private fun data(): List<String> =
        listOf("events", "pruefungsblock", "pruefungsblock_pruefer", "bewertung").flatMap {
            texts("SELECT '$it ' || t::text FROM $it t ORDER BY 1")
        }

    private companion object {
        val database = TestDatabase().withTestdaten()
        val server = startServer(database, clock = TestClock())
        val pruefungsblock: PruefungsblockId by lazy {
            val name = "Algorithmen und Datenstrukturen"
            PruefungsblockId.of(
                texts("SELECT id::text FROM pruefungsblock WHERE namen = ARRAY['$name']").single(),
            )!!
        }

        fun texts(query: String): List<String> =
            database.asApplication().connection.use { connection ->
                connection.createStatement().executeQuery(query).use {
                    generateSequence { if (it.next()) it.getString(1) else null }.toList()
                }
            }

        /** See [UploadExamples] for when the files are written. */
        @JvmStatic
        @BeforeAll
        fun writeExamples() {
            if (System.getenv("SIGMA_WRITE_UPLOAD_EXAMPLES") == "1") UploadExamples.write()
        }

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
