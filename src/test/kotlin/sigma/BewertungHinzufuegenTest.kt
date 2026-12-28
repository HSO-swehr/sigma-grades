package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.KorrekturServer.Companion.GROSS
import sigma.KorrekturServer.Companion.KLAUSUR
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.KorrekturServer.Companion.LEFEVRE
import sigma.KorrekturServer.Companion.MUELLER
import sigma.KorrekturServer.Companion.PROJEKT_ID
import sigma.KorrekturServer.Companion.WHY
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.http.HttpResponse
import java.util.concurrent.CompletableFuture

private const val ADD = "<h1>Bewertung hinzufügen</h1>"
private const val CONFIRM = "<h1>Bewertung prüfen</h1>"
private const val URL = "$KLAUSUR_URL/bewertung-hinzufuegen"
private const val NOTHING_SAVED = "<p>Bisher ist nichts gespeichert.</p>"
private const val CHECK_AGAIN =
    "<p role=\"alert\">Diese Bewertung wurde nicht gespeichert, weil sich der Prüfungsblock seit " +
        "der Anzeige geändert hat. Bitte prüfen und bestätigen Sie sie noch einmal.</p>"
private const val OUTDATED =
    "Diese Eingabe wurde nicht gespeichert, weil sich der Prüfungsblock seit der Anzeige " +
        "geändert hat."
private const val DOUBLE_CLICK =
    "Das kann auch ein doppelter Klick auf die Schaltfläche gewesen sein, dann ist Ihre " +
        "Bewertung schon hinzugefügt."
private const val NOT_ABGESCHLOSSEN =
    "<strong>Dieser Prüfungsblock ist nicht abgeschlossen. Einzelne Bewertungen lassen sich " +
        "erst nach dem Abschluss korrigieren. Vorher korrigiert sie ein neuer Upload.</strong>"
private const val NOT_SAVED = "<p role=\"alert\">Diese Eingabe wurde nicht gespeichert.</p>"

/** Maria Luisa Weber, a student without a Bewertung. */
private val WEBER = matrikelnummer("100004")

/** Adding a single Bewertung (user story U15), with the complete server. */
class BewertungHinzufuegenTest {
    private lateinit var pruefungsamt: TestClient

    @BeforeEach
    fun restore() {
        server.restore()
        pruefungsamt = server.loggedIn("uhoffmann")
    }

    // ---------- The way to it ----------

    @Test
    fun `only the Pruefungsamt gets the action, and only after the Abschluss`() {
        val action = "<a href=\"$URL\">Bewertung hinzufügen</a>"

        val page = pruefungsamt.get(KLAUSUR_URL).body()

        // It is the first one, but not a next step: after the Abschluss there is none.
        assertThat(page).contains(action)
        assertThat(page.indexOf(action)).isLessThan(page.indexOf(">Prüfungsblock ändern</a>"))
        assertThat(server.loggedIn("tfischer").get(KLAUSUR_URL).body())
            .doesNotContain("bewertung-hinzufuegen", "Bewertung hinzufügen")
        server.write(PruefungsblockAbschlussAufgehoben)
        assertThat(pruefungsamt.get(KLAUSUR_URL).body()).doesNotContain("bewertung-hinzufuegen")
    }

