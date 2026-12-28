package sigma

import org.assertj.core.api.Assertions.assertThat
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.adapter.persistence.EventLog
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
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
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val TITLE = "<h1>Prüfungsblock abschließen</h1>"
private const val BUTTON = "<button>Prüfungsblock abschließen</button>"
private const val CHANGED =
    "<p role=\"alert\">Der Prüfungsblock wurde nicht abgeschlossen, weil er sich seit der " +
        "Anzeige geändert hat. Unten steht der aktuelle Stand.</p>"
private const val CLOSED_MEANWHILE =
    "<p role=\"alert\">Der Prüfungsblock wurde inzwischen abgeschlossen. Das kann auch ein " +
        "doppelter Klick auf die Schaltfläche gewesen sein.</p>"
private const val NO_BEWERTUNGEN =
    "<strong>Dieser Prüfungsblock hat keine Bewertungen. Er lässt sich erst abschließen, wenn " +
        "mindestens eine eingetragen ist.</strong>"
private const val ABGESCHLOSSEN =
    "<strong>Dieser Prüfungsblock ist abgeschlossen. Korrekturen macht nur noch das " +
        "Prüfungsamt.</strong>"
private const val NOT_UPLOADABLE =
    "Dieser Prüfungsblock ist abgeschlossen. Es können keine Bewertungen mehr hochgeladen werden."
private const val NOT_DELETABLE =
    "Dieser Prüfungsblock ist abgeschlossen. Seine Bewertungen lassen sich nicht mehr auf " +
        "einmal löschen."
private const val NOTICE =
    "<p role=\"status\">Der Prüfungsblock wurde abgeschlossen. Die Studierenden sehen jetzt " +
        "ihre Bewertungen.</p>"
private const val HINT_BEFORE = "<p>Studierende sehen die Bewertungen erst nach dem Abschluss.</p>"
private const val HINT_AFTER = "<p>Korrekturen macht nur noch das Prüfungsamt.</p>"
private const val HEADERS = "Nachname|Vorname|Matrikelnummer|Bewertung"
private const val LISTE = "/pruefungsbloecke"
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val KLAUSUR_ID = pruefungsblockId(1)
private val PROJEKT_ID = pruefungsblockId(2)
private const val KLAUSUR_URL = "/pruefungsblock/00000000-0000-0000-0000-000000000001"
private const val LINK = "<a href=\"$KLAUSUR_URL/abschliessen\">Prüfungsblock abschließen</a>"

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

/** Closing a Pruefungsblock (user story U10), with the complete server. */
class PruefungsblockAbschliessenTest {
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

    // ---------- Page ----------

