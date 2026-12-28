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
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CompletableFuture

private const val TITLE = "<h1>Alle Bewertungen löschen</h1>"
private const val BUTTON = "<button>Endgültig löschen</button>"
private const val OUTDATED =
    "<p role=\"alert\">Es wurde nichts gelöscht, weil sich der Prüfungsblock seit der Anzeige " +
        "geändert hat. Das kann auch ein doppelter Klick auf die Schaltfläche gewesen sein. " +
        "Unten steht der aktuelle Stand.</p>"
private const val NO_BEWERTUNGEN = "<strong>Dieser Prüfungsblock hat keine Bewertungen.</strong>"
private const val ABGESCHLOSSEN =
    "<strong>Dieser Prüfungsblock ist abgeschlossen. Seine Bewertungen lassen sich nicht mehr " +
        "auf einmal löschen.</strong>"
private const val DIFFERS = "weil sich seit der Vorschau etwas geändert hat"
private const val PAGE_HEADERS = "Nachname|Vorname|Matrikelnummer|Bewertung"
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val KLAUSUR_ID = pruefungsblockId(1)
private val PROJEKT_ID = pruefungsblockId(2)
private const val KLAUSUR_URL = "/pruefungsblock/00000000-0000-0000-0000-000000000001"
private const val LINK =
    "<a href=\"$KLAUSUR_URL/bewertungen-loeschen\">Alle Bewertungen löschen</a>"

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

/** What the events of [BewertungenLoeschenTest.enterThree] leave. */
private val DELETIONS =
    listOf(
        BewertungGeloescht(matrikelnummer("100005"), Bewertung.KRANK),
        BewertungGeloescht(matrikelnummer("100001"), Bewertung.NOTE_1_3),
        BewertungGeloescht(matrikelnummer("100002"), Bewertung.NOTE_2_0),
    )

