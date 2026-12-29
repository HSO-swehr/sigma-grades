package sigma

import jakarta.servlet.ServletContext
import org.assertj.core.api.Assertions.assertThat
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.web.context.WebApplicationContext
import sigma.adapter.persistence.EventLog
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.io.File
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val LISTE = "/pruefungsbloecke"
private const val UPLOAD_TITLE = "<h1>Liste von Prüfungsblöcken importieren</h1>"
private const val PREVIEW_TITLE = "<h1>Import prüfen</h1>"
private const val NOT_SAVED = "<p>Es wurde nichts gespeichert.</p>"
private const val BUTTON = ">Import bestätigen</button>"
private const val NOTHING_TO_DO = "<p>Es gibt nichts zu importieren.</p>"
private const val DIFFERS =
    "Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert hat. Das kann eine " +
        "andere Änderung, ein anderer Import oder ein doppelter Klick auf die Bestätigung " +
        "gewesen sein. Unten steht der neue Stand."
private const val INVALID_PREVIEW =
    "Die Vorschau ließ sich nicht lesen. Bitte laden Sie die Datei noch einmal hoch."
private const val NOT_XLSX = "Die Datei ist keine lesbare .xlsx-Datei."
private const val TOO_MUCH_TEXT =
    "Die Liste enthält zu viel Text. Bitte teilen Sie sie auf mehrere Dateien auf."
private const val TOO_LARGE =
    "Die Datei ist größer als 5 MB. Sie wurde nicht geprüft, und es wurde nichts gespeichert."
private const val EXISTS =
    "Es gibt schon einen Prüfungsblock mit demselben Datum, demselben Beginn und denselben Namen"
private const val LOCKED =
    "Datum, Beginn, Namen und Art der Bewertung lassen sich nicht ändern, solange Bewertungen " +
        "vorhanden sind."
private const val INVALID_NAMEN =
    "Namen: Die Zelle braucht mindestens einen und höchstens 20 Namen, getrennt durch " +
        "senkrechte Striche. Ein Name hat höchstens 200 Zeichen und keine unsichtbaren Zeichen."

/** The status of a row in the preview. */
private const val CREATED = "neu"
private const val WILL_CHANGE = "geändert"
private const val STAYS = "unverändert"
private const val REJECTED = "abgelehnt"
private const val MEGABYTE = 1024 * 1024
private val CHECK = "aktion" to "pruefen"
private val CONFIRM = "aktion" to "importieren"
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val A = pruefungsblockId(1)
private val B = pruefungsblockId(2)
private val C = pruefungsblockId(3)

/** What [line] with its default values says. */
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

/** A row of a list of Pruefungsbloecke, in the order of [IMPORT_HEADERS]. */
private fun line(
    id: Any? = null,
    datum: Any = "01.02.2027",
    beginn: Any = "08:00",
    namen: String = "Analysis|Mathematik 1",
    pruefer: String = "tfischer,bkoenig",
    art: String = "benotet",
    studiengaenge: String = "AI-B,WIN-B",
): List<Any?> = listOf(id?.toString(), datum, beginn, namen, pruefer, art, studiengaenge)

/**
 * The import of a list of Pruefungsbloecke (user story U20), tested with the complete server and
 * with Excel files that the tests write.
 */