    @Test
    fun `the page shows all Stammdaten, all Bewertungen and what the Abschluss means`() {
        write(
            KLAUSUR_ID,
            entered("888888", Bewertung.KRANK),
            entered("100001", Bewertung.NOTE_1_3),
            entered("100005", Bewertung.TAEUSCHUNG),
            entered("100002", Bewertung.NOTE_2_0),
            BewertungGeloescht(matrikelnummer("100002"), Bewertung.NOTE_2_0),
        )
        val before = data()

        val response = client.get(url())

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(TITLE, "<dd>Analysis</dd>", "<dd>Mathematik 1</dd>")
            .contains("<dd>01.02.2027</dd>", "<dd>08:00 Uhr</dd>", "<dd>benotet</dd>")
            .contains(
                "<dd>Thomas Fischer (tfischer)</dd>",
                "<dd>Angewandte Informatik (AI-B)</dd>",
                "<strong>Dieser Prüfungsblock hat 3 Bewertungen.</strong>",
                "Nach dem Abschluss sehen die Studierenden ihre Bewertungen. Es kann dann " +
                    "niemand mehr Bewertungen hochladen oder alle auf einmal löschen. " +
                    "Korrekturen macht nur noch das Prüfungsamt.",
                "<caption id=\"bewertungen-titel\">Bewertungen: 3</caption>",
                "<form method=\"post\" action=\"${url()}\">",
                BUTTON,
                "<a href=\"$KLAUSUR_URL\">Abbrechen</a>",
                backLink(KLAUSUR_URL, "Analysis, Mathematik 1"),
            ).doesNotContain("<p role=\"alert\">", NO_BEWERTUNGEN, ABGESCHLOSSEN)
        val rows = tableRows(response.body())
        assertThat(rows).containsExactly(
            HEADERS,
            "Groß|Jörg|100005|taeuschung",
            "Müller|Anna|100001|1,3",
            "nicht im Benutzerverzeichnis|888888|krank",
        )
        // Exactly what the page of the Pruefungsblock shows.
        assertThat(tableRows(client.get(KLAUSUR_URL).body())).isEqualTo(rows)
        assertThat(version(response)).isEqualTo("6")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a single Bewertung is named as one and is enough`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))

        val page = client.get(url())

        assertThat(page.body())
            .contains("<strong>Dieser Prüfungsblock hat 1 Bewertung.</strong>")
        assertThat(close(page).statusCode()).isEqualTo(303)
        assertThat(events(KLAUSUR_ID).last()).isEqualTo(PruefungsblockAbgeschlossen(1))
    }

    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "uhoffmann"])
    fun `the page of the Pruefungsblock says what comes next in each Zustand`(kennung: String) {
        val benutzer = loggedIn(kennung)
        assertThat(benutzer.get(KLAUSUR_URL).body())
            .contains(zustandMark("ohne Bewertungen"))
            .doesNotContain("abschliessen", HINT_BEFORE, HINT_AFTER)

        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        assertThat(benutzer.get(KLAUSUR_URL).body())
            .contains(zustandMark("Bewertungen eingetragen"), LINK, HINT_BEFORE)
            .doesNotContain(HINT_AFTER)

        write(KLAUSUR_ID, PruefungsblockAbgeschlossen(1))
        assertThat(benutzer.get(KLAUSUR_URL).body())
            .contains(zustandMark("abgeschlossen"), HINT_AFTER)
            .doesNotContain("abschliessen", HINT_BEFORE)
    }

    // ---------- Closing (requirements, section 4.4) ----------

    @ParameterizedTest
    @CsvSource("tfischer, pruefer", "uhoffmann, pruefungsamt")
    fun `after the Abschluss nobody uploads, deletes all Bewertungen or closes again`(
        kennung: String,
        rolle: String,
    ) {
        val benutzer = loggedIn(kennung)
        upload(KLAUSUR_ID, bewertungen(MUELLER, LEFEVRE), by = benutzer)
        // Other tabs that are open before the Abschluss.
        val preview = benutzer.uploadBewertungen(KLAUSUR_ID, bewertungen(MUELLER, LEFEVRE, GROSS))
        val deletion = benutzer.get(deleteUrl())
        assertThat(preview.body()).contains("1 neu, 0 geändert, 2 unverändert.")
        assertThat(deletion.body()).contains("2 Bewertungen werden gelöscht.")

        val response = close(benutzer.get(url()), by = benutzer)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(KLAUSUR_URL)
        // One complete event with an Aenderungsvorgang of its own.
        assertThat(events(KLAUSUR_ID).drop(3)).containsExactly(PruefungsblockAbgeschlossen(2))
        assertThat(
            rows(
                "SELECT nummer, typ, daten_version, zeitpunkt = '2026-12-23T08:00Z', kennung, " +
                    "rolle, " +
                    "begruendung FROM pruefungsblock_events " +
                    "WHERE vorgang_id = (SELECT vorgang_id FROM pruefungsblock_events " +
                    "WHERE typ = 'PruefungsblockAbgeschlossen')",
            ),
        ).containsExactly(
            "4|PruefungsblockAbgeschlossen|1|t|$kennung|$rolle|Prüfungsblock abgeschlossen",
        )
        // The derived tables. The other Pruefungsblock stays open.
        assertThat(
            rows("SELECT id, abgeschlossen, letzte_event_nummer FROM pruefungsblock ORDER BY id"),
        ).containsExactly("$KLAUSUR_ID|t|4", "$PROJEKT_ID|f|1")
        val closed = data()
        database.recalculateDerivedTables()
        assertThat(data()).isEqualTo(closed)
        assertShownAsClosed(benutzer)

        // Both tabs from before.
        assertThat(benutzer.saveBewertungen(KLAUSUR_ID, preview).body())
            .contains("weil der Prüfungsblock inzwischen abgeschlossen wurde.")
        assertThat(delete(benutzer, version(deletion)).body())
            .contains("Es wurde nichts gelöscht")
        // New attempts with the current version, and the pages offer none.
        assertThat(delete(benutzer, "4").body()).contains(NOT_DELETABLE)
        assertThat(benutzer.get(deleteUrl()).body())
            .contains(NOT_DELETABLE)
            .doesNotContain("name=\"version\"")
        val file = bewertungen(MUELLER, LEFEVRE, GROSS)
        assertThat(benutzer.uploadBewertungen(KLAUSUR_ID, file).body()).contains(NOT_UPLOADABLE)
        assertThat(benutzer.get(uploadUrl(KLAUSUR_ID)).body())
            .contains(NOT_UPLOADABLE)
            .doesNotContain("type=\"file\"")
        assertNotClosable(benutzer, ABGESCHLOSSEN)
        assertThat(data()).isEqualTo(closed)
    }

    @Test
    fun `after the Abschluss the Pruefer can still change, but not the Datum`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        assertThat(close(client.get(url())).statusCode()).isEqualTo(303)
        val pruefungsamt = loggedIn("uhoffmann")
        val closed = data()

        val other = KLAUSUR.copy(datum = LocalDate.of(2027, 2, 8))
        assertThat(change(pruefungsamt, other).body()).contains("<a href=\"#gesperrt\">")
        assertThat(data()).isEqualTo(closed)

        val pruefer = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        assertThat(change(pruefungsamt, pruefer).statusCode()).isEqualTo(303)
        val state = repository.find(KLAUSUR_ID)!!
        assertThat(state.stammdaten).isEqualTo(pruefer)
        assertThat(state.abgeschlossen).isTrue()
    }

    // ---------- Something changes after the page was shown (ADR 7) ----------

    @Test
    fun `after another upload nothing is closed, and the page shows the new Bewertungen`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER, LEFEVRE))
        val page = client.get(url())
        // As many Bewertungen as before, but others.
        upload(KLAUSUR_ID, bewertungen(MUELLER, GROSS), WEGFALL_BESTAETIGT)

        val changed = assertChanged(page)

        assertThat(changed.body()).contains("hat 2 Bewertungen.", BUTTON)
        assertThat(tableRows(changed.body()))
            .containsExactly(HEADERS, "Groß|Jörg|100005|krank", "Müller|Anna|100001|1,3")
        // Confirming the state that is shown now closes it.
        assertThat(close(changed).statusCode()).isEqualTo(303)
        assertThat(events(KLAUSUR_ID).last()).isEqualTo(PruefungsblockAbgeschlossen(2))
    }

    @Test
    fun `a change of the Stammdaten alone prevents the Abschluss, and the page shows it`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        val page = client.get(url())
        assertThat(page.body()).doesNotContain("Sabine Fischer")
        val more = KLAUSUR.copy(pruefer = KLAUSUR.pruefer + kennung("sfischer"))
        assertThat(change(loggedIn("uhoffmann"), more).statusCode()).isEqualTo(303)

        val changed = assertChanged(page)

        assertThat(changed.body()).contains("<dd>Sabine Fischer (sfischer)</dd>", BUTTON)
        assertThat(version(changed)).isEqualTo("3")
        assertThat(close(changed).statusCode()).isEqualTo(303)
    }

    @Test
    fun `after all Bewertungen were deleted there is nothing left to close`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        val page = client.get(url())
        assertThat(delete(client, version(client.get(deleteUrl()))).statusCode()).isEqualTo(303)

        assertThat(assertChanged(page).body())
            .contains(NO_BEWERTUNGEN)
            .doesNotContain(BUTTON, "<table")
    }

    @Test
    fun `a double click closes once, and the page does not deny it`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        val page = client.get(url())
        assertThat(close(page).statusCode()).isEqualTo(303)
        val closed = data()

        val again = close(page)

        assertThat(again.statusCode()).isEqualTo(200)
        assertThat(again.body())
            .contains(TITLE, CLOSED_MEANWHILE, ABGESCHLOSSEN)
            .doesNotContain("nicht abgeschlossen", BUTTON, "<table")
        assertThat(data()).isEqualTo(closed)
    }

    /** The names are no part of the Pruefungsblock, and the Bewertungen stay the same. */
    @Test
    fun `a changed name in the Benutzerverzeichnis does not prevent the Abschluss`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        val page = client.get(url())
        sql("UPDATE benutzer SET nachname = 'Schmidt' WHERE kennung = 'amueller'")

        assertThat(close(page).statusCode()).isEqualTo(303)

        assertThat(repository.find(KLAUSUR_ID)!!.abgeschlossen).isTrue()
    }

    @Test
    fun `a Pruefer who has lost the assignment sees nothing any more and closes nothing`() {
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        val page = client.get(url())
        val without = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        assertThat(change(loggedIn("uhoffmann"), without).statusCode()).isEqualTo(303)
        val before = data()

        val response = close(page)

        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(withoutToken(response)).isEqualTo(unknownAddress(client))
        assertThat(response.body()).doesNotContain("Analysis", "Bewertung", "Müller", "100001")
        assertThat(data()).isEqualTo(before)
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource("pruefer, 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle while the page is open prevents the Abschluss`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val pruefungsamt = loggedIn("uhoffmann")
        val page = pruefungsamt.get(url())
        val before = data()
        sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val response = close(page, by = pruefungsamt)

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `the Abschluss needs the current version`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val before = data()

        listOf(null, "", "abc", "0", "-2", "02", "1", "3", "4294967298", "9".repeat(30)).forEach {
            val fields = listOfNotNull(it?.let { "version" to it }, client.csrf("/"))
            val response = client.post(url(), *fields.toTypedArray())

            assertThat(response.statusCode()).describedAs(it).isEqualTo(200)
            assertThat(response.body()).describedAs(it).contains(CHANGED, BUTTON)
            assertThat(version(response)).isEqualTo("2")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `of eight people who close at the same time exactly one succeeds`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val clients = List(8) { loggedIn("tfischer") }
        val pages = clients.map { it.get(url()) }

        val responses =
            simultaneously(clients.zip(pages).map { (by, page) -> { close(page, by) } })

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        assertThat(responses.filter { it.statusCode() == 200 })
            .allSatisfy { assertThat(it.body()).contains(CLOSED_MEANWHILE, ABGESCHLOSSEN) }
        assertThat(events(KLAUSUR_ID).drop(2)).containsExactly(PruefungsblockAbgeschlossen(1))
    }

    @Test
    fun `of an Abschluss and an upload at the same time only one succeeds`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val closers = List(4) { loggedIn("tfischer") }.map { it to it.get(url()) }
        val file = bewertungen(MUELLER, LEFEVRE)
        val uploaders =
            List(4) { loggedIn("uhoffmann") }.map { it to it.uploadBewertungen(KLAUSUR_ID, file) }

        val responses =
            simultaneously(
                closers.map { (by, page) -> { close(page, by) } } +
                    uploaders.map { (by, preview) -> { by.saveBewertungen(KLAUSUR_ID, preview) } },
            )

        assertThat(responses.count { it.statusCode() == 303 }).isEqualTo(1)
        assertThat(responses.count { it.statusCode() == 200 }).isEqualTo(7)
        // Nobody has closed Bewertungen that he has not seen.
        assertThat(events(KLAUSUR_ID).drop(2)).isIn(
            listOf(PruefungsblockAbgeschlossen(1)),
            listOf(entered("100002", Bewertung.NOTE_2_0)),
        )
    }

