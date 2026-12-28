package sigma

import org.assertj.core.api.Assertions.assertThat
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeout
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.adapter.persistence.EventLog
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.AbweichenderNameBestaetigt
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.http.HttpResponse
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val UPLOAD_TITLE = "<h1>Bewertungen hochladen</h1>"
private const val PREVIEW_TITLE = "<h1>Bewertungen prüfen</h1>"
private const val NOTHING_YET = "<p>Bisher ist nichts gespeichert.</p>"
private const val BUTTON =
    "<button name=\"aktion\" value=\"speichern\">Bewertungen speichern</button>"
private const val DIFFERS =
    "<p>Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert hat. Das kann " +
        "ein anderer Upload, eine Änderung des Prüfungsblocks, ein geänderter Name im " +
        "Benutzerverzeichnis oder ein doppelter Klick auf die Bestätigung gewesen sein. Unten " +
        "steht der neue Stand.</p>"
private const val NAMES_MISSING =
    "<li><a href=\"#namenBestaetigt\">Bitte bestätigen Sie die abweichenden Namen.</a></li>"
private const val DELETION_MISSING =
    "<li><a href=\"#wegfallBestaetigt\">Bitte bestätigen Sie, dass die wegfallenden Bewertungen " +
        "gelöscht werden.</a></li>"
private const val NOTHING_TO_SAVE =
    "<p>Es gibt nichts zu speichern: Die Datei enthält genau die gespeicherten Bewertungen.</p>"
private const val UNREADABLE =
    "<p><a href=\"#datei\">Die Vorschau ließ sich nicht lesen. Bitte laden Sie die Datei noch " +
        "einmal hoch.</a></p>"
private const val ABGESCHLOSSEN =
    "<p>Es wurde nichts gespeichert, weil der Prüfungsblock inzwischen abgeschlossen wurde.</p>"
private const val ERRORS_NOW =
    "<p>Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert hat.</p>"
private const val ALL_HEADERS = "Zeile|Nachname|Vorname|Matrikelnummer|Bewertung|Änderung"
private const val PAGE_HEADERS = "Nachname|Vorname|Matrikelnummer|Bewertung"
private const val EVENT_COLUMNS =
    "nummer, typ, daten_version, zeitpunkt = '2026-12-23T08:00Z', kennung, rolle, begruendung"
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val KLAUSUR_ID = pruefungsblockId(1)
private val PROJEKT_ID = pruefungsblockId(2)

/** Both have the Pruefer tfischer. */
private val KLAUSUR =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf("Analysis", "Mathematik 1"),
        pruefer = setOf(kennung("tfischer")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B"),
    )
private val PROJEKT = KLAUSUR.copy(beginn = LocalTime.of(13, 30), namen = listOf("Projekt"))

private val MUELLER = listOf(100001, "Anna", "Müller", "1,3")
private val LEFEVRE = listOf(100002, "René", "Lefèvre", "2,0")
private val GROSS = listOf(100005, "Jörg", "Groß", "krank")

/** The Benutzerverzeichnis knows Lars van den Berg with this Matrikelnummer. */
private val DEVIATING = listOf(100008, "Hans", "Wurst", "3,0")

/**
 * The preview of an upload, its confirmation and what is saved (user story U9), tested with the
 * complete server and with Excel files that the tests write.
 */