class PruefungsblockImportTest {
    private val client = TestClient(server.url())

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        client.login("uhoffmann")
    }

    // ---------- Upload and preview ----------

    @Test
    fun `the page for the upload describes the list and sends a file`() {
        val response = client.get(IMPORT)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(UPLOAD_TITLE)
            .contains("<form method=\"post\" action=\"$IMPORT\" enctype=\"multipart/form-data\">")
            .contains("<label for=\"datei\">Excel-Datei</label>")
            .contains(
                "<input type=\"file\" id=\"datei\" name=\"datei\" accept=\".xlsx\" " +
                    "aria-describedby=\"datei-hinweis\">",
                "<p id=\"datei-hinweis\">Excel-Datei (.xlsx) mit den Spalten ID, Datum, Beginn, " +
                    "Namen, Prüfer*innen, Art und Studiengänge, höchstens 5 MB.</p>",
            ).contains("<button name=\"aktion\" value=\"pruefen\">Datei prüfen</button>")
            .contains(backLink(LISTE, "Prüfungsblöcke"), "<a href=\"$LISTE\">Abbrechen</a>")
            .contains("höchstens 5 MB", "höchstens 2000 Prüfungsblöcke")
            .contains("<strong>Prüfer*innen:</strong>", "<strong>Studiengänge:</strong>")
            .doesNotContain("<div role=\"alert\">")
    }

    @Test
    fun `the preview names the numbers, and nothing is stored before the confirmation`() {
        val file =
            importList(
                line(),
                line(id = B, beginn = LocalTime.of(9, 0)),
                // A further column and an empty row are skipped.
                line(datum = LocalDate.of(2027, 2, 2)) + "Bemerkung",
                emptyList(),
                line(datum = "3.2.2027", pruefer = "", studiengaenge = ""),
            )

        val response = upload(file)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(PREVIEW_TITLE)
            .contains("<p>Bisher ist nichts gespeichert.</p>")
            .contains(
                "<p id=\"zahlen\">4 Prüfungsblöcke werden neu erstellt. 0 bereits existierende " +
                    "werden geändert, 0 bleiben unverändert. 0 Zeilen aus der Datei werden " +
                    "abgelehnt.</p>",
            ).contains(BUTTON)
            .contains("<a href=\"#bestaetigung\">Zur Bestätigung</a>")
            .contains("<a href=\"$IMPORT\">Andere Datei wählen, ohne zu speichern</a>")
            .doesNotContain("<div role=\"alert\">", NOTHING_TO_DO)
        // Neither Pruefungsbloecke nor permissions exist yet.
        assertThat(data().flatten()).isEmpty()
        assertThat(loggedIn("tfischer").get(LISTE).body()).doesNotContain("Analysis")
    }

    @Test
    fun `the numbers have singular and plural`() {
        write(A, PruefungsblockAngelegt(ANALYSIS))
        write(B, PruefungsblockAngelegt(ALGEBRA))
        val file =
            importList(
                line(id = A),
                line(id = B, beginn = "13:30", namen = "Algebra", pruefer = "gwagner"),
                line(beginn = "10:00"),
                line(beginn = "11:00", art = "?"),
            )

        assertThat(upload(file).body()).contains(
            "<p id=\"zahlen\">1 Prüfungsblock wird neu erstellt. 1 bereits existierender wird " +
                "geändert, 1 bleibt unverändert. 1 Zeile aus der Datei wird abgelehnt.</p>",
        )
        val list = follow(import(file))
        assertThat(list.body()).contains(
            "<p role=\"status\">Der Import ist gespeichert: 1 Prüfungsblock wurde neu erstellt. " +
                "1 bereits existierender wurde geändert, 1 bleibt unverändert. 1 Zeile aus der " +
                "Datei wurde abgelehnt.</p>",
        )
    }

    // ---------- Import ----------

    @Test
    fun `the import writes complete events as one Aenderungsvorgang`() {
        val geometrie =
            ANALYSIS.copy(
                namen = listOf("Geometrie"),
                pruefer = setOf(kennung("gwagner")),
            )
        write(A, PruefungsblockAngelegt(ANALYSIS))
        write(
            B,
            PruefungsblockAngelegt(ALGEBRA),
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.KRANK),
        )
        write(C, PruefungsblockAngelegt(geometrie))
        val changedA =
            PruefungsblockStammdaten(
                datum = LocalDate.of(2027, 7, 8),
                beginn = LocalTime.of(10, 15),
                namen = listOf("Analysis 2", "Mathematik 2"),
                pruefer = setOf(kennung("cdupont")),
                art = BewertungArt.UNBENOTET,
                studiengaenge = studiengangIds("AKI-B"),
            )
        val changedB =
            ALGEBRA.copy(
                pruefer = setOf(kennung("sfischer")),
                studiengaenge = emptySet(),
            )
        val withId = pruefungsblockId(0xabc)
        val statistik = ANALYSIS.copy(namen = listOf("Statistik"), pruefer = emptySet())
        val logik = ANALYSIS.copy(beginn = LocalTime.of(16, 0), namen = listOf("Logik"))
        val before = rows("SELECT id FROM pruefungsblock_events")

        val response =
            import(
                importList(
                    line(
                        A,
                        LocalDate.of(2027, 7, 8),
                        LocalTime.of(10, 15),
                        "Analysis 2|Mathematik 2",
                        "cdupont",
                        "unbenotet",
                        "AKI-B",
                    ),
                    line(
                        id = B,
                        beginn = "13:30",
                        namen = "Algebra",
                        pruefer = "sfischer",
                        studiengaenge = "",
                    ),
                    line(id = C, namen = "Geometrie", pruefer = "gwagner"),
                    line(id = "$withId".uppercase(), namen = "Statistik", pruefer = ""),
                    line(beginn = "16:00", namen = "Logik"),
                    line(id = pruefungsblockId(9), beginn = "17:00", pruefer = "xmuster"),
                    line(beginn = "18:00", art = ""),
                ),
            )

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(LISTE)
        val created =
            rows("SELECT id FROM pruefungsblock").map { PruefungsblockId.of(it)!! } -
                setOf(A, B, C, withId)
        assertThat(created).hasSize(1)
        val new = created.single()
        assertThat(
            rows(
                "SELECT pruefungsblock_id, nummer, typ, daten_version, zeitpunkt = " +
                    "'2026-12-23T08:00Z', " +
                    "kennung, rolle, begruendung FROM pruefungsblock_events " +
                    "WHERE NOT id = ANY('{${before.joinToString(",")}}') ORDER BY 1",
            ),
        ).containsExactlyInAnyOrder(
            "$A|2|PruefungsblockStammdatenGeaendert|1|t|uhoffmann|pruefungsamt|Prüfungsblöcke " +
                "importiert",
            "$B|3|PruefungsblockStammdatenGeaendert|1|t|uhoffmann|pruefungsamt|Prüfungsblöcke " +
                "importiert",
            "$withId|1|PruefungsblockAngelegt|1|t|uhoffmann|pruefungsamt|Prüfungsblöcke importiert",
            "$new|1|PruefungsblockAngelegt|1|t|uhoffmann|pruefungsamt|Prüfungsblöcke importiert",
        )
        // One Aenderungsvorgang for all of them, another one than those before.
        assertThat(
            rows(
                "SELECT count(DISTINCT vorgang_id), count(DISTINCT zeitpunkt), count(*) " +
                    "FROM pruefungsblock_events WHERE begruendung = 'Prüfungsblöcke importiert'",
            ),
        ).containsExactly("1|1|4")
        assertThat(
            rows("SELECT count(DISTINCT vorgang_id) FROM pruefungsblock_events"),
        ).containsExactly("4")
        // Old and new values.
        assertThat(events(A)).containsExactly(
            PruefungsblockAngelegt(ANALYSIS),
            PruefungsblockStammdatenGeaendert(ANALYSIS, changedA),
        )
        assertThat(events(B).last()).isEqualTo(PruefungsblockStammdatenGeaendert(ALGEBRA, changedB))
        assertThat(events(withId)).containsExactly(PruefungsblockAngelegt(statistik))
        assertThat(events(new)).containsExactly(PruefungsblockAngelegt(logik))
        // An unchanged Pruefungsblock and a rejected row have no event.
        assertThat(events(C)).containsExactly(PruefungsblockAngelegt(geometrie))
        assertThat(events(pruefungsblockId(9))).isEmpty()
        // The derived tables follow.
        assertThat(repository.find(A)?.letzteEventNummer).isEqualTo(EventNummer(2))
        assertThat(
            rows(
                "SELECT id, datum, beginn, array_to_string(namen, ' + '), art, " +
                    "letzte_event_nummer " +
                    "FROM pruefungsblock ORDER BY beginn, id",
            ),
        ).containsExactly(
            "$C|2027-02-01|08:00:00|Geometrie|benotet|1",
            "$withId|2027-02-01|08:00:00|Statistik|benotet|1",
            "$A|2027-07-08|10:15:00|Analysis 2 + Mathematik 2|unbenotet|2",
            "$B|2027-02-01|13:30:00|Algebra|benotet|3",
            "$new|2027-02-01|16:00:00|Logik|benotet|1",
        )
        assertThat(
            rows("SELECT pruefungsblock_id, kennung FROM pruefungsblock_pruefer ORDER BY 1, 2"),
        ).containsExactlyInAnyOrder(
            "$A|cdupont",
            "$B|sfischer",
            "$C|gwagner",
            "$new|bkoenig",
            "$new|tfischer",
        )
        assertThat(rows("SELECT pruefungsblock_id, studiengang FROM pruefungsblock_studiengang"))
            .containsExactlyInAnyOrder(
                "$A|AKI-B",
                "$C|AI-B",
                "$C|WIN-B",
                "$withId|AI-B",
                "$withId|WIN-B",
                "$new|AI-B",
                "$new|WIN-B",
            )
    }

    @Test
    fun `after the import the list of Pruefungsbloecke says the numbers once`() {
        val response = import(importList(line(), line(beginn = "09:00"), line(datum = "morgen")))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(LISTE)
        val notice =
            "<p role=\"status\">Der Import ist gespeichert: 2 Prüfungsblöcke wurden neu " +
                "erstellt. 0 bereits existierende wurden geändert, 0 bleiben unverändert. " +
                "1 Zeile aus der Datei wurde abgelehnt.</p>"
        assertThat(client.get(IMPORT).body()).doesNotContain("Der Import ist gespeichert")
        assertThat(client.get(LISTE).body()).contains(notice).contains("Analysis, Mathematik 1")
        assertThat(client.get(LISTE).body()).doesNotContain("Der Import ist gespeichert")
    }

    @Test
    fun `the preview shows the rejected rows with all reasons and what changes`() {
        write(A, PruefungsblockAngelegt(ANALYSIS))
        write(
            B,
            PruefungsblockAngelegt(ALGEBRA),
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.KRANK),
        )
        sql("DELETE FROM benutzer WHERE kennung = 'bkoenig'")
        val file =
            importList(
                line(
                    A,
                    LocalDate.of(2027, 2, 16),
                    LocalTime.of(14, 0),
                    "Mathematik 2|Lineare Algebra",
                    "tfischer,gwagner",
                    "unbenotet",
                    "AI-B,AKI-B",
                ),
                line(
                    id = "abc",
                    datum = "32.01.2027",
                    beginn = "25:00",
                    namen = "",
                    pruefer = "xmuster,amueller",
                    art = "mündlich",
                    studiengaenge = "XY-B",
                ),
                line(id = A, datum = "", beginn = "", art = "", pruefer = ""),
                line(id = B, beginn = "13:30", namen = "Algebra 2", pruefer = ""),
                line(beginn = "13:30", namen = "Algebra", pruefer = ""),
                line(
                    datum = "16.2.2027",
                    beginn = "14:00",
                    namen = "Lineare Algebra|Mathematik 2",
                    pruefer = "",
                ),
            )

        val html = upload(file).body()

        assertThat(html)
            .contains(
                "<p id=\"zahlen\">0 Prüfungsblöcke werden neu erstellt. 1 bereits existierender " +
                    "wird geändert, 1 bleibt unverändert. 5 Zeilen aus der Datei werden " +
                    "abgelehnt.</p>",
            ).contains(BUTTON)
        // Every row of the list is shown, in one table and in the order of the file.
        assertThat(previewRows(html)).containsExactly(
            PREVIEW_HEADERS,
            listOf(
                "2",
                "16.02.2027",
                "14:00",
                "Mathematik 2|Lineare Algebra",
                "tfischer,gwagner",
                "unbenotet",
                "AI-B,AKI-B",
                WILL_CHANGE,
                "Bisher:",
                "- 01.02.2027, 08:00 Uhr",
                "- Analysis",
                "- Mathematik 1",
                "Änderungen:",
                "- Datum: 16.02.2027",
                "- Beginn: 14:00 Uhr",
                "- Name: Mathematik 2",
                "- Name: Lineare Algebra",
                "- Art der Bewertung: unbenotet",
                "- Prüfer*in kommt hinzu: Günter Wagner (gwagner)",
                // Somebody who is missing in the Benutzerverzeichnis has only the Kennung.
                "- Prüfer*in fällt weg: bkoenig",
                "- Studiengang kommt hinzu: Angewandte Künstliche Intelligenz (AKI-B)",
                "- Studiengang fällt weg: Wirtschaftsinformatik (WIN-B)",
            ),
            listOf(
                "3",
                "32.01.2027",
                "25:00",
                "",
                "xmuster,amueller",
                "mündlich",
                "XY-B",
                REJECTED,
                "- ID: „abc“ ist keine gültige ID.",
                "- Datum: „32.01.2027“ ist kein gültiges Datum.",
                "- Beginn: „25:00“ ist keine gültige Uhrzeit mit Stunde und Minute.",
                "- $INVALID_NAMEN",
                "- Art: „mündlich“ ist weder benotet noch unbenotet.",
                "- Prüfer*innen: Die Kennung „xmuster“ ist nicht bekannt.",
                "- Prüfer*innen: „amueller“ hat nicht die Rolle Prüfer*in.",
                "- Studiengänge: „XY-B“ steht nicht in der Liste der Studiengänge.",
            ),
            listOf("4", "", "", "Analysis|Mathematik 1", "", "", "AI-B,WIN-B") +
                listOf(REJECTED, "- ID: Sie steht schon in Zeile 2.") +
                listOf("- Datum fehlt.", "- Beginn fehlt.", "- Art fehlt."),
            listOf("5", "01.02.2027", "13:30", "Algebra 2", "", "benotet", "AI-B,WIN-B") +
                listOf(REJECTED, "- $LOCKED"),
            listOf("6", "01.02.2027", "13:30", "Algebra", "", "benotet", "AI-B,WIN-B") +
                listOf(REJECTED, "- $EXISTS."),
            listOf("7", "16.2.2027", "14:00", "Lineare Algebra|Mathematik 2", "") +
                listOf("benotet", "AI-B,WIN-B", REJECTED, "- $EXISTS, siehe Zeile 2."),
        )
        // A cell with several values breaks its line after a separator.
        assertThat(html).contains(
            "<td>Mathematik 2|<wbr>Lineare Algebra<wbr></td>",
            "<td>tfischer,<wbr>gwagner<wbr></td>",
            "<td>AI-B,<wbr>AKI-B<wbr></td>",
        )
        // No link leads away from a page that only answers a form.
        assertThat(
            Regex(
                "<table>.*?</table>",
                RegexOption.DOT_MATCHES_ALL,
            ).findAll(html).joinToString {
                it.value
            },
        ).doesNotContain("<a ")
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["Analysis, Mathematik 1", "Analysis | Mathematik 1", "Analysis|Mathematik 1"],
    )
    fun `the preview tells one name with a separator in it from two names`(name: String) {
        // Somebody has entered the one name by hand. A list cannot even contain it with a bar.
        write(A, PruefungsblockAngelegt(ANALYSIS.copy(namen = listOf(name))))

        val html = upload(importList(line(A))).body()

        // Every name is an entry of its own, before and after.
        assertThat(previewRows(html)).containsExactly(
            PREVIEW_HEADERS,
            listOf("2", "01.02.2027", "08:00", "Analysis|Mathematik 1", "tfischer,bkoenig") +
                listOf("benotet", "AI-B,WIN-B", WILL_CHANGE) +
                listOf("Bisher:", "- 01.02.2027, 08:00 Uhr", "- $name") +
                listOf("Änderungen:", "- Name: Analysis", "- Name: Mathematik 1"),
        )
    }

    @Test
    fun `the page shows 200 characters of a long cell, and the form keeps all of it`() {
        // "𝔸" needs two chars: a text is cut between two characters and never inside one.
        val long = "𝔸".repeat(199) + "жд" + "я".repeat(100)
        val shown = "𝔸".repeat(199) + "ж…"
        val file =
            importList(
                line(datum = long, namen = "$long|Analysis", pruefer = long),
                line(namen = "Algebra"),
            )

        val preview = upload(file)

        assertThat(previewRows(preview.body())).containsExactly(
            PREVIEW_HEADERS,
            listOf("2", shown, "08:00", shown, shown, "benotet", "AI-B,WIN-B") +
                listOf(
                    REJECTED,
                    "- Datum: „$shown“ ist kein gültiges Datum.",
                    "- $INVALID_NAMEN",
                    "- Prüfer*innen: Die Kennung „$shown“ ist nicht bekannt.",
                ),
            listOf("3", "01.02.2027", "08:00", "Algebra", "tfischer,bkoenig", "benotet") +
                listOf("AI-B,WIN-B", CREATED),
        )
        // The confirmation compares the whole cell.
        assertThat(zeilen(preview)).contains("$long|Analysis")
        assertThat(confirm(preview).statusCode()).isEqualTo(303)
        assertThat(
            rows("SELECT typ FROM pruefungsblock_events"),
        ).containsExactly("PruefungsblockAngelegt")
    }

    @Test
    fun `the same file again changes nothing and has nothing to confirm`() {
        val file =
            importList(line(), line(id = B, beginn = "09:00"), line(id = C, beginn = "10:00"))
        assertThat(import(file).statusCode()).isEqualTo(303)
        val before = data()

        val html = upload(file).body()

        assertThat(html)
            .contains(
                "<p id=\"zahlen\">0 Prüfungsblöcke werden neu erstellt. 0 bereits existierende " +
                    "werden geändert, 3 bleiben unverändert. 1 Zeile aus der Datei wird " +
                    "abgelehnt.</p>",
            ).contains(NOTHING_TO_DO)
            .doesNotContain(BUTTON, "name=\"zeilen\"", "#bestaetigung", "<div role=\"alert\">")
        val afterBeginn =
            listOf("Analysis|Mathematik 1", "tfischer,bkoenig", "benotet", "AI-B,WIN-B")
        assertThat(previewRows(html)).containsExactly(
            PREVIEW_HEADERS,
            listOf("2", "01.02.2027", "08:00") + afterBeginn + REJECTED + "- $EXISTS.",
            listOf("3", "01.02.2027", "09:00") + afterBeginn + STAYS,
            listOf("4", "01.02.2027", "10:00") + afterBeginn + STAYS,
        )
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a row with an ID sets back what was changed by hand, and the preview shows that`() {
        val file = importList(line(id = A), line(id = B, beginn = "09:00"))
        import(file)
        val byHand =
            ANALYSIS.copy(
                datum = LocalDate.of(2027, 3, 1),
                pruefer = setOf(kennung("gwagner")),
            )
        write(A, PruefungsblockStammdatenGeaendert(ANALYSIS, byHand))

        val preview = upload(file)

        val afterBeginn =
            listOf("Analysis|Mathematik 1", "tfischer,bkoenig", "benotet", "AI-B,WIN-B")
        assertThat(previewRows(preview.body())).containsExactly(
            PREVIEW_HEADERS,
            listOf("2", "01.02.2027", "08:00") + afterBeginn +
                listOf(
                    WILL_CHANGE,
                    "Bisher:",
                    "- 01.03.2027, 08:00 Uhr",
                    "- Analysis",
                    "- Mathematik 1",
                    "Änderungen:",
                    "- Datum: 01.02.2027",
                    "- Prüfer*in kommt hinzu: Björn König (bkoenig)",
                    "- Prüfer*in kommt hinzu: Thomas Fischer (tfischer)",
                    "- Prüfer*in fällt weg: Günter Wagner (gwagner)",
                ),
            listOf("3", "01.02.2027", "09:00") + afterBeginn + STAYS,
        )
        assertThat(confirm(preview).statusCode()).isEqualTo(303)
        assertThat(repository.find(A)?.stammdaten).isEqualTo(ANALYSIS)
        assertThat(repository.find(A)?.letzteEventNummer).isEqualTo(EventNummer(3))
    }

    @Test
    fun `a Pruefer who comes has access at once, one who goes loses it`() {
        write(A, PruefungsblockAngelegt(ANALYSIS))
        val comes = loggedIn("gwagner")
        val goes = loggedIn("bkoenig")
        val stays = loggedIn("tfischer")
        val rejected = loggedIn("cdupont")
        val file =
            importList(
                line(id = A, pruefer = "gwagner,tfischer"),
                line(id = B, beginn = "09:00", pruefer = "cdupont,xmuster"),
                line(beginn = "10:00", pruefer = "gwagner"),
            )
        val preview = upload(file)
        // The preview gives nobody anything.
        assertThat(
            listOf(comes, goes, stays, rejected).map { it.get("/pruefungsblock/$A").statusCode() },
        ).containsExactly(404, 200, 200, 404)

        assertThat(confirm(preview).statusCode()).isEqualTo(303)

        assertThat(
            listOf(comes, goes, stays, rejected).map { it.get("/pruefungsblock/$A").statusCode() },
        ).containsExactly(200, 404, 200, 404)
        assertThat(comes.get(LISTE).body()).contains("2 Prüfungsblöcke</caption>")
        assertThat(goes.get(LISTE).body()).doesNotContain("<table")
        assertThat(rejected.get(LISTE).body()).doesNotContain("<table")
        assertThat(rows("SELECT count(*) FROM pruefungsblock")).containsExactly("2")
    }

    // ---------- Something else than shown ----------

    @ParameterizedTest
    @ValueSource(
        strings = ["created by hand", "lost the Rolle", "got a Bewertung", "changed by hand"],
    )
    fun `nothing is saved if the confirmation finds something else than the preview has shown`(
        change: String,
    ) {
        write(A, PruefungsblockAngelegt(ANALYSIS))
        val file =
            importList(
                line(id = A, datum = "02.02.2027", pruefer = "gwagner"),
                line(beginn = "09:00"),
                line(beginn = "10:00", pruefer = "sfischer"),
            )
        val preview = upload(file)
        assertThat(preview.body()).contains(
            "2 Prüfungsblöcke werden neu erstellt. 1 bereits existierender wird geändert, " +
                "0 bleiben unverändert. 0 Zeilen aus der Datei werden abgelehnt.",
        )
        when (change) {
            "created by hand" ->
                write(
                    B,
                    PruefungsblockAngelegt(ANALYSIS.copy(beginn = LocalTime.of(9, 0))),
                )
            "lost the Rolle" -> sql("UPDATE benutzer SET rolle = NULL WHERE kennung = 'sfischer'")
            "got a Bewertung" ->
                write(
                    A,
                    BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3),
                )
            else ->
                write(
                    A,
                    PruefungsblockStammdatenGeaendert(
                        ANALYSIS,
                        ANALYSIS.copy(studiengaenge = emptySet()),
                    ),
                )
        }
        val before = data()

        val response = confirm(preview)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(PREVIEW_TITLE, "<div role=\"alert\">", DIFFERS)
        assertThat(data()).isEqualTo(before)
        // The page shows the new state, which can be confirmed.
        val expected =
            when (change) {
                "created by hand" ->
                    "1 Prüfungsblock wird neu erstellt. 1 bereits existierender wird geändert, " +
                        "1 bleibt unverändert. 1 Zeile aus der Datei wird abgelehnt."
                "lost the Rolle" ->
                    "1 Prüfungsblock wird neu erstellt. 1 bereits existierender wird geändert, " +
                        "0 bleiben unverändert. 1 Zeile aus der Datei wird abgelehnt."
                "got a Bewertung" ->
                    "2 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden " +
                        "geändert, 1 bleibt unverändert. 1 Zeile aus der Datei wird abgelehnt."
                else ->
                    "2 Prüfungsblöcke werden neu erstellt. 1 bereits existierender wird " +
                        "geändert, 0 bleiben unverändert. 0 Zeilen aus der Datei werden abgelehnt."
            }
        assertThat(response.body()).contains(expected)
        if (change == "changed by hand") {
            assertThat(
                response.body(),
            ).contains("Studiengang kommt hinzu: Angewandte Informatik (AI-B)")
        }
        val second = confirm(response)
        assertThat(second.statusCode()).isEqualTo(303)
        assertThat(
            follow(second).body(),
        ).contains("Der Import ist gespeichert: ${expected.substringBefore(" ")}")
        assertThat(data()).isNotEqualTo(before)
    }

    @Test
    fun `a form with another text or another cell than the preview saves nothing`() {
        write(A, PruefungsblockAngelegt(ANALYSIS))
        val preview = upload(importList(line(id = A, pruefer = "gwagner"), line(beginn = "09:00")))
        val zeilen = zeilen(preview)
        assertThat(
            zeilen,
        ).contains("\"removed Pruefer tfischer\"", "\"pruefer\":\"gwagner\"", "\"created\"")
        val changed =
            listOf(
                zeilen.replace("\"removed Pruefer tfischer\"", "\"removed Pruefer cdupont\""),
                zeilen.replace(",\"removed Pruefer tfischer\"", ""),
                zeilen.replace("\"created\"", "\"unchanged\""),
                // The cell would assign somebody else than the preview has shown.
                zeilen.replace("\"pruefer\":\"gwagner\"", "\"pruefer\":\"cdupont\""),
                zeilen.replace("\"beginn\":\"09:00\"", "\"beginn\":\"09:60\""),
            )
        val before = data()

        changed.forEach {
            assertThat(it).isNotEqualTo(zeilen)
            val response = confirm(it)

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body()).contains(PREVIEW_TITLE, DIFFERS)
            assertThat(data()).isEqualTo(before)
        }
        assertThat(confirm(zeilen).statusCode()).isEqualTo(303)
    }

    @Test
    fun `the same confirmation twice creates every Pruefungsblock once`() {
        val preview =
            upload(importList(line(), line(id = B, beginn = "09:00"), line(beginn = "10:00")))

        val first = confirm(preview)
        val saved = data()
        val second = confirm(preview)

        assertThat(first.statusCode()).isEqualTo(303)
        assertThat(second.statusCode()).isEqualTo(200)
        assertThat(second.body())
            .contains(PREVIEW_TITLE, DIFFERS, NOTHING_TO_DO)
            .contains(
                "0 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden geändert, " +
                    "3 bleiben unverändert. 2 Zeilen aus der Datei werden abgelehnt.",
            ).doesNotContain(BUTTON)
        assertThat(data()).isEqualTo(saved)
        assertThat(rows("SELECT count(*) FROM pruefungsblock")).containsExactly("3")
    }

    @Test
    fun `of eight confirmations at the same time exactly one imports`() {
        val lines =
            (1..40).map {
                line(
                    id =
                        if (it % 2 ==
                            0
                        ) {
                            pruefungsblockId(100 + it)
                        } else {
                            null
                        },
                    namen = "Prüfung $it",
                )
            }
        val preview = upload(importList(*lines.toTypedArray()))
        val clients = List(8) { loggedIn("uhoffmann") }
        val forms = clients.map { it.csrf("/") }

        val responses =
            clients
                .zip(forms)
                .map { (client, csrf) ->
                    CompletableFuture.supplyAsync {
                        client.postMultipart(
                            IMPORT,
                            csrf,
                            CONFIRM,
                            "zeilen" to zeilen(preview),
                        )
                    }
                }.map { it.join() }

        assertThat(
            responses.map {
                it.statusCode()
            },
        ).containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        responses.filter { it.statusCode() == 200 }.forEach {
            assertThat(it.body()).contains(DIFFERS, NOTHING_TO_DO)
        }
        assertThat(
            rows(
                "SELECT count(*), count(DISTINCT pruefungsblock_id), count(DISTINCT " +
                    "vorgang_id) FROM pruefungsblock_events",
            ),
        ).containsExactly("40|40|1")
        assertThat(rows("SELECT array_to_string(namen, '') FROM pruefungsblock"))
            .containsExactlyInAnyOrderElementsOf((1..40).map { "Prüfung $it" })
    }

    @Test
    fun `a Benutzer who loses the Rolle Pruefungsamt after the preview imports nothing`() {
        val preview = upload(importList(line()))
        val form = listOf(client.csrf("/"), CONFIRM, "zeilen" to zeilen(preview))
        sql("UPDATE benutzer SET rolle = 'pruefer' WHERE kennung = 'uhoffmann'")

        val response = client.postMultipart(IMPORT, *form.toTypedArray())

        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(data().flatten()).isEmpty()
    }

    // ---------- Limits ----------

    @Test
    fun `a list with 2000 Pruefungsbloecke is created and changed in one step each`() {
        val ids = (1..2000).map { pruefungsblockId(10_000 + it) }
        val create =
            importList(
                *ids
                    .map {
                        line(
                            id = it,
                            namen = "Prüfung $it",
                            pruefer = "tfischer",
                        )
                    }.toTypedArray(),
            )
        val change =
            importList(
                *ids
                    .map {
                        line(
                            id = it,
                            namen = "Klausur $it",
                            pruefer = "gwagner",
                        )
                    }.toTypedArray(),
            )

        val created = import(create)
        assertThat(created.statusCode()).isEqualTo(303)
        val preview = upload(change)
        assertThat(preview.body()).contains(
            "0 Prüfungsblöcke werden neu erstellt. 2000 bereits existierende werden geändert, " +
                "0 bleiben unverändert. 0 Zeilen aus der Datei werden abgelehnt.",
        )
        val start = System.nanoTime()
        val changed = confirm(preview)
        val milliseconds = (System.nanoTime() - start) / 1_000_000

        // For the report of the implementation.
        println("Confirming a list that changes 2000 Pruefungsbloecke took $milliseconds ms")
        assertThat(changed.statusCode()).isEqualTo(303)
        assertThat(follow(changed).body()).contains(
            "0 Prüfungsblöcke wurden neu erstellt. 2000 bereits existierende wurden geändert, ",
        )
        assertThat(
            rows(
                "SELECT count(*), count(DISTINCT vorgang_id), max(nummer) FROM " +
                    "pruefungsblock_events",
            ),
        ).containsExactly("4000|2|2")
        assertThat(
            rows("SELECT DISTINCT kennung FROM pruefungsblock_pruefer"),
        ).containsExactly("gwagner")
    }

    @Test
    fun `a preview of more than 3 MB can be confirmed, a larger one is refused at the upload`() {
        // Three bytes per character. The reason of a rejected row repeats its cell, so the form
        // needs these texts twice.
        val long = "検".repeat(900)
        val large = importList(line(), *(1..650).map { line(id = long + it) }.toTypedArray())
        val tooLarge = importList(line(), *(1..1000).map { line(id = long + it) }.toTypedArray())

        val preview = upload(large)
        val refused = upload(tooLarge)

        assertThat(zeilen(preview).toByteArray().size).isBetween(3 * MEGABYTE, 4 * MEGABYTE)
        assertThat(confirm(preview).statusCode()).isEqualTo(303)
        assertThat(rows("SELECT count(*) FROM pruefungsblock")).containsExactly("1")
        assertThat(refused.statusCode()).isEqualTo(200)
        assertThat(
            refused.body(),
        ).contains(UPLOAD_TITLE, TOO_MUCH_TEXT, NOT_SAVED).doesNotContain("検")
    }

    @Test
    fun `a file that is no list shows its error on the page for the upload`() {
        val header = IMPORT_HEADERS
        val bomb = zip(mapOf("xl/worksheets/sheet1.xml" to ByteArray(50 * MEGABYTE)))
        // Nobody has calculated the formula: the file has no value for it.
        val sheet = "xl/worksheets/sheet1.xml"
        val formula = importList(line(beginn = Formula("TIME(8,0,0)", LocalTime.of(8, 0))))
        val withoutValue = formula.entry(sheet).replace(Regex("(</f>)<v>[^<]*</v>"), "$1")
        val files =
            listOf(
                "Das ist keine Excel-Datei.".toByteArray() to NOT_XLSX,
                zip(mapOf("text.txt" to ByteArray(10))) to NOT_XLSX,
                bomb to "Die Datei ist entpackt größer als 4 MB.",
                xlsx(listOf(header - "Art", line())) to "In der ersten Zeile fehlt die Spalte Art.",
                xlsx(listOf(listOf("Datum", "Namen", "ID"), line())) to
                    "In der ersten Zeile fehlen die Spalten Beginn, Prüfer*innen, Art und " +
                    "Studiengänge.",
                xlsx(listOf(header + "datum", line())) to
                    "Die Spalte Datum kommt in der ersten Zeile mehrfach vor.",
                xlsx(listOf(header + "ART" + " id ", line())) to
                    "Die Spalten ID und Art kommen in der ersten Zeile mehrfach vor.",
                formula.withEntries(sheet to withoutValue.toByteArray()) to
                    "In Zeile 2 steht in der Spalte Beginn eine Formel ohne berechneten Wert. " +
                    "Bitte öffnen Sie die Datei in Excel, speichern Sie sie und laden Sie sie " +
                    "noch einmal hoch.",
                importList() to "Die Datei enthält keine Zeilen mit Prüfungsblöcken.",
                importList(*(1..2001).map { line(namen = "Prüfung $it") }.toTypedArray()) to
                    "Die Datei enthält mehr als 2000 Zeilen mit Prüfungsblöcken.",
                importList(*(1..40).map { line(namen = "a".repeat(30_000)) }.toTypedArray()) to
                    TOO_MUCH_TEXT,
            )

        files.forEach { (file, error) ->
            val response = upload(file)

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body())
                .contains(
                    UPLOAD_TITLE,
                    "<div role=\"alert\">",
                    "<p><a href=\"#datei\">$error</a></p>",
                    NOT_SAVED,
                ).doesNotContain(PREVIEW_TITLE)
        }
        assertThat(data().flatten()).isEmpty()
    }

    @Test
    fun `the content decides what an xlsx file is, not its name or the type that is claimed`() {
        val list = FormFile(importList(line()), name = "notizen.txt", type = "text/plain")
        val text = FormFile("ID;Datum;Beginn".toByteArray(), name = "liste.xlsx")

        assertThat(upload(list).body())
            .contains(PREVIEW_TITLE, "1 Prüfungsblock wird neu erstellt.")
        assertThat(upload(text).body()).contains(UPLOAD_TITLE, NOT_XLSX)
    }

    @Test
    fun `without a file the page asks for one`() {
        val responses =
            listOf(
                client.postMultipart(IMPORT, client.csrf("/"), CHECK),
                // A browser sends this if no file is chosen.
                client.postMultipart(
                    IMPORT,
                    client.csrf("/"),
                    CHECK,
                    "datei" to FormFile(ByteArray(0), name = ""),
                ),
                client.postMultipart(IMPORT, client.csrf("/"), CHECK, "datei" to "a text"),
                client.post(IMPORT, client.csrf("/"), CHECK, "datei" to "a text"),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).contains(
                UPLOAD_TITLE,
                "<p><a href=\"#datei\">Bitte wählen Sie eine Datei aus.</a></p>",
                NOT_SAVED,
            )
        }
    }

    @Test
    fun `a file of more than 5 MB gets a page of its own and is never written to disk`() {
        val context = (server as WebApplicationContext).servletContext!!
        val uploads = context.getAttribute(ServletContext.TEMPDIR) as File
        // Random bytes, which no compression makes smaller.
        val bytes =
            java.util.Random(1).let { random ->
                ByteArray(12 * MEGABYTE).also(random::nextBytes)
            }
        val accepted = upload(bytes.copyOf(5 * MEGABYTE))
        val tooLarge = listOf(5 * MEGABYTE + 1, 12 * MEGABYTE).map { upload(bytes.copyOf(it)) }

        assertThat(accepted.statusCode()).isEqualTo(200)
        assertThat(accepted.body()).contains(UPLOAD_TITLE, NOT_XLSX)
        tooLarge.forEach {
            assertThat(it.statusCode()).isEqualTo(413)
            assertThat(it.body())
                .contains(
                    "<h1>Datei zu groß</h1>",
                    "<p>$TOO_LARGE</p>",
                )
                // The page still knows who is logged in.
                .contains("Ute Hoffmann <small>Rolle: Prüfungsamt</small>")
        }
        assertThat(uploads).isDirectory()
        assertThat(uploads.walk().filter { it.isFile }.toList()).isEmpty()
        // The Sitzung goes on.
        assertThat(client.get(IMPORT).statusCode()).isEqualTo(200)
    }

    // ---------- Requests that the pages do not send ----------

    @Test
    fun `a field that no preview has written shows the page for the upload and saves nothing`() {
        val zeilen = zeilen(upload(importList(line(), line(beginn = "09:00"))))
        val row = zeilen.substringAfter("[").substringBefore("},") + "}"
        val invalid =
            listOf(
                "",
                "keine Vorschau",
                "[]",
                "{}",
                "null",
                "[null]",
                "[[]]",
                zeilen.dropLast(1),
                "$zeilen]",
                zeilen.replace("\"zeile\":2,", ""),
                zeilen.replace("\"zeile\":2,", "\"zeile\":\"2\","),
                zeilen.replace("\"zeile\":2,", "\"zeile\":2.5,"),
                zeilen.replace("\"zeile\":2,", "\"zeile\":3,"),
                zeilen.replace("\"zeile\":2,", "\"zeile\":1,"),
                zeilen.replace("\"zeile\":2,", "\"zeile\":2,\"mehr\":1,"),
                zeilen.replace("\"art\":\"benotet\"", "\"art\":null"),
                zeilen.replace("\"art\":\"benotet\"", "\"art\":7"),
                zeilen.replace("\"art\":\"benotet\"", "\"art\":[\"benotet\"]"),
                zeilen.replace("[\"created\"]", "\"created\""),
                zeilen.replace("[\"created\"]", "[null]"),
                zeilen.replace("[\"created\"]", "[1]"),
                "[" +
                    (2..2002).joinToString(
                        ",",
                    ) { row.replace("\"zeile\":2,", "\"zeile\":$it,") } +
                    "]",
                "[".repeat(5000) + "]".repeat(5000),
            )

        val responses =
            invalid.map { confirm(it) } +
                client.postMultipart(IMPORT, client.csrf("/"), CONFIRM) +
                client.postMultipart(
                    IMPORT,
                    client.csrf("/"),
                    CONFIRM,
                    "zeilen" to zeilen.toByteArray(),
                )

        responses.forEachIndexed { index, response ->
            assertThat(response.statusCode()).describedAs("request $index").isEqualTo(200)
            assertThat(response.body())
                .describedAs("request $index")
                .contains(UPLOAD_TITLE, "<p><a href=\"#datei\">$INVALID_PREVIEW</a></p>", NOT_SAVED)
        }
        assertThat(data().flatten()).isEmpty()
        // The field itself was valid.
        assertThat(confirm(zeilen).statusCode()).isEqualTo(303)
    }

    @Test
    fun `a request without one of the two buttons saves nothing`() {
        val file = importList(line())
        val zeilen = zeilen(upload(file))

        val responses =
            listOf(
                client.postMultipart(IMPORT, client.csrf("/"), "datei" to file, "zeilen" to zeilen),
                client.postMultipart(
                    IMPORT,
                    client.csrf("/"),
                    "aktion" to "speichern",
                    "zeilen" to zeilen,
                ),
                client.post(IMPORT, client.csrf("/")),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).contains(UPLOAD_TITLE).doesNotContain("<div role=\"alert\">")
        }
        assertThat(data().flatten()).isEmpty()
    }

    @Test
    fun `the confirmation also works as a usual form`() {
        val zeilen = zeilen(upload(importList(line())))

        val response = client.post(IMPORT, client.csrf("/"), CONFIRM, "zeilen" to zeilen)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(rows("SELECT count(*) FROM pruefungsblock")).containsExactly("1")
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "tfischer"])
    fun `everybody but the Pruefungsamt gets the answer of an unknown address`(kennung: String) {
        val file = importList(line())
        val zeilen = zeilen(upload(file))
        val other = loggedIn(kennung)
        val large = ByteArray(5 * MEGABYTE + 1)
        val unknown = "/pruefungsbloecke/gibt-es-nicht"
        val notFound = other.get(unknown)

        val answers =
            listOf(
                other.get(IMPORT),
                other.postMultipart(IMPORT, other.csrf("/"), CHECK, "datei" to file),
                other.postMultipart(
                    IMPORT,
                    other.csrf("/"),
                    CHECK,
                    "datei" to "kein Excel".toByteArray(),
                ),
                other.postMultipart(IMPORT, other.csrf("/"), CHECK),
                other.postMultipart(IMPORT, other.csrf("/"), CONFIRM, "zeilen" to zeilen),
                other.postMultipart(IMPORT, other.csrf("/"), CONFIRM, "zeilen" to "keine Vorschau"),
                other.postMultipart(IMPORT, other.csrf("/")),
                other.post(IMPORT, other.csrf("/"), CONFIRM, "zeilen" to zeilen),
            )
        // The limits hold for every address, because the check of the token reads the request.
        val tooLarge =
            listOf(IMPORT, unknown).map {
                other.postMultipart(it, other.csrf("/"), CHECK, "datei" to large)
            }

        assertThat(notFound.statusCode()).isEqualTo(404)
        assertThat(notFound.body()).contains("Seite nicht gefunden", "Diese Seite gibt es nicht.")
        answers.forEachIndexed { index, answer ->
            assertThat(answer.statusCode()).describedAs("request $index").isEqualTo(404)
            assertThat(
                withoutToken(answer),
            ).describedAs("request $index").isEqualTo(withoutToken(notFound))
        }
        assertThat(tooLarge.map { it.statusCode() }).containsExactly(413, 413)
        assertThat(withoutToken(tooLarge[0])).isEqualTo(withoutToken(tooLarge[1]))
        assertThat(data().flatten()).isEmpty()
        // The link is only there for those who may follow it.
        assertThat(other.firstPage().body()).doesNotContain(IMPORT, "Liste importieren")
        assertThat(client.firstPage().body())
            .contains("<a href=\"$IMPORT\">Liste importieren</a>")
    }

    @Test
    fun `both forms need a CSRF token`() {
        val file = importList(line())
        val zeilen = zeilen(upload(file))

        val responses =
            listOf(
                client.postMultipart(IMPORT, CHECK, "datei" to file),
                client.postMultipart(IMPORT, CONFIRM, "zeilen" to zeilen),
                client.postMultipart(IMPORT, "_csrf" to "falsch", CONFIRM, "zeilen" to zeilen),
                client.post(IMPORT, CONFIRM, "zeilen" to zeilen),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Formular veraltet")
        }
        assertThat(data().flatten()).isEmpty()
    }

    @Test
    fun `without a login an upload leads to the login`() {
        val anonymous = TestClient(server.url())

        val response = anonymous.postMultipart(IMPORT, CHECK, "datei" to importList(line()))

        assertThat(response.statusCode()).isIn(302, 303)
        assertThat(response.location).startsWith("/login")
        assertThat(anonymous.cookie).isNull()
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and nothing of a file is in an address or in the log`(
        output: CapturedOutput,
    ) {
        val html = "<script>x</script>"
        val secret = "Geheimname"
        sql("UPDATE benutzer SET nachname = '$html', vorname = '$secret' WHERE kennung = 'gwagner'")
        write(A, PruefungsblockAngelegt(ANALYSIS.copy(namen = listOf(html, secret))))
        val file =
            importList(
                line(id = A, namen = "$secret 1|$html", pruefer = "gwagner"),
                line(
                    id = "$html$secret",
                    datum = "$secret$html",
                    beginn = html,
                    namen = "$html|$secret",
                    pruefer = "$html$secret,amueller",
                    art =
                        html + secret,
                    studiengaenge = html + secret,
                ),
                line(namen = "$secret 2", beginn = "09:00"),
            )

        val preview = upload(FormFile(file, name = "$secret.xlsx", type = "text/$secret"))
        val pages =
            listOf(
                preview,
                confirm(zeilen(preview).replace("\"created\"", "\"unchanged\"")),
                upload(FormFile("$secret$html".toByteArray(), name = "$secret.xlsx")),
                upload(FormFile(xlsx(listOf(listOf(secret, html), line())), name = "$secret.xlsx")),
                confirm("$secret$html"),
            )
        val imported = confirm(preview)
        val list = follow(imported)

        assertThat(preview.body()).contains("&lt;script&gt;x&lt;/script&gt;", secret)
        (pages + list).forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).doesNotContain(html)
            assertThat(addresses(it.body()).joinToString()).doesNotContain(secret, "script", "xlsx")
        }
        assertThat(imported.statusCode()).isEqualTo(303)
        assertThat(imported.location).isEqualTo(LISTE)
        assertThat(output.all).doesNotContain(secret, "script", "Analysis")
    }

    // ---------- Helpers ----------

    private fun upload(file: Any): HttpResponse<String> = client.uploadList(file)

    private fun confirm(preview: HttpResponse<String>): HttpResponse<String> =
        client.confirmImport(preview)

    private fun confirm(zeilen: String): HttpResponse<String> = client.confirmImport(zeilen)

    /** Preview and confirmation. */
    private fun import(file: ByteArray): HttpResponse<String> = confirm(upload(file))

    private fun follow(response: HttpResponse<String>): HttpResponse<String> =
        client.get(checkNotNull(response.location))

    private fun write(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, BY_HAND) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    /** The events of the Pruefungsblock as the application reads them. */
    private fun events(id: PruefungsblockId): List<PruefungsblockEvent> =
        EventLog(DSL.using(database.asApplication(), SQLDialect.POSTGRES))
            .load(id)
            .map { it.event }

    private fun addresses(html: String): Set<String> =
        Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toSet()

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    /** Everything that an import could change. */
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
                val columns = 1..it.metaData.columnCount
                generateSequence {
                    if (it.next()) columns.joinToString("|") { i -> "${it.getString(i)}" } else null
                }.toList()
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