    // ---------- Outside of the lists (requirements, section 4.5) ----------

    /** The lists offer the days from 1 March 2026 to 31 August 2027. */
    @ParameterizedTest
    @CsvSource(
        "2026-02-28, tfischer",
        "2026-02-28, uhoffmann",
        "2027-09-01, tfischer",
        "2027-09-01, uhoffmann",
        // Years later, before the day of the Pruefungsblock: the Datum does not matter.
        "2031-05-06, tfischer",
    )
    fun `a Pruefungsblock outside the three Semester is uploaded and closed by its address`(
        datum: LocalDate,
        kennung: String,
    ) {
        val id = pruefungsblockId(3)
        write(id, PruefungsblockAngelegt(PROJEKT.copy(datum = datum, namen = listOf("Fern"))))
        val benutzer = loggedIn(kennung)
        listOf("2026-SS", "2026-WS", "2027-SS").forEach {
            assertThat(benutzer.get("$LISTE?semester=$it").body())
                .contains("<option value=\"$it\" selected>")
                .doesNotContain("Fern", "$id")
        }
        val page = "/pruefungsblock/$id"

        assertThat(benutzer.get(page).body())
            .contains("<a href=\"$page/hochladen\">Bewertungen hochladen</a>")
        upload(id, bewertungen(MUELLER, LEFEVRE), by = benutzer)
        assertThat(benutzer.get(page).body())
            .contains("<a href=\"$page/abschliessen\">Prüfungsblock abschließen</a>")
        val confirmation = benutzer.get("$page/abschliessen")
        val response = close(confirmation, by = benutzer, id = id)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(benutzer.get(response.location!!).body())
            .contains("<h1>Fern</h1>", NOTICE, zustandMark("abgeschlossen"), "Bewertungen: 2")
        assertThat(events(id).last()).isEqualTo(PruefungsblockAbgeschlossen(2))
    }