/** Deleting all Bewertungen of a Pruefungsblock (user story U32), with the complete server. */
class BewertungenLoeschenTest {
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
    fun `the page names the Pruefungsblock and the number, but no Bewertung`() {
        enterThree()
        val before = data()

        val response = client.get(url())

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body())
            .contains(TITLE)
            .contains("<dd>Analysis</dd>", "<dd>Mathematik 1</dd>")
            .contains("<dd>01.02.2027</dd>", "<dd>08:00 Uhr</dd>", "<dd>benotet</dd>")
            .contains(
                "<strong>3 Bewertungen werden gelöscht.</strong>",
                "Danach ist der Prüfungsblock wieder ohne Bewertungen, und das Prüfungsamt kann " +
                    "alle seine Angaben ändern.",
                "Das Löschen lässt sich nicht rückgängig machen. Neue Bewertungen brauchen einen " +
                    "neuen Upload. Die gelöschten bleiben protokolliert.",
                "<form method=\"post\" action=\"${url()}\">",
                BUTTON,
                "<a href=\"$KLAUSUR_URL\">Abbrechen</a>",
                backLink(KLAUSUR_URL, "Analysis, Mathematik 1"),
            ).doesNotContain("<p role=\"alert\">", NO_BEWERTUNGEN, ABGESCHLOSSEN, "<table")
            .doesNotContain("Müller", "Lefèvre", "Groß", "100001", "100002", "100005")
            .doesNotContain("1,3", "2,0", "krank")
        assertThat(version(response)).isEqualTo("6")
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `a single Bewertung is named as one`() {
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))

        val page = client.get(url())

        assertThat(page.body()).contains("<strong>1 Bewertung wird gelöscht.</strong>")
        assertThat(delete(page).statusCode()).isEqualTo(303)
        assertThat(client.get(KLAUSUR_URL).body())
            .contains("<p role=\"status\">1 Bewertung wurde gelöscht.</p>")
    }

    @Test
    fun `the page of the Pruefungsblock leads there as long as there is something to delete`() {
        val pruefungsamt = loggedIn("uhoffmann")
        val both = listOf(client, pruefungsamt)
        both.forEach { assertNoLink(it, "ohne Bewertungen") }

        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3))
        both.forEach { assertThat(it.get(KLAUSUR_URL).body()).contains(LINK) }

        write(KLAUSUR_ID, PruefungsblockAbgeschlossen(1))
        both.forEach { assertNoLink(it, "abgeschlossen") }
    }

    // ---------- Deleting ----------

    @ParameterizedTest
    @CsvSource("tfischer, pruefer", "uhoffmann, pruefungsamt")
    fun `deletes all Bewertungen with one complete event each`(
        kennung: String,
        rolle: String,
    ) {
        val benutzer = loggedIn(kennung)
        enterThree()
        write(PROJEKT_ID, entered("100001", Bewertung.NOTE_5_0))

        val response = delete(benutzer.get(url()), by = benutzer)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(KLAUSUR_URL)
        assertThat(events(KLAUSUR_ID).drop(6)).isEqualTo(DELETIONS)
        val who = "1|t|$kennung|$rolle|Alle Bewertungen gelöscht"
        assertThat(
            rows(
                "SELECT nummer, typ, daten_version, zeitpunkt = '2026-12-23T08:00Z', kennung, " +
                    "rolle, " +
                    "begruendung FROM pruefungsblock_events " +
                    "WHERE pruefungsblock_id = '$KLAUSUR_ID' AND nummer > 6 ORDER BY id",
            ),
        ).containsExactly(
            "7|BewertungGeloescht|$who",
            "8|BewertungGeloescht|$who",
            "9|BewertungGeloescht|$who",
        )
        // One Aenderungsvorgang of its own.
        val deleting = "FROM pruefungsblock_events WHERE begruendung = 'Alle Bewertungen gelöscht'"
        assertThat(rows("SELECT count(DISTINCT vorgang_id), count(*) $deleting"))
            .containsExactly("1|3")
        val aenderungsvorgang = "(SELECT DISTINCT vorgang_id $deleting)"
        assertThat(
            rows(
                "SELECT count(*) FROM pruefungsblock_events WHERE vorgang_id = $aenderungsvorgang",
            ),
        ).containsExactly("3")
        // The derived tables. The other Pruefungsblock keeps its Bewertung.
        assertThat(bewertungen(KLAUSUR_ID))
            .containsExactly("100001|1,3|t|8", "100002|2,0|t|9", "100005|krank|t|7")
        assertThat(bewertungen(PROJEKT_ID)).containsExactly("100001|5,0|f|2")
        assertThat(rows("SELECT id, letzte_event_nummer FROM pruefungsblock ORDER BY id"))
            .containsExactly("$KLAUSUR_ID|9", "$PROJEKT_ID|2")
        // The page says it once and shows no Bewertung any more. The list has the same Zustand.
        val page = benutzer.get(KLAUSUR_URL).body()
        assertThat(page)
            .contains("<p role=\"status\">3 Bewertungen wurden gelöscht.</p>")
            .contains(zustandMark("ohne Bewertungen"))
            .doesNotContain("<table", "100001", "Müller")
        assertThat(benutzer.get(KLAUSUR_URL).body()).doesNotContain("role=\"status\"")
        val list = withoutLinkIds(benutzer.get("/pruefungsbloecke").body())
        assertThat(tableRows(list).drop(1)).containsExactly(
            "01.02.2027|08:00 Uhr|<a href=\"$KLAUSUR_URL\">Analysis, Mathematik 1</a>|" +
                "Thomas Fischer (tfischer)|" + zustandMark("ohne Bewertungen"),
            "01.02.2027|13:30 Uhr|<a href=\"/pruefungsblock/$PROJEKT_ID\">Projekt</a>|" +
                "Thomas Fischer (tfischer)|" + zustandMark("Bewertungen eingetragen"),
        )
    }

    @Test
    fun `the recalculation from the events gives the same state`() {
        enterThree()
        write(PROJEKT_ID, entered("100001", Bewertung.NOTE_5_0))
        assertThat(delete(client.get(url())).statusCode()).isEqualTo(303)
        val saved = data()

        database.recalculateDerivedTables()

        assertThat(data()).isEqualTo(saved)
        assertThat(repository.find(KLAUSUR_ID)!!.bewertungen).isEmpty()
        assertThat(bewertungen(KLAUSUR_ID)).hasSize(3).allMatch { "|t|" in it }
    }

    // ---------- Something changes after the page was shown (ADR 7) ----------

    @Test
    fun `after another upload nothing is deleted, and the page shows the new state`() {
        upload(bewertungen(MUELLER, LEFEVRE))
        val first = client.get(url())
        assertThat(first.body()).contains("2 Bewertungen werden gelöscht.")

        // As many Bewertungen as before, but others. Only the version tells the difference.
        upload(bewertungen(MUELLER, GROSS), WEGFALL_BESTAETIGT)
        val sameNumber = assertOutdated(first)
        assertThat(sameNumber.body()).contains("2 Bewertungen werden gelöscht.", BUTTON)

        upload(bewertungen(MUELLER, LEFEVRE, GROSS))
        val otherNumber = assertOutdated(sameNumber)
        assertThat(otherNumber.body()).contains("3 Bewertungen werden gelöscht.", BUTTON)

        // Confirming the state that is shown now deletes it.
        assertThat(delete(otherNumber).statusCode()).isEqualTo(303)
        assertThat(repository.find(KLAUSUR_ID)!!.bewertungen).isEmpty()
    }

    @Test
    fun `any change of the Pruefungsblock prevents the deletion, also one of its Pruefer`() {
        enterThree()
        val page = client.get(url())
        val changed = KLAUSUR.copy(pruefer = KLAUSUR.pruefer + kennung("sfischer"))
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, changed))

        val outdated = assertOutdated(page)

        assertThat(outdated.body()).contains("3 Bewertungen werden gelöscht.", BUTTON)
        assertThat(version(outdated)).isEqualTo("7")
        assertThat(delete(outdated).statusCode()).isEqualTo(303)
    }

    @Test
    fun `the same form twice deletes once`() {
        enterThree()
        val page = client.get(url())
        assertThat(delete(page).statusCode()).isEqualTo(303)

        val again = assertOutdated(page)

        assertThat(again.body()).contains(NO_BEWERTUNGEN).doesNotContain(BUTTON)
        assertThat(events(KLAUSUR_ID)).hasSize(9)
    }

    @Test
    fun `after the Abschluss nothing is deleted, and the page says why`() {
        enterThree()
        val page = client.get(url())
        write(KLAUSUR_ID, PruefungsblockAbgeschlossen(3))

        assertThat(assertOutdated(page).body()).contains(ABGESCHLOSSEN).doesNotContain(BUTTON)
    }

    @Test
    fun `a Pruefer who has lost the assignment sees nothing any more and deletes nothing`() {
        enterThree()
        val page = client.get(url())
        val without = KLAUSUR.copy(pruefer = setOf(kennung("sfischer")))
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, without))
        val before = data()

        val response = delete(page)

        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(withoutToken(response)).isEqualTo(unknownAddress(client))
        assertThat(response.body()).doesNotContain("Analysis", "Bewertung", "Müller", "100001")
        assertThat(data()).isEqualTo(before)
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource("pruefer, 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle while the page is open prevents the deletion`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        enterThree()
        val pruefungsamt = loggedIn("uhoffmann")
        val page = pruefungsamt.get(url())
        val before = data()
        execute(
            database.asMigration(),
            "UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'",
        )

        val response = pruefungsamt.post(url(), "version" to version(page), token(page))

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `deleting needs the current version`() {
        enterThree()
        val before = data()

        listOf(null, "", "abc", "0", "-6", "06", "5", "7", "4294967302", "9".repeat(30)).forEach {
            val fields = listOfNotNull(it?.let { "version" to it }, client.csrf("/"))
            val response = client.post(url(), *fields.toTypedArray())

            assertThat(response.statusCode()).describedAs(it).isEqualTo(200)
            assertThat(response.body()).describedAs(it).contains(OUTDATED, BUTTON)
            assertThat(version(response)).isEqualTo("6")
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `of eight deletions at the same time exactly one deletes`() {
        enterThree()
        val clients = List(8) { loggedIn("tfischer") }
        val pages = clients.map { it.get(url()) }

        val responses =
            clients
                .zip(pages)
                .map { (client, page) ->
                    CompletableFuture.supplyAsync { delete(page, by = client) }
                }.map { it.join() }

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        assertThat(responses.filter { it.statusCode() == 200 })
            .allSatisfy { assertThat(it.body()).contains(OUTDATED, NO_BEWERTUNGEN) }
        assertThat(events(KLAUSUR_ID).drop(6)).isEqualTo(DELETIONS)
    }

    @Test
    fun `a preview from before the deletion is not saved but shown again`() {
        upload(bewertungen(MUELLER, LEFEVRE))
        val preview = client.uploadBewertungen(KLAUSUR_ID, bewertungen(MUELLER, GROSS))
        assertThat(preview.body()).contains("1 neu, 0 geändert, 1 unverändert.")
        assertThat(delete(client.get(url())).statusCode()).isEqualTo(303)
        val before = data()

        val again = client.saveBewertungen(KLAUSUR_ID, preview, WEGFALL_BESTAETIGT)

        assertThat(again.statusCode()).isEqualTo(200)
        assertThat(again.body()).contains(
            DIFFERS,
            "2 neu, 0 geändert, 0 unverändert. Wegfallende Bewertungen: 0.",
        )
        assertThat(data()).isEqualTo(before)
        assertThat(client.saveBewertungen(KLAUSUR_ID, again).statusCode()).isEqualTo(303)
        assertThat(repository.find(KLAUSUR_ID)!!.bewertungen.keys)
            .containsExactlyInAnyOrder(matrikelnummer("100001"), matrikelnummer("100005"))
    }

    // ---------- Nothing to delete ----------

    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "uhoffmann"])
    fun `without Bewertungen or after the Abschluss there is no button, and nothing is deleted`(
        kennung: String,
    ) {
        val benutzer = loggedIn(kennung)
        assertNotDeletable(benutzer, NO_BEWERTUNGEN)

        // After the last one has been deleted.
        val entered = entered("100001", Bewertung.NOTE_1_3)
        write(
            KLAUSUR_ID,
            entered,
            BewertungGeloescht(entered.matrikelnummer, entered.bewertung),
        )
        assertNotDeletable(benutzer, NO_BEWERTUNGEN)

        write(KLAUSUR_ID, entered, PruefungsblockAbgeschlossen(1))
        assertNotDeletable(benutzer, ABGESCHLOSSEN)
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "sfischer"])
    fun `whoever must not delete gets the answer of an unknown address`(kennung: String) {
        enterThree()
        val other = loggedIn(kennung)
        val before = data()

        val answers =
            listOf(
                other.get(url()),
                other.post(url(), other.csrf("/"), "version" to "6"),
                other.post(url(), other.csrf("/"), "version" to "5"),
                other.post(url(), other.csrf("/")),
            )

        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(unknownAddress(other))
        }
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `an invalid ID, an unknown ID and a removed Pruefungsblock are unknown addresses`() {
        write(PROJEKT_ID, PruefungsblockEntfernt(PROJEKT))
        enterThree()
        val pruefungsamt = loggedIn("uhoffmann")
        val before = data()

        listOf("$PROJEKT_ID", "${pruefungsblockId(99)}", "1", "$KLAUSUR_ID%20").forEach {
            val url = "/pruefungsblock/$it/bewertungen-loeschen"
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
    fun `deleting needs a CSRF token and a login`() {
        enterThree()
        val before = data()
        val version = "version" to "6"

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
        write(KLAUSUR_ID, PruefungsblockStammdatenGeaendert(KLAUSUR, changed))
        write(KLAUSUR_ID, entered("100001", Bewertung.NOTE_1_3), entered("100005", Bewertung.KRANK))

        val page = client.get(url())
        val outdated = client.post(url(), client.csrf("/"), "version" to "1")
        val deleted = delete(page)
        val empty = client.get(url())

        assertThat(deleted.statusCode()).isEqualTo(303)
        assertThat(deleted.location).isEqualTo(KLAUSUR_URL)
        listOf(page, outdated, empty).forEach {
            assertThat(it.body())
                .contains("<dd>Geheim&lt;script&gt;x&lt;/script&gt;</dd>")
                .doesNotContain("<script>x")
            assertThat(addresses(it.body())).allSatisfy { address ->
                assertThat(address).matches(
                    "$FRAME_ADDRESS|$KLAUSUR_URL(/bewertungen-loeschen)?",
                )
            }
        }
        assertThat(output.all).doesNotContain("Geheim", "script", "100001", "100005", "krank")
    }

    // ---------- What the story is for ----------

    @Test
    fun `an upload is taken back, the Stammdaten are corrected and the file is uploaded again`() {
        val pruefungsamt = loggedIn("uhoffmann")
        val file = bewertungen(MUELLER, LEFEVRE)
        val datum = LocalDate.of(2027, 2, 8)
        val corrected = KLAUSUR.copy(datum = datum, namen = listOf("Analysis 1"))
        upload(file)
        assertThat(change(pruefungsamt, corrected).body()).contains("<a href=\"#gesperrt\">")
        assertThat(repository.find(KLAUSUR_ID)!!.stammdaten).isEqualTo(KLAUSUR)

        assertThat(delete(client.get(url())).statusCode()).isEqualTo(303)

        // Now everything can change, but the Pruefungsblock stays.
        assertThat(change(pruefungsamt, corrected).statusCode()).isEqualTo(303)
        assertThat(repository.find(KLAUSUR_ID)!!.stammdaten).isEqualTo(corrected)
        val before = data()
        assertThat(pruefungsamt.get("$KLAUSUR_URL/entfernen").body())
            .contains("weil für ihn schon Bewertungen eingetragen wurden.")
            .doesNotContain("Endgültig entfernen")
        val current = "version" to "${repository.find(KLAUSUR_ID)!!.letzteEventNummer}"
        pruefungsamt.post("$KLAUSUR_URL/entfernen", pruefungsamt.csrf("/"), current)
        assertThat(data()).isEqualTo(before)

        val again = upload(file)

        assertThat(client.get(again.location!!).body())
            .contains("2 neu, 0 geändert, 0 unverändert, 0 gelöscht.", "<h1>Analysis 1</h1>")
        assertThat(tableRows(client.get(KLAUSUR_URL).body())).containsExactly(
            PAGE_HEADERS,
            "Lefèvre|René|100002|2,0",
            "Müller|Anna|100001|1,3",
        )
        // Locked again.
        assertThat(change(pruefungsamt, KLAUSUR).body()).contains("<a href=\"#gesperrt\">")
        assertThat(repository.find(KLAUSUR_ID)!!.stammdaten).isEqualTo(corrected)
        assertThat(events(KLAUSUR_ID).map { "$it" }).containsExactly(
            "PruefungsblockAngelegt",
            "BewertungEingetragen",
            "BewertungEingetragen",
            "BewertungGeloescht",
            "BewertungGeloescht",
            "PruefungsblockStammdatenGeaendert",
            "BewertungEingetragen",
            "BewertungEingetragen",
        )
    }

    // ---------- Helpers ----------

    private fun url() = "$KLAUSUR_URL/bewertungen-loeschen"

    /** Three valid Bewertungen for the Klausur, one of them changed. The version is 6 then. */
    private fun enterThree() =
        write(
            KLAUSUR_ID,
            entered("100005", Bewertung.KRANK),
            entered("100001", Bewertung.NOTE_1_3),
            entered("100002", Bewertung.NOTE_5_0),
            BewertungGeaendert(matrikelnummer("100002"), Bewertung.NOTE_5_0, Bewertung.FEHLT),
            BewertungGeaendert(matrikelnummer("100002"), Bewertung.FEHLT, Bewertung.NOTE_2_0),
        )

    /** The assigned Pruefer uploads and saves the file for the Klausur. */
    private fun upload(
        file: ByteArray,
        vararg confirmations: Pair<String, String>,
    ): HttpResponse<String> {
        val preview = client.uploadBewertungen(KLAUSUR_ID, file)
        return client.saveBewertungen(KLAUSUR_ID, preview, *confirmations).also {
            assertThat(it.statusCode()).isEqualTo(303)
        }
    }

    /** Sends the form of the [page] as it is. */
    private fun delete(
        page: HttpResponse<String>,
        by: TestClient = client,
    ): HttpResponse<String> = by.post(url(), "version" to version(page), token(page))

    /** The form of the [page] deletes nothing any more. Returns the page with the new state. */
    private fun assertOutdated(page: HttpResponse<String>): HttpResponse<String> {
        val before = data()
        val response = delete(page)
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(TITLE, OUTDATED)
        assertThat(data()).isEqualTo(before)
        return response
    }

    /** The page says the [reason], and a request with the current version deletes nothing. */
    private fun assertNotDeletable(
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
                    "gelöscht",
                    "<p role=\"alert\">",
                )
        }
        assertThat(data()).isEqualTo(before)
    }

    private fun assertNoLink(
        benutzer: TestClient,
        zustand: String,
    ) = assertThat(benutzer.get(KLAUSUR_URL).body())
        .contains(zustandMark(zustand))
        .doesNotContain("bewertungen-loeschen", "Alle Bewertungen löschen")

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
            "pruefer" to "tfischer",
            "studiengang" to "AI-B",
        )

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

    /** The derived table: Matrikelnummer, Bewertung, whether it is deleted, and its last event. */
    private fun bewertungen(id: PruefungsblockId): List<String> =
        rows(
            "SELECT matrikelnummer, bewertung, geloescht, letzte_event_nummer FROM bewertung " +
                "WHERE pruefungsblock_id = '$id' ORDER BY matrikelnummer",
        )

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

    /** Everything that deleting Bewertungen could change. */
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
