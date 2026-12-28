package sigma

import jakarta.servlet.ServletContext
import org.apache.poi.ss.usermodel.FormulaError
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.web.context.WebApplicationContext
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.io.File
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private const val TITLE = "<h1>Bewertungen hochladen</h1>"

/** Only a file without errors leads to the preview (user story U9). */
private const val PREVIEW_TITLE = "<h1>Bewertungen prüfen</h1>"
private const val FORM_FIELD =
    "<input type=\"file\" id=\"datei\" name=\"datei\" accept=\".xlsx\" " +
        "aria-describedby=\"datei-hinweis\">"
private const val NOT_ACCEPTED = "<p>Die Datei wurde nicht angenommen.</p>"
private const val NOTHING_SAVED = "Bisher ist nichts gespeichert."
private const val NOT_XLSX =
    "Die Datei ist keine lesbare .xlsx-Datei. Eine Datei in einem anderen Format, zum Beispiel " +
        ".csv, speichern Sie bitte in Excel als Excel-Arbeitsmappe (.xlsx)."
private const val ABGESCHLOSSEN =
    "<p>Dieser Prüfungsblock ist abgeschlossen. Es können keine Bewertungen mehr hochgeladen " +
        "werden.</p>"
private const val SOME_UNKNOWN =
    "<p>Unbekannte Matrikelnummern: Bitte lassen Sie diese Zeilen weg und laden Sie die Datei " +
        "noch einmal hoch. Das Prüfungsamt ergänzt die Bewertungen nach dem Abschluss, sobald " +
        "die Personen im Benutzerverzeichnis stehen.</p>"
private const val NONE_KNOWN =
    "<p>Keine Matrikelnummer der Datei ist bekannt. Bitte warten Sie, bis die Personen im " +
        "Benutzerverzeichnis stehen, und laden Sie die Datei dann hoch.</p>"
private const val DEVIATIONS =
    "<p>Diese Namen passen nicht zur Matrikelnummer. Das sind keine Fehler. Bitte prüfen Sie, " +
        "ob die Matrikelnummer stimmt.</p>"
private const val DATE_HINT =
    "Die Zelle ist als Datum formatiert. Excel macht zum Beispiel aus der Eingabe 1.3 den " +
        "1. März. Bitte formatieren Sie die Spalte als Text und tragen Sie die Bewertung neu " +
        "ein, oder verwenden Sie die Vorlage."
private const val TEMPLATE_LINK = "Die <a href=\"$VORLAGE\" download>Vorlage</a>"
private const val SHEET = "xl/worksheets/sheet1.xml"
private const val MEGABYTE = 1024 * 1024
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val KLAUSUR_ID = pruefungsblockId(1)
private val PROJEKT_ID = pruefungsblockId(2)

/** Benotet, with the Pruefer tfischer. */
private val KLAUSUR =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf("Analysis", "Mathematik 1"),
        pruefer = setOf(kennung("tfischer")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B"),
    )
private val PROJEKT =
    KLAUSUR.copy(
        beginn = LocalTime.of(13, 30),
        namen = listOf("Projekt"),
        art = BewertungArt.UNBENOTET,
    )

/** A row for Anna Müller, whom the Benutzerverzeichnis of the tests knows. */
private val MUELLER = listOf(100001, "Anna", "Müller", "1,3")
private val LEFEVRE = listOf(100002, "René", "Lefèvre", "2,0")

/**
 * The upload of the Bewertungen of a Pruefungsblock (user story U8), tested with the complete
 * server and with Excel files that the tests write. The story only checks a file, so every test
 * ends with the same events and derived tables with which it has begun. BewertungenSpeichernTest
 * has the tests for the preview and for saving (user story U9).
 */