    // ---------- Nothing to close ----------

    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "uhoffmann"])
    fun `without Bewertungen there is no button, and nothing is closed`(kennung: String) {
        val benutzer = loggedIn(kennung)
        assertNotClosable(benutzer, NO_BEWERTUNGEN)

        // After the last one has been deleted.
        upload(KLAUSUR_ID, bewertungen(MUELLER))
        assertThat(delete(client, version(client.get(deleteUrl()))).statusCode()).isEqualTo(303)
        assertNotClosable(benutzer, NO_BEWERTUNGEN)
    }

    // ---------- Permissions and protection ----------

    /** Also the student whose Bewertung it is, before and after the Abschluss. */
    @ParameterizedTest
    @ValueSource(strings = ["amueller", "sfischer"])
    fun `whoever must not close gets the answer of an unknown address`(kennung: String) {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val other = loggedIn(kennung)

        listOf("2", "3").forEach { version ->
            val before = data()
            val answers =
                listOf(
                    other.get(KLAUSUR_URL),
                    other.get(url()),
                    other.post(url(), other.csrf("/"), "version" to version),
                    other.post(url(), other.csrf("/"), "version" to "1"),
                    other.post(url(), other.csrf("/")),
                )
            assertThat(answers).allSatisfy {
                assertThat(it.statusCode()).isEqualTo(404)
                assertThat(withoutToken(it)).isEqualTo(unknownAddress(other))
            }
            assertThat(data()).isEqualTo(before)
            if (version == "2") assertThat(close(client.get(url())).statusCode()).isEqualTo(303)
        }
    }

    @Test
    fun `an invalid ID, an unknown ID and a removed Pruefungsblock are unknown addresses`() {
        write(PROJEKT_ID, PruefungsblockEntfernt(PROJEKT))
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val pruefungsamt = loggedIn("uhoffmann")
        val before = data()

        listOf("$PROJEKT_ID", "${pruefungsblockId(99)}", "1", "$KLAUSUR_ID%20").forEach {
            val url = "/pruefungsblock/$it/abschliessen"
            val answers =
                listOf(
                    pruefungsamt.get(url),
                    pruefungsamt.post(url, pruefungsamt.csrf("/"), "version" to "2"),
                    pruefungsamt.post(url, pruefungsamt.csrf("/")),
                )
            assertThat(answers).allSatisfy { answer ->
                assertThat(answer.statusCode()).describedAs(it).isEqualTo(404)
                assertThat(withoutToken(answer)).isEqualTo(unknownAddress(pruefungsamt))
            }
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `the Abschluss needs a CSRF token and a login`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        val before = data()
        val version = "version" to "2"

        listOf(
            client.post(url(), version),
            client.post(url(), version, "_csrf" to "invented"),
        ).forEach { assertThat(it.statusCode()).isEqualTo(403) }
        val anonymous = TestClient(server.url()).post(url(), version)

        assertThat(anonymous.statusCode()).isIn(302, 303)
        assertThat(anonymous.location).startsWith("/login")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and no address and no log contains names or Bewertungen`(
        output: CapturedOutput,
    ) {
        val html = "Geheim<script>x</script>"
        val changed = KLAUSUR.copy(namen = listOf(html))
        sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'amueller'")
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, changed))
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3), entered("888888", Bewertung.KRANK))

        val page = client.get(url())
        val outdated = client.post(url(), client.csrf("/"), "version" to "1")
        val closed = close(page)
        val again = close(page)

        assertThat(closed.statusCode()).isEqualTo(303)
        assertThat(closed.location).isEqualTo(KLAUSUR_URL)
        listOf(page, outdated).forEach {
            assertThat(tableRows(it.body())).contains("$html|Anna|100001|1,3")
        }
        listOf(page, outdated, again).forEach {
            assertThat(it.body())
                .contains("<dd>Geheim&lt;script&gt;x&lt;/script&gt;</dd>")
                .doesNotContain("<script>x")
            assertThat(addresses(it.body())).allSatisfy { address ->
                assertThat(address).matches(
                    "$FRAME_ADDRESS|$KLAUSUR_URL(/abschliessen)?",
                )
            }
        }
        assertThat(output.all).doesNotContain("Geheim", "script", "100001", "888888", "krank")
    }

    // ---------- Helpers ----------

    private fun url(id: PruefungsblockId = KLAUSUR_ID) = "/pruefungsblock/$id/abschliessen"

    private fun deleteUrl() = "$KLAUSUR_URL/bewertungen-loeschen"

    /** Uploads and saves the file. */
    private fun upload(
        id: PruefungsblockId,
        file: ByteArray,
        vararg confirmations: Pair<String, String>,
        by: TestClient = client,
    ) {
        val preview = by.uploadBewertungen(id, file)
        assertThat(by.saveBewertungen(id, preview, *confirmations).statusCode()).isEqualTo(303)
    }

    /** Sends the form of the [page] as it is. */
    private fun close(
        page: HttpResponse<String>,
        by: TestClient = client,
        id: PruefungsblockId = KLAUSUR_ID,
    ): HttpResponse<String> = by.post(url(id), "version" to version(page), token(page))

    /** Sends the form that deletes all Bewertungen of the Klausur (user story U32). */
    private fun delete(
        by: TestClient,
        version: String,
    ): HttpResponse<String> = by.post(deleteUrl(), by.csrf("/"), "version" to version)

    /** The Klausur has 2 Bewertungen and was closed a moment ago. */
    private fun assertShownAsClosed(benutzer: TestClient) {
        val page = benutzer.get(KLAUSUR_URL).body()
        assertThat(page)
            .contains(NOTICE, zustandMark("abgeschlossen"), HINT_AFTER)
            .doesNotContain("/hochladen", "/bewertungen-loeschen", "/abschliessen")
        // The Pruefungsamt also gets a link to correct each of them, see BewertungAendernTest.
        assertThat(tableRows(page).map { it.split("|").take(4).joinToString("|") })
            .containsExactly(HEADERS, "Lefèvre|René|100002|2,0", "Müller|Anna|100001|1,3")
        // The page says it only once.
        assertThat(benutzer.get(KLAUSUR_URL).body()).doesNotContain("role=\"status\"")
        val list = withoutLinkIds(benutzer.get(LISTE).body())
        assertThat(tableRows(list).drop(1)).containsExactly(
            "01.02.2027|08:00 Uhr|<a href=\"$KLAUSUR_URL\">Analysis, Mathematik 1</a>|" +
                "Thomas Fischer (tfischer)|" + zustandMark("abgeschlossen"),
            "01.02.2027|13:30 Uhr|<a href=\"/pruefungsblock/$PROJEKT_ID\">Projekt</a>|" +
                "Thomas Fischer (tfischer)|" + zustandMark("ohne Bewertungen"),
        )
    }

    /** The form of the [page] closes nothing any more. Returns the page with the new state. */
    private fun assertChanged(page: HttpResponse<String>): HttpResponse<String> {
        val before = data()
        val response = close(page)
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(TITLE, CHANGED).doesNotContain(CLOSED_MEANWHILE)
        assertThat(data()).isEqualTo(before)
        return response
    }

    /** The page says the [reason], and a request with the current version closes nothing. */
    private fun assertNotClosable(
        benutzer: TestClient,
        reason: String,
    ) {
        val before = data()
        val current = "version" to "${repository.find(KLAUSUR_ID)!!.letzteEventNummer}"
        val answers =
            listOf(benutzer.get(url()), benutzer.post(url(), benutzer.csrf("/"), current))
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(200)
            assertThat(it.body())
                .contains(TITLE, reason, "<dd>Analysis</dd>")
                .contains(backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
                .doesNotContain(
                    BUTTON,
                    "Abbrechen",
                    "name=\"version\"",
                    "<table",
                    "<p role=\"alert\">",
                )
        }
        assertThat(data()).isEqualTo(before)
    }

    /** Sends the form that changes the Klausur (user story U19) with its current version. */
    private fun change(
        by: TestClient,
        stammdaten: PruefungsblockStammdaten,
    ): HttpResponse<String> =
        by.post(
            "$KLAUSUR_URL/aendern",
            by.csrf("/"),
            "aktion" to "speichern",
            "version" to "${repository.find(KLAUSUR_ID)!!.letzteEventNummer}",
            "datum" to "${stammdaten.datum}",
            "beginn" to "${stammdaten.beginn}",
            "namen" to stammdaten.namen.joinToString("\r\n"),
            "art" to "benotet",
            "studiengang" to "AI-B",
            *stammdaten.pruefer.map { "pruefer" to it.value }.toTypedArray(),
        )

    private fun simultaneously(
        requests: List<() -> HttpResponse<String>>,
    ): List<HttpResponse<String>> =
        requests.map { CompletableFuture.supplyAsync(it) }.map { it.join() }

    /** The version that the form of the page sends. */
    private fun version(page: HttpResponse<String>): String =
        Regex("name=\"version\" value=\"([^\"]*)\"")
            .findAll(page.body())
            .toList()
            .single()
            .groupValues[1]

    /** The token of the page, as the browser sends it. */
    private fun token(page: HttpResponse<String>): Pair<String, String> {
        val match = checkNotNull(Regex("name=\"_csrf\" value=\"([^\"]+)\"").find(page.body()))
        return "_csrf" to match.groupValues[1]
    }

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

    private fun addresses(html: String): Set<String> =
        Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }.toSet()

    /** The page that an unknown address gives, without its token. */
    private fun unknownAddress(client: TestClient): String =
        withoutToken(client.get("/pruefungsblock/gibt-es-nicht"))

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    /** Everything that an Abschluss could change. */
    private fun data(): List<List<String>> =
        listOf(
            "pruefungsblock_events",
            "pruefungsblock",
            "pruefungsblock_pruefer",
            "pruefungsblock_studiengang",
            "bewertung",
        ).map { rows("SELECT t::text FROM $it t ORDER BY 1") }

    /** The values are separated by "|". */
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
