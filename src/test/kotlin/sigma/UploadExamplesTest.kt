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
 * The Excel files of the user stories U8 and U9 in the repository are what their source in
 * [UploadExamples] says: the template that the page offers, and the three example files, which
 * give their outcomes when they are uploaded into the test data.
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
        assertThat(reader.read(UploadExamples.file(UploadExamples.CHANGED)))
            .isEqualTo(UploadFile.Rows(UploadExamples.expected(UploadExamples.changed)))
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
            .contains("<h1>Bewertungen prüfen</h1>", "<p>Bisher ist nichts gespeichert.</p>")
            .contains(
                "Die Datei enthält 10 Bewertungen: 10 neu, 0 geändert, 0 unverändert. " +
                    "Wegfallende Bewertungen: 0. Abweichende Namen: 0.",
            ).contains("<dd>Algorithmen und Datenstrukturen</dd>", "<dd>benotet</dd>")
            .doesNotContain("<div role=\"alert\">", "type=\"checkbox\"")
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

    @Test
    fun `the changed example after the valid one, and then the valid one again`() {
        // A database of its own, because this test saves.
        val own = TestDatabase().withTestdaten()
        startServer(own, clock = TestClock()).use { server ->
            val client = TestClient(server.url()).apply { login("sfink2") }
            val id = own.exampleBlock()

            fun upload(name: String) = client.uploadBewertungen(id, UploadExamples.file(name))

            fun save(
                preview: HttpResponse<String>,
                vararg confirmations: Pair<String, String>,
            ): String {
                val saved = client.saveBewertungen(id, preview, *confirmations)
                assertThat(saved.statusCode()).isEqualTo(303)
                return client.get(saved.location!!).body()
            }

            assertThat(save(upload(UploadExamples.VALID)))
                .contains("10 neu, 0 geändert, 0 unverändert, 0 gelöscht.")
            val changed = upload(UploadExamples.CHANGED)

            assertThat(changed.body()).contains(
                "Die Datei enthält 8 Bewertungen: 0 neu, 2 geändert, 6 unverändert. " +
                    "Wegfallende Bewertungen: 2. Abweichende Namen: 1.",
            )
            assertThat(tableRows(changed.body()).take(9)).containsExactly(
                "Zeile|Matrikelnummer|Name in der Datei|Name im Benutzerverzeichnis",
                "8|100008|Lena Fichte|Lena Kiefer",
                "Nachname|Vorname|Matrikelnummer|Bewertung",
                "Fichte|Paul|100007|krank",
                "Schwarz-Erle|Vera|100009|taeuschung",
                "Zeile|Nachname|Vorname|Matrikelnummer|Bisher|Neu",
                "3|Süßkirsche|Jörg|100002|2,0|1,7",
                "6|Buche|Maria Luisa|100005|4,0|2,0",
                "Zeile|Nachname|Vorname|Matrikelnummer|Bewertung|Änderung",
            )
            assertThat(save(changed, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT))
                .contains("0 neu, 2 geändert, 6 unverändert, 2 gelöscht.", "Bewertungen: 8")

            val again = upload(UploadExamples.VALID)
            assertThat(again.body()).doesNotContain("type=\"checkbox\"")
            assertThat(save(again))
                .contains("2 neu, 2 geändert, 6 unverändert, 0 gelöscht.", "Bewertungen: 10")
            assertThat(
                own.texts(
                    "SELECT typ || ' ' || count(*) FROM pruefungsblock_events " +
                        "WHERE begruendung = 'Bewertungen hochgeladen' GROUP BY typ ORDER BY typ",
                ),
            ).containsExactly(
                "AbweichenderNameBestaetigt 1",
                "BewertungEingetragen 12",
                "BewertungGeaendert 4",
                "BewertungGeloescht 2",
            )
        }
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
            .contains("Die Datei enthält 3 Bewertungen: 3 neu, 0 geändert, 0 unverändert.")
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
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "bewertung",
        ).flatMap {
            database.texts("SELECT '$it ' || t::text FROM $it t ORDER BY 1")
        }

    private companion object {
        val database = TestDatabase().withTestdaten()
        val server = startServer(database, clock = TestClock())
        val pruefungsblock: PruefungsblockId by lazy { database.exampleBlock() }

        /** The Pruefungsblock of the test data to which the examples refer. */
        fun TestDatabase.exampleBlock(): PruefungsblockId {
            val name = "Algorithmen und Datenstrukturen"
            return PruefungsblockId.of(
                texts("SELECT id::text FROM pruefungsblock WHERE namen = ARRAY['$name']").single(),
            )!!
        }

        fun TestDatabase.texts(query: String): List<String> =
            asApplication().connection.use { connection ->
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