    @Test
    fun `before the Abschluss the page says why there is no form`() {
        val first = pruefungsamt.get(URL)
        val second = accepted()
        server.write(PruefungsblockAbschlussAufgehoben)

        val answers = listOf(refused { pruefungsamt.get(URL) }, refused { check(first, "100004") })

        assertThat(answers).allSatisfy {
            assertThat(it.body())
                .contains(ADD, NOT_ABGESCHLOSSEN, "<dd>Analysis</dd>")
                .doesNotContain("role=\"alert\">Diese")
            assertNoForm(it)
        }
        // Somebody has revoked the Abschluss while the second step was open.
        val refused = refused { confirm(second) }
        assertThat(refused.body()).contains(NOT_SAVED, NOT_ABGESCHLOSSEN)
        assertNoForm(refused)
        // Without any Bewertung it is the same.
        server.write(
            BewertungGeloescht(MUELLER.matrikelnummer, MUELLER.bewertung),
            BewertungGeloescht(LEFEVRE.matrikelnummer, LEFEVRE.bewertung),
            BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung),
        )
        assertThat(pruefungsamt.get(URL).body()).contains(NOT_ABGESCHLOSSEN)
        assertNoForm(pruefungsamt.get(URL))
    }

    // ---------- Both steps ----------

    @Test
    fun `the first step asks for three things`() {
        val page = server.withoutChange { pruefungsamt.get(URL) }

        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body())
            .contains(ADD, backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
            .contains("<dd>Analysis</dd>", "<dd>01.02.2027</dd>", "<dd>benotet</dd>")
            .contains("inputmode=\"numeric\" autocomplete=\"off\"")
            .contains("Höchstens 500 Zeichen.", "keine Namen und keine gesundheitlichen Gründe.")
            .contains("<button name=\"aktion\" value=\"pruefen\">Weiter</button>")
            .contains("<a href=\"$KLAUSUR_URL\">Abbrechen</a>")
            .doesNotContain("maxlength", "<p role=\"alert\">", NOTHING_SAVED)
        val form = TestForm(page)
        assertThat(form.action).isEqualTo(URL)
        assertThat(form.hidden).containsOnlyKeys("_csrf")
        assertThat(listOf(form.matrikelnummer, form.chosen, form.begruendung)).containsOnly("")
        assertThat(form.offered).hasSize(17).startsWith("", "1,0").endsWith("taeuschung")
    }

    @Test
    fun `the second step shows the name, and only its button saves`() {
        val projekt = server.bewertungen(PROJEKT_ID)
        assertThat(server.note("mlweber")).isNull()

        val page = accepted(" 100004 ", "2,3", " Klausur\r\n lag\tin Raum 2 ")

        assertThat(page.body())
            .contains(CONFIRM, NOTHING_SAVED, backLink(KLAUSUR_URL, "Analysis, Mathematik 1"))
            .contains("<dd>Analysis</dd>", "<dd>Maria Luisa Weber</dd>", "<dd>100004</dd>")
            .contains("<dd>2,3</dd>", "<dd>Klausur lag in Raum 2</dd>")
            .contains("Diese Person sieht die Bewertung sofort nach dem Hinzufügen.")
            .contains("<button name=\"aktion\" value=\"hinzufuegen\">Bewertung hinzufügen</button>")
            .contains("<button name=\"aktion\" value=\"korrigieren\">Eingaben ändern</button>")
            .contains("<a href=\"$KLAUSUR_URL\">Abbrechen</a>")
            .doesNotContain("<p role=\"alert\">")
        assertThat(TestForm(page).hidden).containsOnlyKeys(
            "_csrf",
            "version",
            "matrikelnummer",
            "bewertung",
            "begruendung",
        )
        assertThat(server.note("mlweber")).isNull()

        val response = confirm(page)

        assertAdded(response)
        assertThat(server.newEvents())
            .containsExactly(BewertungEingetragen(WEBER, Bewertung.NOTE_2_3))
        assertThat(server.korrekturen()).containsExactly(
            "6|BewertungEingetragen|1|t|uhoffmann|pruefungsamt|Klausur lag in Raum 2",
        )
        assertThat(server.vorgaenge()).isEqualTo("1|1")
        assertThat(server.bewertungen()).containsExactly(
            "100001|1,3|f|2",
            "100002|2,0|f|3",
            "100004|2,3|f|6",
            "100005|krank|f|4",
        )
        assertThat(server.bewertungen(PROJEKT_ID)).isEqualTo(projekt)
        assertThat(
            server.rows(
                "SELECT abgeschlossen, letzte_event_nummer FROM pruefungsblock ORDER BY id",
            ),
        ).containsExactly("t|6", "t|3")
        assertThat(server.note("mlweber")).isEqualTo("2,3")
        assertThat(server.note("amueller")).isEqualTo("1,3")
        // The recalculation from the events gives the same state.
        val data = server.data()
        server.database.recalculateDerivedTables()
        assertThat(server.data()).isEqualTo(data)
    }

    @Test
    fun `a Bewertung can be added again after its deletion`() {
        server.write(BewertungGeloescht(MUELLER.matrikelnummer, MUELLER.bewertung))
        assertThat(server.note("amueller")).isNull()

        assertAdded(confirm(accepted("100001", "1,3")))

        assertThat(server.newEvents().last()).isEqualTo(MUELLER)
        assertThat(server.bewertungen())
            .containsExactly("100001|1,3|f|7", "100002|2,0|f|3", "100005|krank|f|4")
        assertThat(server.note("amueller")).isEqualTo("1,3")
    }

    @Test
    fun `the Benutzer can go back to the first step and keeps the input`() {
        val second = TestForm(accepted("100004", "2,3", "Zeile 1\r\nZeile 2"))

        val first = refused { second.send(pruefungsamt, "aktion" to "korrigieren") }

        assertThat(first.body()).contains(ADD).doesNotContain("<p role=\"alert\">", "-fehler")
        val form = TestForm(first)
        assertThat(form.matrikelnummer).isEqualTo("100004")
        assertThat(form.chosen).isEqualTo("2,3")
        assertThat(form.begruendung).isEqualTo("Zeile 1 Zeile 2")
        // Any other button does the same.
        listOf(arrayOf("aktion" to "speichern"), emptyArray()).forEach {
            val other = refused { second.send(pruefungsamt, *it) }
            assertThat(TestForm(other).matrikelnummer).isEqualTo("100004")
        }
    }

    // ---------- Errors of the input ----------

    @Test
    fun `all errors of the input appear at once, and the input stays`() {
        val empty = refused { check("", "", " \t\r\n ") }
        assertThat(empty.body())
            .contains(ADD, "<p>Bitte korrigieren Sie diese Angaben:</p>")
            .contains("<a href=\"#matrikelnummer\">Matrikelnummer: Bitte geben Sie")
            .contains("<a href=\"#bewertung\">Bewertung: Bitte wählen Sie eine Bewertung.</a>")
            .contains("<a href=\"#begruendung\">Begründung: Bitte geben Sie eine Begründung ein.")
            .contains("aria-describedby=\"matrikelnummer-fehler\"")
            .contains("<p id=\"matrikelnummer-fehler\">", "<p id=\"bewertung-fehler\">")
            .contains("<p id=\"begruendung-fehler\">")

        val text = "Zeile 1\r\nZeile 2 <b>\u0000"
        val other = refused { check("888888", "bestanden", text) }
        assertThat(other.body())
            .contains("Matrikelnummer: Diese Matrikelnummer ist nicht bekannt.")
            .contains("Bewertung: Dieser Wert passt nicht zur Art der Bewertung.")
            .contains("Begründung: Der Text enthält unsichtbare Zeichen.")
        assertThat(TestForm(other).matrikelnummer).isEqualTo("888888")
        assertThat(TestForm(other).begruendung).isEqualTo(text)

        val long = refused { check("100004", "2,3", "x".repeat(501)) }
        assertThat(long.body())
            .contains("Begründung: Der Text hat mehr als 500 Zeichen.")
            .doesNotContain("matrikelnummer-fehler", "bewertung-fehler")
        assertThat(TestForm(long).chosen).isEqualTo("2,3")
        assertThat(TestForm(long).begruendung).isEqualTo("x".repeat(501))

        // The rules for a Matrikelnummer are those of a file (user story U8).
        listOf("0100004", "100 004", "-100004", "100004.0", "1".repeat(16), "Weber").forEach {
            assertThat(refused { check(it, "2,3") }.body()).contains(
                "Matrikelnummer: Bitte geben Sie eine Matrikelnummer ein. Sie besteht aus " +
                    "höchstens 15 Ziffern und beginnt nicht mit 0.",
            )
        }
        // Only what the form offers.
        listOf("2.3", "2,3 ", "NOTE_2_3").forEach {
            assertThat(refused { check("100004", it) }.body())
                .contains("Bewertung: Bitte wählen Sie eine Bewertung.")
        }
    }

    @Test
    fun `an existing Bewertung is not added again but leads to its page`() {
        val page = refused { check("100002", "2,3") }

        assertThat(page.body())
            .contains(ADD)
            .contains("Für diese Matrikelnummer gibt es schon eine Bewertung: 2,0.")
            .contains(
                "<a href=\"$KLAUSUR_URL/bewertung/3/aendern\">Vorhandene Bewertung ändern</a>",
            ).doesNotContain(OUTDATED, DOUBLE_CLICK)
        assertThat(TestForm(page).matrikelnummer).isEqualTo("100002")
        assertThat(TestForm(page).chosen).isEqualTo("2,3")
    }

    @Test
    fun `the second step is checked again, because a request can contain anything`() {
        val form = TestForm(accepted())
        val add = "aktion" to "hinzufuegen"
        mapOf(
            ("matrikelnummer" to "") to "Matrikelnummer: Bitte geben Sie",
            ("matrikelnummer" to "888888") to "Diese Matrikelnummer ist nicht bekannt.",
            ("matrikelnummer" to "100002") to "gibt es schon eine Bewertung: 2,0.",
            ("bewertung" to "") to "Bewertung: Bitte wählen Sie eine Bewertung.",
            ("bewertung" to "6,0") to "Bewertung: Bitte wählen Sie eine Bewertung.",
            ("bewertung" to "bestanden") to "Dieser Wert passt nicht zur Art der Bewertung.",
            ("begruendung" to " \t ") to "Begründung: Bitte geben Sie eine Begründung ein.",
            ("begruendung" to "x\u0000") to "Der Text enthält unsichtbare Zeichen.",
            ("begruendung" to "x".repeat(501)) to "Der Text hat mehr als 500 Zeichen.",
        ).forEach { (field, error) ->
            val answer = refused { form.send(pruefungsamt, add, field) }
            assertThat(answer.body()).contains(ADD, error).doesNotContain(OUTDATED)
        }
        // Without a valid version nobody knows what the Benutzer has seen.
        listOf("", "0", "-5", "05", "abc", "4", "6", "9".repeat(30)).forEach {
            val answer = refused { form.send(pruefungsamt, add, "version" to it) }
            assertThat(answer.body()).contains(CONFIRM, CHECK_AGAIN)
        }
    }

    // ---------- Somebody else is faster (ADR 7) ----------

    @Test
    fun `after any other change the second step appears again with the input`() {
        val stammdaten = KLAUSUR.copy(pruefer = emptySet())
        listOf(
            BewertungGeaendert(MUELLER.matrikelnummer, MUELLER.bewertung, Bewertung.NOTE_5_0),
            BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung),
            BewertungEingetragen(matrikelnummer("100003"), Bewertung.FEHLT),
            PruefungsblockStammdatenGeaendert(KLAUSUR, stammdaten),
        ).forEach {
            server.restore()
            val page = accepted("100004", "2,3", "Raum 2")
            server.write(it)

            val again = refused { confirm(page) }

            assertThat(again.body())
                .contains(CONFIRM, CHECK_AGAIN, NOTHING_SAVED, "<dd>Maria Luisa Weber</dd>")
                .contains("<dd>100004</dd>", "<dd>2,3</dd>", "<dd>Raum 2</dd>")
            assertThat(TestForm(again).hidden["version"]).isEqualTo("6")
            assertAdded(confirm(again))
            assertThat(server.valid()).contains("100004 2,3")
        }
    }

    @Test
    fun `whoever adds the same Bewertung later gets the form with the reason`() {
        val page = accepted("100004", "2,3")
        val other = server.loggedIn("mklein")
        assertAdded(confirm(accepted("100004", "1,7", by = other), other), other)

        val refused = refused { confirm(page) }

        assertThat(refused.body())
            .contains(ADD, OUTDATED, DOUBLE_CLICK, "gibt es schon eine Bewertung: 1,7.")
            .contains("<a href=\"$KLAUSUR_URL/bewertung/6/aendern\">")
        val form = TestForm(refused)
        assertThat(form.matrikelnummer).isEqualTo("100004")
        assertThat(form.chosen).isEqualTo("2,3")
        assertThat(form.begruendung).isEqualTo(WHY)
    }

    @Test
    fun `a double click saves once and does not deny it`() {
        val page = accepted()
        assertThat(confirm(page).statusCode()).isEqualTo(303)

        val again = refused { confirm(page) }

        assertThat(again.body()).contains(OUTDATED, DOUBLE_CLICK)
        assertThat(server.newEvents()).hasSize(1)
    }

    @Test
    fun `of eight identical additions at the same time exactly one is saved`() {
        val clients = List(8) { server.loggedIn("uhoffmann") }
        val pages = clients.map { accepted(by = it) }

        val responses = simultaneously(pages.indices.map { i -> { confirm(pages[i], clients[i]) } })

        assertThat(responses.map { it.statusCode() })
            .containsExactlyInAnyOrder(303, 200, 200, 200, 200, 200, 200, 200)
        assertThat(responses.filter { it.statusCode() == 200 })
            .allSatisfy { assertThat(it.body()).contains(OUTDATED, DOUBLE_CLICK) }
        assertThat(server.newEvents())
            .containsExactly(BewertungEingetragen(WEBER, Bewertung.NOTE_2_3))
    }

    @Test
    fun `of different additions at the same time all are saved in the end`() {
        val students = listOf("100003", "100004", "100006", "100007")
        val clients = students.map { server.loggedIn("uhoffmann") }
        val pages = students.zip(clients).map { (it, client) -> accepted(it, by = client) }

        val responses = simultaneously(pages.indices.map { i -> { confirm(pages[i], clients[i]) } })

        // Adding compares the version of the Pruefungsblock, so the others confirm again.
        assertThat(responses.map { it.statusCode() }).containsExactlyInAnyOrder(303, 200, 200, 200)
        assertThat(server.newEvents()).hasSize(1)
        responses
            .zip(clients)
            .filter { (it, _) ->
                it.statusCode() == 200
            }.forEach { (it, client) ->
                assertThat(it.body()).contains(CONFIRM, CHECK_AGAIN)
                // By now another one was added.
                val answer = confirm(it, client)
                if (answer.statusCode() == 200) assertAdded(confirm(answer, client), client)
            }
        assertThat(
            server
                .klausur()
                .bewertungen.keys
                .map { it.value },
        ).containsAll(students)
        assertThat(server.newEvents()).hasSize(4)
    }

    // ---------- Students (requirements, section 6.2) ----------

    @Test
    fun `a student who has left the university gets the Bewertung and sees it`() {
        server.sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'mlweber'")

        val page = accepted()
        assertThat(page.body()).contains("<dd>Maria Luisa Weber</dd>")
        assertAdded(confirm(page))

        assertThat(server.note("mlweber")).isEqualTo("2,3")
    }

    @Test
    fun `a new name of the same person does not stop the confirmation`() {
        val page = accepted()
        server.sql("UPDATE benutzer SET nachname = 'Weber-Klein' WHERE kennung = 'mlweber'")

        assertAdded(confirm(page))
    }

    @Test
    fun `a student who is gone before the confirmation gets no Bewertung`() {
        val page = accepted()
        server.sql("DELETE FROM benutzer WHERE kennung = 'mlweber'")

        assertThat(refused { confirm(page) }.body())
            .contains(ADD, "Diese Matrikelnummer ist nicht bekannt.")
    }

    // ---------- Permissions and protection ----------

    @ParameterizedTest
    @ValueSource(strings = ["mlweber", "amueller", "tfischer", "sfischer"])
    fun `everybody but the Pruefungsamt gets the answer of an unknown address`(kennung: String) {
        val other = server.loggedIn(kennung)

        server.withoutChange {
            assertUnknownAddress(other.get(URL), other)
            listOf("pruefen", "hinzufuegen", "korrigieren").forEach {
                assertUnknownAddress(post(other, URL, it), other)
            }
        }
        // Also before the Abschluss, when the Pruefungsamt sees an explanation.
        server.write(PruefungsblockAbschlussAufgehoben)
        assertUnknownAddress(other.get(URL), other)
    }

    @Test
    fun `an invalid and an unknown ID and a removed Pruefungsblock do not exist`() {
        val removed = pruefungsblockId(3)
        server.write(PruefungsblockAngelegt(KLAUSUR), PruefungsblockEntfernt(KLAUSUR), id = removed)

        server.withoutChange {
            listOf("$removed", "${pruefungsblockId(99)}", "1").forEach { id ->
                val url = "/pruefungsblock/$id/bewertung-hinzufuegen"
                assertUnknownAddress(pruefungsamt.get(url), pruefungsamt)
                listOf("pruefen", "hinzufuegen", "korrigieren").forEach {
                    assertUnknownAddress(post(pruefungsamt, url, it), pruefungsamt)
                }
            }
        }
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource("pruefer, 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle while the second step is open prevents the Korrektur`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        val page = accepted()
        server.sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val response = server.withoutChange { confirm(page) }

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
    }

    @Test
    fun `adding needs a CSRF token and a login`() {
        val fields = TestForm(accepted()).hidden - "_csrf" + ("aktion" to "hinzufuegen")

        fun send(
            by: TestClient,
            vararg more: Pair<String, String>,
        ) = by.post(URL, *fields.toList().toTypedArray(), *more)
        server.withoutChange {
            listOf(send(pruefungsamt), send(pruefungsamt, "_csrf" to "invented"))
                .forEach { assertThat(it.statusCode()).isEqualTo(403) }
            listOf(server.client().get(URL), send(server.client())).forEach {
                assertThat(it.statusCode()).isIn(302, 303)
                assertThat(it.location).startsWith("/login")
            }
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and no address and no log contains anything about a person`(
        output: CapturedOutput,
    ) {
        val html = "Geheim\"><script>x</script>"
        server.sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'mlweber'")

        val refused = check(html, html, html)
        val invisible = check("100004", "taeuschung", "$html\u0000")
        val second = check("100004", "taeuschung", html)
        val back = TestForm(second).send(pruefungsamt, "aktion" to "korrigieren")
        val added = confirm(second)
        val twice = confirm(second)

        assertThat(added.statusCode()).isEqualTo(303)
        assertThat(added.location).isEqualTo(KLAUSUR_URL)
        val pages = listOf(refused, invisible, second, back, twice, pruefungsamt.get(KLAUSUR_URL))
        assertThat(pages).allSatisfy { page ->
            assertThat(page.statusCode()).isEqualTo(200)
            assertThat(page.body())
                .contains("&lt;script&gt;x&lt;/script&gt;")
                .doesNotContain("<script>x")
            val addresses =
                Regex("(?:href|action|src)=\"([^\"]*)\"")
                    .findAll(page.body())
                    .map { it.groupValues[1] }
                    .toSet()
            assertThat(addresses).allSatisfy {
                assertThat(it).matches(
                    "$FRAME_ADDRESS|#(matrikelnummer|bewertung|begruendung)|/pruefungsbloecke.*|" +
                        "$KLAUSUR_URL(/aendern|/entfernen|/bewertung-hinzufuegen|" +
                        "/abschluss-aufheben)?|" +
                        "$KLAUSUR_URL/bewertung/[0-9]+/aendern",
                )
            }
        }
        assertThat(server.korrekturen().single()).endsWith("|$html")
        assertThat(output.all).doesNotContain("Geheim", "script", "100004", "taeuschung")
    }

    // ---------- Helpers ----------

    /** Opens the first step and sends it. */
    private fun check(
        matrikelnummer: String,
        bewertung: String,
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> = check(by.get(URL), matrikelnummer, bewertung, begruendung, by)

    /** Sends the first step on the [page], which [by] has opened. */
    private fun check(
        page: HttpResponse<String>,
        matrikelnummer: String,
        bewertung: String = "2,3",
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> =
        TestForm(page).send(
            by,
            "matrikelnummer" to matrikelnummer,
            "bewertung" to bewertung,
            "begruendung" to begruendung,
            "aktion" to "pruefen",
        )

    /** The second step for a valid input. */
    private fun accepted(
        matrikelnummer: String = "100004",
        bewertung: String = "2,3",
        begruendung: String = WHY,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> {
        val page = server.withoutChange { check(matrikelnummer, bewertung, begruendung, by) }
        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body()).contains(CONFIRM)
        return page
    }

    /** Uses the button that saves on the second step, which [by] has opened. */
    private fun confirm(
        page: HttpResponse<String>,
        by: TestClient = pruefungsamt,
    ): HttpResponse<String> = TestForm(page).send(by, "aktion" to "hinzufuegen")

    /** A complete request, without a page. */
    private fun post(
        by: TestClient,
        url: String,
        aktion: String,
    ): HttpResponse<String> =
        by.post(
            url,
            by.csrf("/"),
            "aktion" to aktion,
            "version" to "5",
            "matrikelnummer" to "100004",
            "bewertung" to "2,3",
            "begruendung" to WHY,
        )

    /** The page after a [request] that changes nothing. */
    private fun refused(request: () -> HttpResponse<String>): HttpResponse<String> {
        val response = server.withoutChange(request)
        assertThat(response.statusCode()).isEqualTo(200)
        return response
    }

    /** Leads to the Pruefungsblock, which says once what has happened. */
    private fun assertAdded(
        response: HttpResponse<String>,
        by: TestClient = pruefungsamt,
    ) {
        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(KLAUSUR_URL)
        assertThat(by.get(KLAUSUR_URL).body())
            .contains("<p role=\"status\">Die Bewertung wurde hinzugefügt.</p>")
        assertThat(by.get(KLAUSUR_URL).body()).doesNotContain("role=\"status\"")
    }

    private fun simultaneously(
        requests: List<() -> HttpResponse<String>>,
    ): List<HttpResponse<String>> =
        requests.map { CompletableFuture.supplyAsync(it) }.map { it.join() }

    private companion object {
        val server = KorrekturServer()

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