class BewertungHochladenTest {
    private val client = TestClient(server.url())
    private lateinit var before: List<List<String>>

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        write(KLAUSUR_ID, PruefungsblockAngelegt(KLAUSUR))
        write(PROJEKT_ID, PruefungsblockAngelegt(PROJEKT))
        client.login("tfischer")
        before = data()
    }

    // ---------- The page ----------

    @Test
    fun `the page shows the Pruefungsblock, the allowed Bewertungen and the form`() {
        val response = client.get(uploadUrl(KLAUSUR_ID))

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(TITLE)
            .contains("<dt>Namen</dt>", "<dd>Analysis</dd>", "<dd>Mathematik 1</dd>")
            .contains("<dd>01.02.2027</dd>", "<dd>08:00 Uhr</dd>", "<dd>benotet</dd>")
            .contains(
                "Erlaubte Bewertungen: 1,0; 1,3; 1,7; 2,0; 2,3; 2,7; 3,0; 3,3; 3,7; 4,0; 4,3; " +
                    "4,7; 5,0; krank; fehlt; taeuschung. Eine Note darf auch mit Punkt " +
                    "geschrieben sein, zum Beispiel 1.3.</p>",
            ).contains("höchstens 5 MB", "höchstens 2000 Bewertungen", "erste Tabellenblatt")
            .contains("<p>Die Datei braucht diese vier Spalten:</p>")
            .contains(
                "<li><strong>Matrikelnummer</strong>, auch Matrikelnr. oder Matr.-Nr.</li>",
                "<li><strong>Vorname</strong></li>",
                "<li><strong>Nachname</strong>, auch Name</li>",
                "<li><strong>Bewertung</strong>, auch Note</li>",
            ).contains("<a href=\"$VORLAGE\" download>Leere Vorlage herunterladen (.xlsx)</a>")
            .contains(
                "<form method=\"post\" action=\"${uploadUrl(KLAUSUR_ID)}\" " +
                    "enctype=\"multipart/form-data\">",
            ).contains("<label for=\"datei\">Excel-Datei</label>", FORM_FIELD)
            .contains("<button name=\"aktion\" value=\"pruefen\">Datei prüfen</button>")
            .contains(
                "<p id=\"datei-hinweis\">Excel-Datei (.xlsx) mit den Spalten Matrikelnummer, " +
                    "Vorname, Nachname und Bewertung, höchstens 5 MB.</p>",
            ).contains(backLink("/pruefungsblock/$KLAUSUR_ID", "Analysis, Mathematik 1"))
            .contains("<a href=\"/pruefungsblock/$KLAUSUR_ID\">Abbrechen</a>")
            .doesNotContain("<div role=\"alert\">", "role=\"status\"", "<table", "bestanden")
        assertUnchanged()
    }

    @Test
    fun `the page of an unbenoteter Pruefungsblock names its Bewertungen`() {
        val html = client.get(uploadUrl(PROJEKT_ID)).body()

        assertThat(html)
            .contains("<dd>Projekt</dd>", "<dd>13:30 Uhr</dd>", "<dd>unbenotet</dd>")
            .contains(
                "<p>Erlaubte Bewertungen: bestanden; nicht bestanden; krank; fehlt; " +
                    "taeuschung.</p>",
            ).doesNotContain("1,0;", "Eine Note")
    }

    @Test
    fun `the page of a Pruefungsblock leads to the upload for whoever may upload`() {
        val link = "<a href=\"${uploadUrl(KLAUSUR_ID)}\">Bewertungen hochladen</a>"
        val page = "/pruefungsblock/$KLAUSUR_ID"
        // Assigned to the Projekt, but not to the Klausur.
        val changed = PROJEKT.copy(pruefer = setOf(kennung("sfischer")))
        write(PROJEKT_ID, PruefungsblockStammdatenGeaendert(PROJEKT, changed))

        assertThat(client.get(page).body()).contains(link)
        assertThat(loggedIn("uhoffmann").get(page).body()).contains(link)
        assertThat(loggedIn("uhoffmann").get("/pruefungsblock/$PROJEKT_ID").body())
            .contains("<a href=\"${uploadUrl(PROJEKT_ID)}\">Bewertungen hochladen</a>")
        assertThat(loggedIn("sfischer").get("/pruefungsblock/$PROJEKT_ID").body())
            .contains("<a href=\"${uploadUrl(PROJEKT_ID)}\">Bewertungen hochladen</a>")
        // With Bewertungen the upload stays possible, after the Abschluss it is not.
        write(KLAUSUR_ID, BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0))
        assertThat(client.get(page).body()).contains(link)
        write(KLAUSUR_ID, PruefungsblockAbgeschlossen(1))
        listOf(client, loggedIn("uhoffmann")).forEach {
            assertThat(it.get(page).body())
                .contains(zustandMark("abgeschlossen"))
                .doesNotContain("hochladen")
        }
    }

    // ---------- A file without errors ----------

    @Test
    fun `a file without errors leads to the preview and saves nothing`() {
        val file =
            bewertungen(
                MUELLER,
                LEFEVRE,
                emptyList(),
                listOf("100003", "Karl-Heinz", "Schmidt-Schulz", 3.7),
                listOf(100004, "Maria Luisa", "Weber", "krank"),
                listOf(100005, "Jörg", "Groß", Formula("ROUND(4.96,0)", 5)),
            )

        val response = upload(file)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(PREVIEW_TITLE, "<p>$NOTHING_SAVED</p>", "<dd>Analysis</dd>")
            .contains("Die Datei enthält 5 Bewertungen: 5 neu, 0 geändert, 0 unverändert.")
            .doesNotContain("<div role=\"alert\">", FORM_FIELD, "Fehler")
        assertThat(tableRows(response.body())).containsExactly(
            "Zeile|Nachname|Vorname|Matrikelnummer|Bewertung|Änderung",
            "2|Müller|Anna|100001|1,3|neu",
            "3|Lefèvre|René|100002|2,0|neu",
            "5|Schmidt-Schulz|Karl-Heinz|100003|3,7|neu",
            "6|Weber|Maria Luisa|100004|krank|neu",
            "7|Groß|Jörg|100005|5,0|neu",
        )
        assertUnchanged()
    }

    @Test
    fun `one Bewertung has the singular, and a name that deviates is no error`() {
        val response = upload(bewertungen(listOf(100001, "Erika", "Muster", "1,0")))

        assertThat(response.body())
            .contains(PREVIEW_TITLE, "<p>$NOTHING_SAVED</p>")
            .contains("Die Datei enthält 1 Bewertung: 1 neu, 0 geändert, 0 unverändert.")
            .contains("Abweichende Namen: 1 Zeile")
            .doesNotContain("<div role=\"alert\">", FORM_FIELD, "Fehler")
        assertUnchanged()
    }

    @Test
    fun `the Pruefungsamt uploads like a Pruefer, also for a Pruefungsblock without Pruefer`() {
        val pruefungsamt = loggedIn("uhoffmann")
        write(
            KLAUSUR_ID,
            PruefungsblockStammdatenGeaendert(KLAUSUR, KLAUSUR.copy(pruefer = emptySet())),
        )
        before = data()

        val page = pruefungsamt.get(uploadUrl(KLAUSUR_ID))
        val response = pruefungsamt.uploadBewertungen(KLAUSUR_ID, bewertungen(MUELLER))

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body()).contains(TITLE, FORM_FIELD)
        assertThat(response.body()).contains(PREVIEW_TITLE, "Die Datei enthält 1 Bewertung: ")
        assertUnchanged()
    }

    @Test
    fun `an unbenoteter Pruefungsblock takes its Bewertungen and rejects a Note`() {
        val valid =
            bewertungen(
                listOf(100001, "Anna", "Müller", "bestanden"),
                listOf(100002, "René", "Lefèvre", "Nicht bestanden"),
                listOf(100003, "Karl-Heinz", "Schmidt-Schulz", "taeuschung"),
            )
        val note = bewertungen(MUELLER)

        assertThat(client.uploadBewertungen(PROJEKT_ID, valid).body())
            .contains(PREVIEW_TITLE, "Die Datei enthält 3 Bewertungen: ")
        assertThat(tableRows(client.uploadBewertungen(PROJEKT_ID, note).body())).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|100001|Anna|Müller|1,3|" +
                "Bewertung: „1,3“ gibt es nur bei benoteten Prüfungsblöcken.",
        )
        assertUnchanged()
    }

    @Test
    fun `a file with 2000 Bewertungen is accepted`() {
        // As many students as the file has rows, and each row with their name.
        sql(
            "INSERT INTO benutzer (kennung, vorname, nachname, rolle, matrikelnummer) " +
                "SELECT 'student' || n, 'Vorname ' || n, 'Nachname', 'student', 200000 + n " +
                "FROM generate_series(1, 2000) n",
        )
        val rows = (1..2000).map { listOf(200000 + it, "Vorname $it", "Nachname", "2,3") }

        val response = upload(bewertungen(*rows.toTypedArray()))

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(PREVIEW_TITLE, "<p>$NOTHING_SAVED</p>")
            .contains("Die Datei enthält 2000 Bewertungen: 2000 neu, 0 geändert, 0 unverändert.")
        assertUnchanged()
    }

    // ---------- A rejected file ----------

    @Test
    fun `a rejected file shows all errors of all rows and the names that do not fit`() {
        val invisible = "Schmidt\u200BSchulz"
        val rows =
            listOf(
                UPLOAD_HEADERS,
                MUELLER,
                listOf(null, "René", "Lefèvre", "2,0"),
                listOf(100003),
                listOf(100002, "René", "Lefèvre", Formula("1+1", 2)),
                listOf(100004, "Maria Luisa", "Weber"),
                listOf(LocalTime.of(10, 0), "Jörg", "Groß", LocalDate.of(2027, 3, 1)),
                listOf(100001.5, "Anna", "Müller", "1,0"),
                listOf("12a", "Anna", "Müller", "1,0"),
                listOf(100001, "Hanna", "Müller", "1,0"),
                listOf(999999, "Erika", "Muster", "1,0"),
                listOf(100006, "x".repeat(101), invisible, "1,0"),
                listOf(100005, "Georg", "Groß", "1,34"),
                listOf(100007, "Thi Mai", "Nguyen", "bestanden"),
                listOf(100009, "Sean", "OBrien", 1.5),
                listOf(100008, "Hans", "Wurst", "2,0"),
            )
        val written =
            xlsx(rows) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(5).createCell(3)
                cell.setCellErrorValue(FormulaError.REF.code)
            }
        // Nobody has calculated the formula: the file has no value for it.
        val withoutValue = written.entry(SHEET).replace(Regex("(</f>)<v>[^<]*</v>"), "$1")
        val file = written.withEntries(SHEET to withoutValue.toByteArray())

        val response = upload(file)
        val html = response.body()

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(html)
            .contains(TITLE, FORM_FIELD)
            .contains("<p>Die Datei wurde nicht angenommen: 13 Zeilen enthalten Fehler.</p>")
            .contains(SOME_UNKNOWN, DEVIATIONS)
            .contains("<caption id=\"fehler-titel\">Fehler in der Datei: 13 Zeilen</caption>")
            .contains("<caption id=\"namen-titel\">Abweichende Namen: 3 Zeilen</caption>")
            .doesNotContain(NONE_KNOWN, "role=\"status\"", PREVIEW_TITLE, NOTHING_SAVED)
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "3||René|Lefèvre|2,0|Matrikelnummer fehlt.",
            "4|100003||||Vorname fehlt.;Nachname fehlt.;Bewertung fehlt.",
            "5|100002|René|Lefèvre||Bewertung: Die Formel hat keinen gespeicherten Wert. " +
                "Bitte öffnen Sie die Datei in Excel und speichern Sie sie neu.",
            "6|100004|Maria Luisa|Weber|#REF!|Bewertung: Die Zelle enthält den Fehlerwert „#REF!“.",
            "7||Jörg|Groß||Matrikelnummer: Die Zelle ist als Datum oder Uhrzeit formatiert.;" +
                "Bewertung: $DATE_HINT",
            "8|100001.5|Anna|Müller|1,0|Matrikelnummer: „100001.5“ hat Nachkommastellen.",
            "9|12a|Anna|Müller|1,0|Matrikelnummer: „12a“ ist keine Matrikelnummer. Sie besteht " +
                "aus höchstens 15 Ziffern und beginnt nicht mit 0.",
            "10|100001|Hanna|Müller|1,0|Matrikelnummer: Sie steht schon in Zeile 2.",
            "11|999999|Erika|Muster|1,0|Matrikelnummer: „999999“ ist nicht bekannt.",
            "12|100006|${"x".repeat(101)}|$invisible|1,0|Vorname: Er hat mehr als 100 Zeichen.;" +
                "Nachname: Er enthält unsichtbare Zeichen.",
            "13|100005|Georg|Groß|1,34|" +
                "Bewertung: „1,34“ hat zu viele Nachkommastellen. Gerundet wird nicht.",
            "14|100007|Thi Mai|Nguyen|bestanden|" +
                "Bewertung: „bestanden“ gibt es nur bei unbenoteten Prüfungsblöcken.",
            "15|100009|Sean|OBrien|1.5|Bewertung: „1.5“ ist keine zulässige Bewertung.",
            "Zeile|Matrikelnummer|Name in der Datei|Name im Benutzerverzeichnis",
            "10|100001|Hanna Müller|Anna Müller",
            "13|100005|Georg Groß|Jörg Groß",
            "16|100008|Hans Wurst|Lars van den Berg",
        )
        // Tables that scroll in a region of their own, which the keyboard reaches.
        val region = "<div class=\"tabelle\" role=\"region\" aria-labelledby"
        assertThat(html).contains(
            "$region=\"fehler-titel\" tabindex=\"0\">",
            "$region=\"namen-titel\" tabindex=\"0\">",
            "<th scope=\"col\">Fehler</th>",
            "<th scope=\"row\">3</th>",
        )
        // The alert comes first, then the errors, then the names.
        assertThat(html.indexOf("<div role=\"alert\">")).isLessThan(html.indexOf("fehler-titel"))
        assertThat(html.indexOf("fehler-titel")).isLessThan(html.indexOf("namen-titel"))
        assertThat(html.indexOf("namen-titel")).isLessThan(html.indexOf(FORM_FIELD))
        assertUnchanged()
    }

    @Test
    fun `a number in a date format of another language is no Note`() {
        // Format 55 is a date in Korean. The file names only its number.
        val file =
            xlsx(listOf(UPLOAD_HEADERS, listOf(100001, "Anna", "Müller", 2))) { workbook ->
                val cell = workbook.getSheetAt(0).getRow(1).getCell(3)
                cell.cellStyle = workbook.createCellStyle().apply { dataFormat = 55 }
            }

        val html = upload(file).body()

        assertThat(html).contains("1 Zeile enthält Fehler.").doesNotContain(PREVIEW_TITLE)
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|100001|Anna|Müller||Bewertung: $DATE_HINT",
        )
        assertUnchanged()
    }

    @Test
    fun `a number in a date format of another calendar is no Note`() {
        // The Japanese and the Taiwanese calendar, in formats that the file defines itself.
        val formats = listOf("[\$-411]ge.m.d", "[\$-404]e/m/d")
        val file =
            xlsx(
                listOf(
                    UPLOAD_HEADERS,
                    listOf(100001, "Anna", "Müller", 2),
                    listOf(100005, "Jörg", "Groß", 2),
                ),
            ) { workbook ->
                formats.forEachIndexed { i, format ->
                    val cell = workbook.getSheetAt(0).getRow(i + 1).getCell(3)
                    cell.cellStyle = workbook.styleWithOwnFormat(format)
                }
            }

        val html = upload(file).body()

        assertThat(html).contains("2 Zeilen enthalten Fehler.").doesNotContain(PREVIEW_TITLE)
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|100001|Anna|Müller||Bewertung: $DATE_HINT",
            "3|100005|Jörg|Groß||Bewertung: $DATE_HINT",
        )
        assertUnchanged()
    }

    @Test
    fun `one row with an error has the singular, and no table of names without a deviation`() {
        val html =
            upload(
                bewertungen(MUELLER, LEFEVRE + "x", listOf(100002, "René", "Lefèvre")),
            ).body()

        assertThat(html)
            .contains("<p>Die Datei wurde nicht angenommen: 1 Zeile enthält Fehler.</p>")
            .contains("<caption id=\"fehler-titel\">Fehler in der Datei: 1 Zeile</caption>")
            .doesNotContain("Abweichende Namen", "namen-titel", DEVIATIONS)
            .doesNotContain("Unbekannte Matrikelnummern", NONE_KNOWN)
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "4|100002|René|Lefèvre||Matrikelnummer: Sie steht schon in Zeile 3.;Bewertung fehlt.",
        )
        assertUnchanged()
    }

    @Test
    fun `a file without any known Matrikelnummer gets the hint to wait`() {
        val file =
            bewertungen(
                listOf(999998, "Erika", "Muster", "1,0"),
                listOf(999999, "Max", "Muster", "6"),
            )

        val html = upload(file).body()

        assertThat(html)
            .contains("<p>Die Datei wurde nicht angenommen: 2 Zeilen enthalten Fehler.</p>")
            .contains(NONE_KNOWN)
            .doesNotContain("Unbekannte Matrikelnummern", "Abweichende Namen")
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|999998|Erika|Muster|1,0|Matrikelnummer: „999998“ ist nicht bekannt.",
            "3|999999|Max|Muster|6|Matrikelnummer: „999999“ ist nicht bekannt.;" +
                "Bewertung: „6“ ist keine zulässige Bewertung.",
        )
        assertUnchanged()
    }

    @Test
    fun `the page shows 200 characters of a long cell and of a long value in a sentence`() {
        val long = "検".repeat(300)
        val shown = "検".repeat(200) + "…"

        val html = upload(bewertungen(listOf(long, long, long, long))).body()

        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "2|$shown|$shown|$shown|$shown|" +
                "Matrikelnummer: „$shown“ ist keine Matrikelnummer. Sie besteht aus höchstens " +
                "15 Ziffern und beginnt nicht mit 0.;" +
                "Vorname: Er hat mehr als 100 Zeichen.;Nachname: Er hat mehr als 100 Zeichen.;" +
                "Bewertung: „$shown“ ist keine zulässige Bewertung.",
        )
        assertThat(html).doesNotContain("検".repeat(201))
    }

    // ---------- Errors of the file ----------

    @Test
    fun `a file that has no rows shows its error at the top, linked to the field`() {
        val header = UPLOAD_HEADERS
        val bomb = zip(mapOf(SHEET to ByteArray(50 * MEGABYTE)))
        val files =
            listOf(
                "Matrikelnummer;Vorname;Nachname;Bewertung\n100001;Anna;Müller;1,3".toByteArray() to
                    NOT_XLSX,
                zip(mapOf("text.txt" to ByteArray(10))) to NOT_XLSX,
                xls(listOf(UPLOAD_HEADERS, MUELLER.map { "$it" })) to
                    "Die Datei hat das alte Excel-Format (.xls). Bitte speichern Sie sie in " +
                    "Excel als Excel-Arbeitsmappe (.xlsx).",
                withPassword(bewertungen(MUELLER)) to
                    "Die Datei ist mit einem Passwort geschützt. Bitte speichern Sie sie ohne " +
                    "Passwort.",
                bomb to "Die Datei ist entpackt größer als 4 MB.",
                bewertungen() to "Die Datei enthält keine einzige Bewertung.",
                bewertungen(emptyList(), listOf(" ", "", null, "  ")) to
                    "Die Datei enthält keine einzige Bewertung.",
                bewertungen(
                    *(1..2001).map { listOf(100000 + it, "A", "B", "1,0") }.toTypedArray(),
                ) to
                    "Die Datei enthält mehr als 2000 Bewertungen.",
                bewertungen(
                    *(1..40).map { listOf(it, "a".repeat(30_000), "B", "1,0") }.toTypedArray(),
                ) to
                    "Die Datei enthält zu viel Text.",
            )
        val columns =
            listOf(
                xlsx(listOf(header - "Bewertung", MUELLER)) to
                    "In der ersten Zeile fehlt die Spalte Bewertung.</a> $TEMPLATE_LINK " +
                    "enthält alle Spalten.",
                xlsx(listOf(listOf("Nachname", "Punkte"), MUELLER)) to
                    "In der ersten Zeile fehlen die Spalten Matrikelnummer, Vorname und " +
                    "Bewertung.</a> $TEMPLATE_LINK enthält alle Spalten.",
                // A title above the headers: the first row has none of them.
                xlsx(listOf(listOf("Analysis"), header, MUELLER)) to
                    "In der ersten Zeile fehlen die Spalten Matrikelnummer, Vorname, Nachname " +
                    "und Bewertung.</a> $TEMPLATE_LINK enthält alle Spalten.",
                xlsx(listOf(header + "vorname", MUELLER)) to
                    "Die Spalte Vorname kommt in der ersten Zeile mehrfach vor.</a> " +
                    "$TEMPLATE_LINK enthält jede Spalte einmal.",
                xlsx(listOf(header + "Note", MUELLER)) to
                    "Die Spalte Bewertung kommt in der ersten Zeile mehrfach vor. Für sie " +
                    "zählen die Überschriften Bewertung und Note.</a> $TEMPLATE_LINK enthält " +
                    "jede Spalte einmal.",
                xlsx(listOf(header + "Name" + "Matr.-Nr." + "VORNAME", MUELLER)) to
                    "Die Spalten Matrikelnummer, Vorname und Nachname kommen in der ersten " +
                    "Zeile mehrfach vor. Für sie zählen die Überschriften Matrikelnummer, " +
                    "Matrikelnr., Matr.-Nr., Vorname, Nachname und Name.</a> $TEMPLATE_LINK " +
                    "enthält jede Spalte einmal.",
            )

        files.forEach { (file, error) ->
            val response = upload(file)

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body())
                .contains(TITLE, FORM_FIELD, "<div role=\"alert\">")
                .contains("<p><a href=\"#datei\">$error</a></p>", NOT_ACCEPTED)
                .doesNotContain("<table", "role=\"status\"", PREVIEW_TITLE)
        }
        columns.forEach { (file, error) ->
            val response = upload(file)

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body())
                .contains(TITLE, FORM_FIELD, "<div role=\"alert\">")
                .contains("<p><a href=\"#datei\">$error</p>", NOT_ACCEPTED)
                .doesNotContain("<table", "role=\"status\"", PREVIEW_TITLE)
        }
        assertUnchanged()
    }

    @Test
    fun `the content decides what an xlsx file is, not its name or the type that is claimed`() {
        val file = FormFile(bewertungen(MUELLER), name = "notizen.txt", type = "text/plain")
        val text = FormFile("Matrikelnummer;Bewertung".toByteArray(), name = "bewertungen.xlsx")

        assertThat(upload(file).body()).contains(PREVIEW_TITLE, "Die Datei enthält 1 Bewertung: ")
        assertThat(upload(text).body()).contains(NOT_XLSX, NOT_ACCEPTED)
    }

    @Test
    fun `without a file the page asks for one`() {
        val url = uploadUrl(KLAUSUR_ID)
        val responses =
            listOf(
                client.postMultipart(url, client.csrf("/"), PRUEFEN),
                // A browser sends this if no file is chosen.
                client.postMultipart(
                    url,
                    client.csrf("/"),
                    PRUEFEN,
                    "datei" to FormFile(ByteArray(0), name = ""),
                ),
                client.postMultipart(url, client.csrf("/"), PRUEFEN, "datei" to "a text"),
                client.post(url, client.csrf("/"), PRUEFEN, "datei" to "a text"),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(TITLE, FORM_FIELD)
                .contains("<p><a href=\"#datei\">Bitte wählen Sie eine Datei aus.</a></p>")
                .doesNotContain(NOT_ACCEPTED, "<table", "role=\"status\"")
        }
        assertUnchanged()
    }

    @Test
    fun `a file of more than 5 MB gets a page of its own and is never written to disk`() {
        val context = (server as WebApplicationContext).servletContext!!
        val uploads = context.getAttribute(ServletContext.TEMPDIR) as File
        // Random bytes, which no compression makes smaller.
        val bytes =
            java.util.Random(1).let { random ->
                ByteArray(6 * MEGABYTE).also(random::nextBytes)
            }

        val accepted = upload(bytes.copyOf(5 * MEGABYTE))
        val tooLarge = listOf(5 * MEGABYTE + 1, 6 * MEGABYTE).map { upload(bytes.copyOf(it)) }

        assertThat(accepted.statusCode()).isEqualTo(200)
        assertThat(accepted.body()).contains(TITLE, NOT_XLSX)
        tooLarge.forEach {
            assertThat(it.statusCode()).isEqualTo(413)
            assertThat(it.body())
                .contains("<h1>Datei zu groß</h1>")
                .contains(
                    "<p>Die Datei ist größer als 5 MB. Sie wurde nicht geprüft, und es wurde " +
                        "nichts gespeichert.</p>",
                ).contains("Thomas Fischer <small>Rolle: Prüfer*in</small>")
        }
        assertThat(uploads).isDirectory()
        assertThat(uploads.walk().filter { it.isFile }.toList()).isEmpty()
        // The Sitzung goes on.
        assertThat(client.get(uploadUrl(KLAUSUR_ID)).statusCode()).isEqualTo(200)
        assertUnchanged()
    }

    // ---------- Permissions ----------

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "sfischer"])
    fun `whoever must not upload gets the answer of an unknown address`(kennung: String) {
        val other = loggedIn(kennung)
        val url = uploadUrl(KLAUSUR_ID)
        val notFound = other.get("/pruefungsblock/gibt-es-nicht")
        val notFoundForPost = other.postMultipart("/gibt-es-nicht", other.csrf("/"))

        val answers =
            listOf(
                other.get(url),
                other.uploadBewertungen(KLAUSUR_ID, bewertungen(MUELLER)),
                other.uploadBewertungen(KLAUSUR_ID, bewertungen(listOf("x"))),
                other.uploadBewertungen(KLAUSUR_ID, "kein Excel".toByteArray()),
                other.postMultipart(url, other.csrf("/"), PRUEFEN),
                other.postMultipart(url, other.csrf("/")),
                other.post(url, other.csrf("/")),
            )

        assertThat(notFound.statusCode()).isEqualTo(404)
        assertThat(notFound.body()).contains("Seite nicht gefunden", "Diese Seite gibt es nicht.")
        assertThat(withoutToken(notFoundForPost)).isEqualTo(withoutToken(notFound))
        answers.forEachIndexed { index, answer ->
            assertThat(answer.statusCode()).describedAs("request $index").isEqualTo(404)
            assertThat(withoutToken(answer))
                .describedAs("request $index")
                .isEqualTo(withoutToken(notFound))
        }
        // The link is only there for those who may follow it.
        assertThat(other.get("/pruefungsblock/$KLAUSUR_ID").body()).doesNotContain("hochladen")
        assertUnchanged()
    }

    @Test
    fun `an invalid ID, an unknown ID and a removed Pruefungsblock are unknown addresses`() {
        write(PROJEKT_ID, PruefungsblockEntfernt(PROJEKT))
        before = data()
        val pruefungsamt = loggedIn("uhoffmann")
        val notFound = pruefungsamt.get("/pruefungsblock/gibt-es-nicht")
        val ids =
            listOf(
                "$PROJEKT_ID",
                "${pruefungsblockId(99)}",
                "$KLAUSUR_ID".uppercase().replace("0", "A"),
                "1",
                "$KLAUSUR_ID ",
            )

        ids.forEach { id ->
            val url = "/pruefungsblock/${id.replace(" ", "%20")}/hochladen"
            val answers =
                listOf(
                    pruefungsamt.get(url),
                    pruefungsamt.postMultipart(
                        url,
                        pruefungsamt.csrf("/"),
                        PRUEFEN,
                        "datei" to bewertungen(MUELLER),
                    ),
                )

            answers.forEach {
                assertThat(it.statusCode()).describedAs(id).isEqualTo(404)
                assertThat(withoutToken(it)).describedAs(id).isEqualTo(withoutToken(notFound))
            }
        }
        assertUnchanged()
    }

    @Test
    fun `a Pruefer who loses the assignment after opening the page uploads nothing`() {
        val page = client.get(uploadUrl(KLAUSUR_ID))
        val token = client.csrf("/")
        val without = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, without))
        before = data()

        val response =
            client.postMultipart(
                uploadUrl(KLAUSUR_ID),
                token,
                PRUEFEN,
                "datei" to bewertungen(MUELLER),
            )

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(response.body()).contains("Seite nicht gefunden").doesNotContain("Analysis")
        // The Pruefer who has come uploads at once.
        assertThat(loggedIn("sfischer").uploadBewertungen(KLAUSUR_ID, bewertungen(MUELLER)).body())
            .contains(PREVIEW_TITLE, "Die Datei enthält 1 Bewertung: ")
        assertUnchanged()
    }

    @Test
    fun `a Benutzer who loses the Rolle Pruefer uploads nothing`() {
        val token = client.csrf("/")
        sql("UPDATE benutzer SET rolle = NULL WHERE kennung = 'tfischer'")

        val response =
            client.postMultipart(
                uploadUrl(KLAUSUR_ID),
                token,
                PRUEFEN,
                "datei" to bewertungen(MUELLER),
            )

        assertThat(response.statusCode()).isNotEqualTo(200)
        assertThat(response.body()).doesNotContain(PREVIEW_TITLE, "Analysis")
        assertUnchanged()
    }

    @Test
    fun `after the Abschluss the page has no form, and a file is not read`() {
        write(
            KLAUSUR_ID,
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
            PruefungsblockAbgeschlossen(1),
        )
        before = data()
        val pruefungsamt = loggedIn("uhoffmann")

        val pages =
            listOf(
                client.get(uploadUrl(KLAUSUR_ID)),
                client.uploadBewertungen(KLAUSUR_ID, bewertungen(LEFEVRE)),
                // A file with errors is not read either.
                client.uploadBewertungen(KLAUSUR_ID, "kein Excel".toByteArray()),
                client.postMultipart(uploadUrl(KLAUSUR_ID), client.csrf("/"), PRUEFEN),
                pruefungsamt.get(uploadUrl(KLAUSUR_ID)),
                pruefungsamt.uploadBewertungen(KLAUSUR_ID, bewertungen(LEFEVRE)),
            )

        pages.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(TITLE, ABGESCHLOSSEN, "<dd>Analysis</dd>")
                .contains(backLink("/pruefungsblock/$KLAUSUR_ID", "Analysis, Mathematik 1"))
                .doesNotContain("<form method=\"post\" action=\"${uploadUrl(KLAUSUR_ID)}\"")
                .doesNotContain(
                    "id=\"datei\"",
                    "<div role=\"alert\">",
                    "role=\"status\"",
                    "Vorlage",
                    "Abbrechen",
                ).doesNotContain(PREVIEW_TITLE, "nicht angenommen")
        }
        assertThat(withoutToken(pages[1])).isEqualTo(withoutToken(pages[0]))
        assertUnchanged()
    }

    // ---------- Protection ----------

    @Test
    fun `the form needs a CSRF token`() {
        val url = uploadUrl(KLAUSUR_ID)
        val file = bewertungen(MUELLER)

        val responses =
            listOf(
                client.postMultipart(url, PRUEFEN, "datei" to file),
                client.postMultipart(url, "_csrf" to "falsch", PRUEFEN, "datei" to file),
                client.post(url, PRUEFEN),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Formular veraltet").doesNotContain(PREVIEW_TITLE)
        }
        assertUnchanged()
    }

    @Test
    fun `without a login the page and an upload lead to the login`() {
        val anonymous = TestClient(server.url())

        val responses =
            listOf(
                anonymous.get(uploadUrl(KLAUSUR_ID)),
                anonymous.postMultipart(
                    uploadUrl(KLAUSUR_ID),
                    PRUEFEN,
                    "datei" to bewertungen(MUELLER),
                ),
            )

        responses.forEach {
            assertThat(it.statusCode()).isIn(302, 303)
            assertThat(it.location).startsWith("/login")
        }
        assertThat(anonymous.cookie).isNull()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and nothing of a file is in an address or in the log`(
        output: CapturedOutput,
    ) {
        val html = "<script>x</script>"
        val secret = "Geheimname"
        sql(
            "UPDATE benutzer SET nachname = '$html', vorname = '$secret' " +
                "WHERE kennung = 'amueller'",
        )
        val rejected =
            bewertungen(
                listOf(100001, "Other<b>", html, "$html$secret"),
                listOf("$html$secret", html, secret, "1,0"),
                listOf(100002, secret, secret, "1,0"),
                listOf(777777, secret, secret, "1,0"),
            )
        val accepted =
            bewertungen(listOf(100001, secret, html, "1,0"), listOf(100002, secret, secret, "5,0"))

        val pages =
            listOf(
                upload(FormFile(rejected, name = "$secret.xlsx", type = "text/$secret")),
                upload(FormFile(accepted, name = "$secret.xlsx")),
                upload(FormFile("$secret$html 100001".toByteArray(), name = "$secret.xlsx")),
                upload(
                    FormFile(xlsx(listOf(listOf(secret, html), MUELLER)), name = "$secret.xlsx"),
                ),
            )

        assertThat(tableRows(pages[0].body())).contains(
            "2|100001|Other<b>|$html|$html$secret|" +
                "Bewertung: „$html$secret“ ist keine zulässige Bewertung.",
            "2|100001|Other<b> $html|$secret $html",
            "4|100002|$secret $secret|René Lefèvre",
        )
        assertThat(pages[0].body()).contains("&lt;script&gt;x&lt;/script&gt;", secret)
        assertThat(pages[1].body()).contains(PREVIEW_TITLE, "Die Datei enthält 2 Bewertungen: ")
        pages.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).doesNotContain(html, "<b>")
            assertThat(addresses(it.body()).joinToString())
                .doesNotContain(secret, "script", "100001", "777777", "$secret.xlsx")
        }
        assertThat(tableRows(pages[1].body())).contains("3|100002|$secret $secret|René Lefèvre")
        assertThat(pages.drop(2).joinToString { it.body() }).doesNotContain(secret, "777777")
        assertThat(output.all).doesNotContain(secret, "script", "100001", "100002", "777777")
        assertUnchanged()
    }

    // ---------- Helpers ----------

    /** The assigned Pruefer sends the file for the benoteter Pruefungsblock. */
    private fun upload(file: Any): HttpResponse<String> = client.uploadBewertungen(KLAUSUR_ID, file)

    private fun assertUnchanged() {
        assertThat(data()).isEqualTo(before)
    }

    private fun write(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun addresses(html: String): Set<String> =
        Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toSet()

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    /** Everything that saving Bewertungen could change. */
    private fun data(): List<List<String>> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ).map { rows("SELECT t::text FROM $it t ORDER BY 1") }

    private fun rows(query: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(query).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private companion object {
        val database = TestDatabase().withBenutzer()
        val server = startServer(database, clock = TestClock())
        val repository =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