class BewertungenSpeichernTest {
    private val client = TestClient(server.url())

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
    }

    // ---------- The criterion of the story ----------

    @ParameterizedTest
    @CsvSource("tfischer, pruefer", "uhoffmann, pruefungsamt")
    fun `a file with a new, a changed, a dropped and an equal Bewertung`(
        kennung: String,
        rolle: String,
    ) {
        val benutzer = loggedIn(kennung)
        write(
            KLAUSUR_ID,
            entered("100005", Bewertung.KRANK),
            entered("100001", Bewertung.NOTE_1_3),
            entered("100002", Bewertung.NOTE_5_0),
        )
        val before = data()
        val file =
            bewertungen(
                LEFEVRE,
                emptyList(),
                DEVIATING,
                listOf(100001, "A.", "Mueller", 1.3),
            )

        val preview = benutzer.uploadBewertungen(KLAUSUR_ID, file)
        val html = preview.body()

        assertThat(preview.statusCode()).isEqualTo(200)
        assertThat(html)
            .contains(PREVIEW_TITLE, NOTHING_YET)
            .contains("<dd>Analysis</dd>", "<dd>Mathematik 1</dd>")
            .contains("<dd>01.02.2027</dd>", "<dd>08:00 Uhr</dd>", "<dd>benotet</dd>")
            .contains(
                "<p id=\"zahlen\">Die Datei enthält 3 Bewertungen: 1 neu, 1 geändert, " +
                    "1 unverändert. Wegfallende Bewertungen: 1. Abweichende Namen: 1.</p>",
            ).contains(
                "<caption id=\"namen-titel\">Abweichende Namen: 1 Zeile</caption>",
                "<caption id=\"wegfall-titel\">Wegfallende Bewertungen: 1</caption>",
                "<caption id=\"geaendert-titel\">Geänderte Bewertungen: 1</caption>",
                "<caption id=\"alle-titel\">Alle Bewertungen der Datei: 3</caption>",
                BUTTON,
            ).doesNotContain("<div role=\"alert\">", NOTHING_TO_SAVE)
        assertThat(tableRows(html)).containsExactly(
            "Zeile|Matrikelnummer|Name in der Datei|Name im Benutzerverzeichnis",
            "4|100008|Hans Wurst|Lars van den Berg",
            PAGE_HEADERS,
            "Groß|Jörg|100005|krank",
            "Zeile|Nachname|Vorname|Matrikelnummer|Bisher|Neu",
            "2|Lefèvre|René|100002|5,0|2,0",
            ALL_HEADERS,
            "2|Lefèvre|René|100002|2,0|geändert",
            "4|van den Berg|Lars|100008|3,0|neu",
            // The name of the Benutzerverzeichnis, not the one of the file.
            "5|Müller|Anna|100001|1,3|unverändert",
        )
        assertThat(data()).isEqualTo(before)

        val saved =
            benutzer.saveBewertungen(
                KLAUSUR_ID,
                preview,
                NAMEN_BESTAETIGT,
                WEGFALL_BESTAETIGT,
            )

        assertThat(saved.statusCode()).isEqualTo(303)
        assertThat(saved.location).isEqualTo("/pruefungsblock/$KLAUSUR_ID")
        assertThat(events(KLAUSUR_ID).drop(4)).containsExactly(
            BewertungGeaendert(
                matrikelnummer("100002"),
                Bewertung.NOTE_5_0,
                Bewertung.NOTE_2_0,
            ),
            BewertungEingetragen(matrikelnummer("100008"), Bewertung.NOTE_3_0),
            AbweichenderNameBestaetigt(matrikelnummer("100008"), "Hans", "Wurst"),
            BewertungGeloescht(matrikelnummer("100005"), Bewertung.KRANK),
        )
        val who = "t|$kennung|$rolle|Bewertungen hochgeladen"
        assertThat(
            rows(
                "SELECT $EVENT_COLUMNS FROM pruefungsblock_events " +
                    "WHERE pruefungsblock_id = '$KLAUSUR_ID' AND nummer > 4 ORDER BY id",
            ),
        ).containsExactly(
            "5|BewertungGeaendert|1|$who",
            "6|BewertungEingetragen|1|$who",
            "7|AbweichenderNameBestaetigt|1|$who",
            "8|BewertungGeloescht|1|$who",
        )
        // One Aenderungsvorgang, and nothing else has got an event.
        val saving = "FROM pruefungsblock_events WHERE begruendung = 'Bewertungen hochgeladen'"
        assertThat(rows("SELECT count(DISTINCT vorgang_id), count(*) $saving"))
            .containsExactly("1|4")
        assertThat(rows("SELECT count(*) FROM pruefungsblock_events")).containsExactly("9")
        // The derived tables. The equal Bewertung keeps its event.
        assertThat(bewertungen(KLAUSUR_ID)).containsExactly(
            "100001|1,3|f|3",
            "100002|2,0|f|5",
            "100005|krank|t|8",
            "100008|3,0|f|6",
        )
        assertThat(rows("SELECT letzte_event_nummer FROM pruefungsblock WHERE id = '$KLAUSUR_ID'"))
            .containsExactly("8")
        // The page shows all of them, and once the numbers.
        val page = benutzer.get(saved.location!!).body()
        assertThat(page).contains(
            "<p role=\"status\">Die Bewertungen sind gespeichert: 1 neu, 1 geändert, " +
                "1 unverändert, 1 gelöscht.</p>",
            zustandMark("Bewertungen eingetragen"),
        )
        assertThat(tableRows(page)).containsExactly(
            PAGE_HEADERS,
            "Lefèvre|René|100002|2,0",
            "Müller|Anna|100001|1,3",
            "van den Berg|Lars|100008|3,0",
        )
        assertThat(benutzer.get(saved.location!!).body()).doesNotContain("role=\"status\"")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `if the last write fails, everything stays as it is`(output: CapturedOutput) {
        write(
            KLAUSUR_ID,
            entered("100005", Bewertung.KRANK),
            entered("100001", Bewertung.NOTE_1_3),
            entered("100002", Bewertung.NOTE_5_0),
        )
        val preview = upload(bewertungen(MUELLER, LEFEVRE, DEVIATING))
        val before = data()

        // The Bewertungen are the last thing that is written.
        sql("ALTER TABLE bewertung ADD CONSTRAINT failure CHECK (false) NOT VALID")
        val response =
            try {
                save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT)
            } finally {
                sql("ALTER TABLE bewertung DROP CONSTRAINT failure")
            }

        assertThat(response.statusCode()).isEqualTo(500)
        assertThat(response.body())
            .contains("Technischer Fehler")
            .doesNotContain("Lefèvre", "100002")
        assertThat(data()).isEqualTo(before)
        assertThat(output.all)
            .contains("failure")
            .doesNotContain("Wurst", "Lefèvre", "Müller", "van den Berg")
            .doesNotContain("100001", "100002", "100005", "100008", "krank", "3,0")
        // The same form works as soon as the database does.
        assertThat(save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT).statusCode()).isEqualTo(303)
    }

    // ---------- Confirmations ----------

    @Test
    fun `only confirming a name gives one event and leaves the Bewertung as it is`() {
        write(KLAUSUR_ID, entered("100008", Bewertung.NOTE_3_0))

        // Every upload asks again, also for a name that was confirmed before (ADR 12).
        listOf(3, 4).forEach { nummer ->
            val preview = upload(bewertungen(DEVIATING))
            assertThat(preview.body())
                .contains("0 neu, 0 geändert, 1 unverändert. Wegfallende Bewertungen: 0.")
                .contains("name=\"namenBestaetigt\"", BUTTON)
                .doesNotContain(NOTHING_TO_SAVE, "wegfallBestaetigt", "Geänderte Bewertungen")
            assertThat(save(preview).body()).contains(NAMES_MISSING)

            assertThat(save(preview, NAMEN_BESTAETIGT).statusCode()).isEqualTo(303)

            assertThat(events(KLAUSUR_ID)).hasSize(nummer)
            assertThat(events(KLAUSUR_ID).last())
                .isEqualTo(AbweichenderNameBestaetigt(matrikelnummer("100008"), "Hans", "Wurst"))
            assertThat(bewertungen(KLAUSUR_ID)).containsExactly("100008|3,0|f|2")
        }
    }

    @Test
    fun `each missing confirmation is named, and a given one stays`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val before = data()
        val preview = upload(bewertungen(DEVIATING))

        val none = save(preview)
        val onlyNames = save(preview, NAMEN_BESTAETIGT)
        val onlyDeletion = save(preview, WEGFALL_BESTAETIGT)

        listOf(none, onlyNames, onlyDeletion).forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(PREVIEW_TITLE, "<div role=\"alert\">", NOTHING_YET, BUTTON)
                .doesNotContain(DIFFERS)
            // The form stays the same, so it can be sent again.
            assertThat(vorschau(it)).isEqualTo(vorschau(preview))
        }
        assertThat(none.body())
            .contains("<p>Es wurde nichts gespeichert. Diese Bestätigungen fehlen:</p>")
            .contains(NAMES_MISSING, DELETION_MISSING)
        assertThat(onlyNames.body())
            .contains("<p>Es wurde nichts gespeichert. Diese Bestätigung fehlt:</p>")
            .contains(DELETION_MISSING)
            .doesNotContain(NAMES_MISSING)
        assertThat(onlyDeletion.body())
            .contains("<p>Es wurde nichts gespeichert. Diese Bestätigung fehlt:</p>")
            .contains(NAMES_MISSING)
            .doesNotContain(DELETION_MISSING)
        assertThat(listOf(preview, none, onlyNames, onlyDeletion).map(::ticked)).containsExactly(
            listOf(false, false),
            listOf(false, false),
            listOf(true, false),
            listOf(false, true),
        )
        assertThat(data()).isEqualTo(before)

        assertThat(save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT).statusCode()).isEqualTo(303)
        assertThat(bewertungen(KLAUSUR_ID)).containsExactly("100001|1,3|t|5", "100008|3,0|f|3")
    }

    @Test
    fun `without deviations and dropped Bewertungen there is nothing to tick`() {
        val preview = upload(bewertungen(MUELLER, LEFEVRE))

        assertThat(preview.body())
            .contains(BUTTON, "Wegfallende Bewertungen: 0. Abweichende Namen: 0.")
            .contains("<a href=\"#alle\">", "<a href=\"#speichern\">")
            .doesNotContain("checkbox", "#abweichend", "#wegfallend", "#geaendert")
        // A confirmation for which nobody has asked has no effect.
        assertThat(save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT).statusCode()).isEqualTo(303)
        assertThat(events(KLAUSUR_ID).drop(1)).containsExactly(
            entered("100001", Bewertung.NOTE_1_3),
            entered("100002", Bewertung.NOTE_2_0),
        )
    }

    @Test
    fun `the same file again has nothing to save and leaves no trace`() {
        val file = bewertungen(MUELLER, LEFEVRE)
        val first = upload(file)
        assertThat(save(first).statusCode()).isEqualTo(303)
        val before = data()

        val second = upload(file)

        assertThat(second.statusCode()).isEqualTo(200)
        assertThat(second.body())
            .contains(PREVIEW_TITLE, NOTHING_TO_SAVE)
            .contains("0 neu, 0 geändert, 2 unverändert.")
            .doesNotContain(BUTTON, "checkbox", "name=\"vorschau\"", "#speichern")
        assertThat(tableRows(second.body())).containsExactly(
            ALL_HEADERS,
            "2|Müller|Anna|100001|1,3|unverändert",
            "3|Lefèvre|René|100002|2,0|unverändert",
        )
        assertThat(data()).isEqualTo(before)
        // Not even with the form of the first preview and the version of now.
        val now = vorschau(first).replace("\"version\":1,", "\"version\":3,")
        val response = client.saveBewertungen(KLAUSUR_ID, now)
        assertThat(response.body()).contains(NOTHING_TO_SAVE).doesNotContain(DIFFERS, BUTTON)
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Several previews (ADR 11) ----------

    @Test
    fun `previews of two Pruefungsbloecke in two tabs do not disturb each other`() {
        val klausur = upload(bewertungen(MUELLER, LEFEVRE))
        val projekt = client.uploadBewertungen(PROJEKT_ID, bewertungen(GROSS))

        assertThat(save(klausur).statusCode()).isEqualTo(303)
        assertThat(client.saveBewertungen(PROJEKT_ID, projekt).statusCode()).isEqualTo(303)

        assertThat(bewertungen(KLAUSUR_ID)).containsExactly("100001|1,3|f|2", "100002|2,0|f|3")
        assertThat(bewertungen(PROJEKT_ID)).containsExactly("100005|krank|f|2")
    }

    @Test
    fun `the second of two previews of one Pruefungsblock shows the new state`() {
        val first = upload(bewertungen(MUELLER, DEVIATING))
        val second = upload(bewertungen(LEFEVRE, MUELLER))
        assertThat(save(first, NAMEN_BESTAETIGT).statusCode()).isEqualTo(303)
        val before = data()

        val differs = save(second, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT)

        assertThat(differs.statusCode()).isEqualTo(200)
        assertThat(differs.body())
            .contains(PREVIEW_TITLE, DIFFERS, NOTHING_YET)
            .contains("1 neu, 0 geändert, 1 unverändert. Wegfallende Bewertungen: 1.")
        // The confirmation was for another preview.
        assertThat(ticked(differs)).containsExactly(false)
        assertThat(data()).isEqualTo(before)
        assertThat(save(differs, WEGFALL_BESTAETIGT).statusCode()).isEqualTo(303)
        assertThat(bewertungen(KLAUSUR_ID))
            .containsExactly("100001|1,3|f|2", "100002|2,0|f|5", "100008|3,0|t|6")
    }

    @Test
    fun `the same form twice saves once`() {
        val preview = upload(bewertungen(MUELLER, LEFEVRE))
        assertThat(save(preview).statusCode()).isEqualTo(303)
        val saved = data()

        val again = save(preview)

        assertThat(again.statusCode()).isEqualTo(200)
        assertThat(again.body()).contains(DIFFERS, NOTHING_TO_SAVE).doesNotContain(BUTTON)
        assertThat(data()).isEqualTo(saved)
    }

    @Test
    fun `of eight confirmations at the same time exactly one saves`() {
        val preview = vorschau(upload(bewertungen(MUELLER, LEFEVRE, GROSS)))
        val clients = List(8) { loggedIn("tfischer") }
        val forms = clients.map { it.csrf("/") }

        val responses =
            clients
                .zip(forms)
                .map { (client, csrf) ->
                    CompletableFuture.supplyAsync {
                        client.postMultipart(
                            uploadUrl(KLAUSUR_ID),
                            csrf,
                            SPEICHERN,
                            "vorschau" to preview,
                        )
                    }
                }.map { it.join() }

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        responses.filter { it.statusCode() == 200 }.forEach {
            assertThat(it.body()).contains(DIFFERS, NOTHING_TO_SAVE)
        }
        assertThat(events(KLAUSUR_ID)).hasSize(4)
    }

    // ---------- Many rows (ADR 11) ----------

    @Test
    fun `2000 Bewertungen are entered and changed with one form each`() {
        sql(
            "INSERT INTO benutzer (kennung, vorname, nachname, rolle, matrikelnummer) " +
                "SELECT 'student' || n, 'Vorname ' || n, 'Nachname', 'student', 200000 + n " +
                "FROM generate_series(1, 2000) n",
        )

        fun file(note: String) =
            bewertungen(
                *(1..2000)
                    .map { listOf(200000 + it, "Vorname $it", "Nachname", note) }
                    .toTypedArray(),
            )

        val entered = save(upload(file("2,3")))
        assertThat(entered.statusCode()).isEqualTo(303)
        assertThat(client.get(entered.location!!).body())
            .contains("2000 neu, 0 geändert, 0 unverändert, 0 gelöscht.", "Bewertungen: 2000")
        val changed = save(upload(file("5,0")))

        assertThat(changed.statusCode()).isEqualTo(303)
        assertThat(client.get(changed.location!!).body())
            .contains("0 neu, 2000 geändert, 0 unverändert, 0 gelöscht.")
        assertThat(
            rows(
                "SELECT typ, count(*), count(DISTINCT vorgang_id), max(nummer) FROM " +
                    "pruefungsblock_events " +
                    "WHERE begruendung = 'Bewertungen hochgeladen' GROUP BY typ ORDER BY typ",
            ),
        ).containsExactly("BewertungEingetragen|2000|1|2001", "BewertungGeaendert|2000|1|4001")
        assertThat(rows("SELECT bewertung, count(*) FROM bewertung GROUP BY bewertung"))
            .containsExactly("5,0|2000")
    }

    @Test
    fun `2000 rows with the longest names fit into the form`() {
        // 100 characters of four bytes each, in the file and in the Benutzerverzeichnis.
        val long = "\uD842\uDFB7".repeat(100)
        sql(
            "INSERT INTO benutzer (kennung, vorname, nachname, rolle, matrikelnummer) " +
                "SELECT 'student' || n, '$long', '$long', 'student', 200000 + n " +
                "FROM generate_series(1, 2000) n",
        )
        val other = "\uD842\uDFB7".repeat(99) + "x"
        val rows = (1..2000).map { listOf(200000 + it, long, other, "2,3") }

        val preview = upload(bewertungen(*rows.toTypedArray()))

        assertThat(preview.body()).contains(PREVIEW_TITLE)
        assertThat(vorschau(preview).toByteArray().size)
            .isBetween(3 * 1024 * 1024, 4 * 1024 * 1024)
        assertThat(save(preview, NAMEN_BESTAETIGT).statusCode()).isEqualTo(303)
        assertThat(rows("SELECT count(*) FROM bewertung")).containsExactly("2000")
    }

    @Test
    fun `a preview that does not fit into the form is refused at the upload`() {
        // Only the Benutzerverzeichnis can have such names.
        val huge = "a".repeat(3 * 1024 * 1024)
        sql("UPDATE benutzer SET nachname = '$huge' WHERE kennung IN ('amueller', 'rlefevre')")
        val before = data()

        val response = upload(bewertungen(MUELLER, LEFEVRE))

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(UPLOAD_TITLE, "<a href=\"#datei\">Die Datei enthält zu viel Text.</a>")
            .doesNotContain(huge)
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Something changes after the preview ----------

    @Test
    fun `a Pruefer who has lost the assignment sees nothing any more and saves nothing`() {
        write(KLAUSUR_ID, entered("100005", Bewertung.KRANK))
        val preview = upload(bewertungen(MUELLER, DEVIATING))
        val without = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, without))
        val before = data()
        val unknown = client.get("/pruefungsblock/gibt-es-nicht")

        val responses =
            listOf(
                save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT),
                save(preview),
                client.saveBewertungen(KLAUSUR_ID, "unlesbar"),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
            assertThat(it.body())
                .doesNotContain("Müller", "Wurst", "Berg", "Groß", "Analysis")
                .doesNotContain("100001", "100005", "100008", "krank")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a preview is not saved after the Abschluss`() {
        val preview = upload(bewertungen(MUELLER, LEFEVRE))
        write(KLAUSUR_ID, entered("100005", Bewertung.KRANK), PruefungsblockAbgeschlossen(1))
        val before = data()

        listOf(save(preview), client.saveBewertungen(KLAUSUR_ID, "unlesbar")).forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(UPLOAD_TITLE, "<div role=\"alert\">", ABGESCHLOSSEN)
                .contains("<p>Dieser Prüfungsblock ist abgeschlossen.")
                .doesNotContain("id=\"datei\"", "#datei", BUTTON, "<table", "Müller", "100001")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a preview of a removed Pruefungsblock finds nothing`() {
        val preview = upload(bewertungen(MUELLER))
        write(KLAUSUR_ID, PruefungsblockEntfernt(KLAUSUR))
        val before = data()

        assertThat(save(preview).statusCode()).isEqualTo(404)
        assertThat(loggedIn("uhoffmann").saveBewertungen(KLAUSUR_ID, preview).statusCode())
            .isEqualTo(404)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `any change of the Pruefungsblock leads to a new preview`() {
        val preview = upload(bewertungen(MUELLER))
        // Nothing of it is on the page.
        val changed = KLAUSUR.copy(pruefer = KLAUSUR.pruefer + kennung("sfischer"))
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, changed))
        val before = data()

        val differs = save(preview)

        assertThat(differs.body()).contains(PREVIEW_TITLE, DIFFERS, BUTTON)
        assertThat(data()).isEqualTo(before)
        assertThat(save(differs).statusCode()).isEqualTo(303)
    }

    @Test
    fun `with another Art or without a student the rows have errors now`() {
        val preview = upload(bewertungen(MUELLER, GROSS))
        sql("DELETE FROM benutzer WHERE kennung = 'jgross'")
        val before = data()

        val withoutStudent = save(preview)

        assertThat(withoutStudent.statusCode()).isEqualTo(200)
        assertThat(withoutStudent.body())
            .contains(UPLOAD_TITLE, ERRORS_NOW)
            .contains("<p>Die Datei wurde nicht angenommen: 1 Zeile enthält Fehler.</p>")
            .doesNotContain(BUTTON)
        assertThat(tableRows(withoutStudent.body())).containsExactly(
            "Zeile|Matrikelnummer|Vorname|Nachname|Bewertung|Fehler",
            "3|100005|Jörg|Groß|krank|Matrikelnummer: „100005“ ist nicht bekannt.",
        )
        assertThat(data()).isEqualTo(before)

        database.withBenutzer()
        val changed = KLAUSUR.copy(art = BewertungArt.UNBENOTET)
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, changed))
        val events = data()
        val otherArt = save(preview)

        assertThat(otherArt.body()).contains(UPLOAD_TITLE, ERRORS_NOW)
        assertThat(tableRows(otherArt.body())).contains(
            "2|100001|Anna|Müller|1,3|" +
                "Bewertung: „1,3“ gibt es nur bei benoteten Prüfungsblöcken.",
        )
        assertThat(data()).isEqualTo(events)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            // Deviates now, still fits, has deviated before, and belongs to a dropped Bewertung.
            "nachname = 'Schmidt' WHERE kennung = 'amueller'",
            "vorname = 'Anna Maria' WHERE kennung = 'amueller'",
            "nachname = 'van der Berg' WHERE kennung = 'lvdberg'",
            "nachname = 'Gross' WHERE kennung = 'jgross'",
        ],
    )
    fun `a changed name in the Benutzerverzeichnis leads to a new preview`(change: String) {
        write(KLAUSUR_ID, entered("100005", Bewertung.KRANK))
        val preview = upload(bewertungen(MUELLER, DEVIATING))
        val before = data()
        sql("UPDATE benutzer SET $change")

        val differs = save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT)

        assertThat(differs.statusCode()).isEqualTo(200)
        assertThat(differs.body())
            .contains(PREVIEW_TITLE, DIFFERS, change.substringAfter("'").substringBefore("'"))
        assertThat(ticked(differs)).containsExactly(false, false)
        assertThat(data()).isEqualTo(before)
        assertThat(save(differs, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT).statusCode()).isEqualTo(303)
    }

    // ---------- What the form contains is not trusted ----------

    @Test
    fun `an unreadable form shows the page for the upload and saves nothing`() {
        val form = vorschau(upload(bewertungen(MUELLER, LEFEVRE)))
        val row = form.substringAfter("\"zeilen\":[").substringBefore("}") + "}"
        val name = form.substringAfter("\"namen\":[").substringBefore("}") + "}"
        val before = data()
        val forms =
            listOf(
                "",
                "keine Vorschau",
                "null",
                "[]",
                "{}",
                "[$form]",
                form.dropLast(1),
                "$form}",
                form.replace("\"version\":1,", ""),
                form.replace("\"version\":1,", "\"version\":\"1\","),
                form.replace("\"version\":1,", "\"version\":1.5,"),
                form.replace("\"version\":1,", "\"version\":0,"),
                form.replace("\"version\":1,", "\"version\":1,\"mehr\":1,"),
                form.replace("\"$KLAUSUR_ID\"", "\"1\""),
                form.replace("\"$KLAUSUR_ID\"", "null"),
                // The ID of another Pruefungsblock to which the Pruefer is assigned.
                form.replace("$KLAUSUR_ID", "$PROJEKT_ID"),
                form.replace(row, "null"),
                form.replace(name, "null"),
                form.replace("\"zeile\":2,", "\"zeile\":\"2\","),
                form.replace("\"zeile\":2,", "\"zeile\":1,"),
                form.replace("\"zeile\":2,", "\"zeile\":3,"),
                form.replace("\"zeile\":2,", "\"zeile\":2,\"mehr\":\"\","),
                form.replace("\"bewertung\":\"1,3\"", "\"bewertung\":1.3"),
                form.replace("\"bewertung\":\"1,3\"", "\"bewertung\":null"),
                form.replace(name, "$name,$name"),
                form.replace(name, name.replace("100001", "x")),
                form.replace(Regex("\"zeilen\":\\[.*?]"), "\"zeilen\":[]"),
            )

        forms.forEach {
            assertThat(it).isNotEqualTo(form)
            val response = client.saveBewertungen(KLAUSUR_ID, it, NAMEN_BESTAETIGT)

            assertThat(response.statusCode()).describedAs(it).isEqualTo(200)
            assertThat(response.body())
                .describedAs(it)
                .contains(UPLOAD_TITLE, UNREADABLE)
                .doesNotContain("Die Datei wurde nicht angenommen.", "<table")
        }
        // Without the field, and with a file in its place.
        val url = uploadUrl(KLAUSUR_ID)
        listOf(
            client.postMultipart(url, client.csrf("/"), SPEICHERN),
            client.postMultipart(
                url,
                client.csrf("/"),
                SPEICHERN,
                "vorschau" to form.toByteArray(),
            ),
        ).forEach { assertThat(it.body()).contains(UPLOAD_TITLE, UNREADABLE) }
        assertThat(data()).isEqualTo(before)
        assertThat(client.saveBewertungen(KLAUSUR_ID, form).statusCode()).isEqualTo(303)
    }

    @Test
    fun `a form with names that share a hash code takes no longer than others of its size`() {
        val form = vorschau(upload(bewertungen(MUELLER)))
        val before = data()
        // As many as fit into the form. The 1 is there because no Matrikelnummer begins with 0.
        val names =
            collidingTexts(28_000, COLLIDING_DIGITS, length = 15).joinToString(",") {
                "{\"matrikelnummer\":\"1$it\",\"vorname\":\"\",\"nachname\":\"\"}"
            }
        val prepared = form.replace("\"namen\":[", "\"namen\":[$names,")

        // A fraction of a second. If a Matrikelnummer had no order, it would take about 15.
        val response =
            assertTimeout(Duration.ofSeconds(3)) { client.saveBewertungen(KLAUSUR_ID, prepared) }

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(PREVIEW_TITLE, DIFFERS)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `the rows of a changed form get the errors of a file`() {
        val form = vorschau(upload(bewertungen(MUELLER, LEFEVRE)))
        val row = form.substringAfter("\"zeilen\":[").substringBefore("}") + "}"
        val before = data()
        val again = row.replace("\"zeile\":2,", "\"zeile\":9,")
        val twice = "Matrikelnummer: Sie steht schon in Zeile 2."
        val forms =
            mapOf(
                // Also with another Bewertung, so that no Map can decide which one counts.
                form.replaceFirst("]", ",$again]") to twice,
                form.replaceFirst("]", ",${again.replace("1,3", "5,0")}]") to twice,
                form.replaceFirst("\"100001\"", "\"999999\"") to
                    "Matrikelnummer: „999999“ ist nicht bekannt.",
                form.replace("\"1,3\"", "\"1,5\"") to
                    "Bewertung: „1,5“ ist keine zulässige Bewertung.",
                form.replace("\"1,3\"", "\"bestanden\"") to
                    "Bewertung: „bestanden“ gibt es nur bei unbenoteten Prüfungsblöcken.",
                form.replaceFirst("\"Anna\"", "\"  \"") to "Vorname fehlt.",
                form.replaceFirst("\"Anna\"", "\"${"x".repeat(101)}\"") to
                    "Vorname: Er hat mehr als 100 Zeichen.",
                form.replaceFirst("\"Müller\"", "\"Mül\u200Bler\"") to
                    "Nachname: Er enthält unsichtbare Zeichen.",
            )

        forms.forEach { (changed, error) ->
            assertThat(changed).isNotEqualTo(form)
            val response =
                client.saveBewertungen(
                    KLAUSUR_ID,
                    changed,
                    NAMEN_BESTAETIGT,
                    WEGFALL_BESTAETIGT,
                )

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(response.body()).contains(UPLOAD_TITLE, "1 Zeile enthält Fehler.")
            assertThat(tableRows(response.body())[1]).endsWith("|$error")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `an abweichender Name of a changed form must be confirmed and is stored without spaces`() {
        val form = vorschau(upload(bewertungen(MUELLER)))
        val changed = form.replaceFirst("\"Anna\"", "\" Hanna \"")
        assertThat(changed).isNotEqualTo(form)

        assertThat(client.saveBewertungen(KLAUSUR_ID, changed).body()).contains(NAMES_MISSING)
        val saved = client.saveBewertungen(KLAUSUR_ID, changed, NAMEN_BESTAETIGT)

        assertThat(saved.statusCode()).isEqualTo(303)
        assertThat(events(KLAUSUR_ID).last())
            .isEqualTo(AbweichenderNameBestaetigt(matrikelnummer("100001"), "Hanna", "Müller"))
    }

    @Test
    fun `a request without one of the two buttons saves nothing`() {
        val file = bewertungen(MUELLER)
        val form = "vorschau" to vorschau(upload(file))
        val url = uploadUrl(KLAUSUR_ID)
        val before = data()

        val responses =
            listOf(
                client.postMultipart(url, client.csrf("/"), "datei" to file, form),
                client.postMultipart(url, client.csrf("/"), "aktion" to "löschen", form),
                client.post(url, client.csrf("/"), form),
            )

        responses.forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(UPLOAD_TITLE)
                .doesNotContain("<div role=\"alert\">", "<table")
        }
        assertThat(data()).isEqualTo(before)
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "sfischer"])
    fun `whoever must not upload gets the answer of an unknown address`(kennung: String) {
        val preview = vorschau(upload(bewertungen(MUELLER)))
        val before = data()
        val other = loggedIn(kennung)
        val unknown = withoutToken(other.get("/pruefungsblock/gibt-es-nicht"))

        listOf(preview, "unlesbar", preview.replace("$KLAUSUR_ID", "$PROJEKT_ID")).forEach {
            val response = other.saveBewertungen(KLAUSUR_ID, it, NAMEN_BESTAETIGT)

            assertThat(response.statusCode()).isEqualTo(404)
            assertThat(withoutToken(response)).isEqualTo(unknown)
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `an invalid and an unknown ID get the answer of an unknown address`() {
        val pruefungsamt = loggedIn("uhoffmann")
        val preview = vorschau(upload(bewertungen(MUELLER)))
        val before = data()
        val unknown = withoutToken(pruefungsamt.get("/pruefungsblock/gibt-es-nicht"))

        listOf("${pruefungsblockId(99)}", "1", "$KLAUSUR_ID%20").forEach { id ->
            listOf(preview, "unlesbar").forEach {
                val response =
                    pruefungsamt.postMultipart(
                        "/pruefungsblock/$id/hochladen",
                        pruefungsamt.csrf("/"),
                        SPEICHERN,
                        "vorschau" to it,
                    )
                assertThat(response.statusCode()).describedAs(id).isEqualTo(404)
                assertThat(withoutToken(response)).describedAs(id).isEqualTo(unknown)
            }
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `saving needs a CSRF token and a login`() {
        val form = "vorschau" to vorschau(upload(bewertungen(MUELLER)))
        val url = uploadUrl(KLAUSUR_ID)
        val before = data()

        listOf(
            client.postMultipart(url, SPEICHERN, form),
            client.postMultipart(url, "_csrf" to "falsch", SPEICHERN, form),
        ).forEach { assertThat(it.statusCode()).isEqualTo(403) }
        val anonymous = TestClient(server.url()).postMultipart(url, SPEICHERN, form)

        assertThat(anonymous.statusCode()).isIn(302, 303)
        assertThat(anonymous.location).startsWith("/login")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and nothing of the form is in an address or in the log`(
        output: CapturedOutput,
    ) {
        val html = "\"><script>x</script>"
        sql("UPDATE benutzer SET nachname = '$html' WHERE kennung IN ('amueller', 'jgross')")
        write(KLAUSUR_ID, entered("100005", Bewertung.KRANK), entered("777777", Bewertung.FEHLT))
        val file = bewertungen(listOf(100001, "Geheim$html", "Name", "1,3"))

        val preview = upload(FormFile(file, name = "Geheim.xlsx"))
        val missing = save(preview)
        val changed = client.saveBewertungen(KLAUSUR_ID, vorschau(preview).replace("1,3", "Geheim"))
        val unreadable = client.saveBewertungen(KLAUSUR_ID, vorschau(preview) + "Geheim")
        val saved = save(preview, NAMEN_BESTAETIGT, WEGFALL_BESTAETIGT)
        val page = client.get(saved.location!!)

        assertThat(tableRows(preview.body())).contains(
            "2|100001|Geheim$html Name|Anna $html",
            "$html|Jörg|100005|krank",
            "nicht im Benutzerverzeichnis|777777|fehlt",
            "2|$html|Anna|100001|1,3|neu",
        )
        assertThat(saved.statusCode()).isEqualTo(303)
        assertThat(saved.location).isEqualTo("/pruefungsblock/$KLAUSUR_ID")
        listOf(preview, missing, changed, unreadable, page).forEach {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body()).doesNotContain("<script>x")
            assertThat(addresses(it.body())).allSatisfy { address ->
                assertThat(address).matches(
                    "$FRAME_ADDRESS|$VORLAGE|#[A-Za-z]+|" +
                        "/pruefungsbloecke\\?semester=2026-WS|" +
                        "/pruefungsblock/$KLAUSUR_ID" +
                        "(/hochladen|/abschliessen|/bewertungen-loeschen)?",
                )
            }
        }
        assertThat(output.all)
            .doesNotContain("Geheim", "script", "100001", "100005", "777777", "krank", "fehlt")
    }

    // ---------- What Bewertungen change elsewhere ----------

    @Test
    fun `uploaded Bewertungen lock the Stammdaten and prevent removing`() {
        assertThat(save(upload(bewertungen(MUELLER))).statusCode()).isEqualTo(303)
        val before = data()
        val pruefungsamt = loggedIn("uhoffmann")
        val url = "/pruefungsblock/$KLAUSUR_ID"
        val version = "version" to "2"

        fun change(vararg changes: Pair<String, String>): HttpResponse<String> {
            val fields =
                linkedMapOf(
                    "datum" to "2027-02-01",
                    "beginn" to "08:00",
                    "namen" to "Analysis\nMathematik 1",
                    "art" to "benotet",
                    "pruefer" to "tfischer",
                    "studiengaenge" to "AI-B",
                ) + changes
            val csrf = pruefungsamt.csrf("/")
            val button = "aktion" to "speichern"
            return pruefungsamt.post(
                "$url/aendern",
                csrf,
                version,
                button,
                *fields.toList().toTypedArray(),
            )
        }

        listOf(
            "datum" to "2027-02-02",
            "beginn" to "09:00",
            "namen" to "Analysis",
            "art" to "unbenotet",
        ).forEach {
            assertThat(change(it).body())
                .describedAs(it.first)
                .contains("<a href=\"#gesperrt\">")
        }
        assertThat(pruefungsamt.get("$url/entfernen").body())
            .doesNotContain("Prüfungsblock endgültig", "name=\"version\"")
        pruefungsamt.post("$url/entfernen", pruefungsamt.csrf("/"), version)
        assertThat(data()).isEqualTo(before)
        // The Pruefer can still change.
        assertThat(change("pruefer" to "sfischer").statusCode()).isEqualTo(303)
        assertThat(events(KLAUSUR_ID).last())
            .isInstanceOf(PruefungsblockStammdatenGeaendert::class.java)
    }

    @Test
    fun `the page for the upload says how many Bewertungen a file replaces`() {
        val url = uploadUrl(KLAUSUR_ID)
        val without = client.get(url).body()
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val one = client.get(url).body()
        write(KLAUSUR_ID, entered("100002", Bewertung.NOTE_1_3))
        val two = client.get(url).body()
        write(KLAUSUR_ID, PruefungsblockAbgeschlossen(2))
        val abgeschlossen = client.get(url).body()

        listOf(without, one, two).forEach {
            assertThat(it).contains(
                "<p>Nach dem Hochladen zeigt eine Vorschau, was sich ändert. Gespeichert wird " +
                    "erst, wenn Sie die Vorschau bestätigen.</p>",
            )
        }
        assertThat(without).doesNotContain("Für diesen Prüfungsblock")
        assertThat(one).contains(
            "<p>Für diesen Prüfungsblock ist 1 Bewertung gespeichert. Die Datei ersetzt sie.</p>",
        )
        assertThat(two).contains(
            "<p>Für diesen Prüfungsblock sind 2 Bewertungen gespeichert. Die Datei ersetzt sie " +
                "alle.</p>",
        )
        assertThat(abgeschlossen).doesNotContain("Für diesen Prüfungsblock", "Vorschau")
    }

    // ---------- Helpers ----------

    /** The assigned Pruefer sends the file for the Klausur. */
    private fun upload(file: Any): HttpResponse<String> = client.uploadBewertungen(KLAUSUR_ID, file)

    private fun save(
        preview: HttpResponse<String>,
        vararg confirmations: Pair<String, String>,
    ): HttpResponse<String> = client.saveBewertungen(KLAUSUR_ID, preview, *confirmations)

    /** Whether the checkboxes of the page are ticked, in their order. */
    private fun ticked(response: HttpResponse<String>): List<Boolean> =
        Regex("<input type=\"checkbox\"[^>]*>")
            .findAll(response.body())
            .map { " checked" in it.value }
            .toList()

    private fun entered(
        matrikelnummer: String,
        bewertung: Bewertung,
    ) = BewertungEingetragen(matrikelnummer(matrikelnummer), bewertung)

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

    /** The derived table: Matrikelnummer, Bewertung, whether it is deleted, and its last event. */
    private fun bewertungen(id: PruefungsblockId): List<String> =
        rows(
            "SELECT matrikelnummer, bewertung, geloescht, letzte_event_nummer FROM bewertung " +
                "WHERE pruefungsblock_id = '$id' ORDER BY matrikelnummer",
        )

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
