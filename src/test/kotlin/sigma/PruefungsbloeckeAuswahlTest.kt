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
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockId
import sigma.main.studiengaenge
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate

private const val LISTE = "/pruefungsbloecke"
private const val PAGE = "/pruefungsblock/"
private const val CURRENT = "Wintersemester 2026/27"
private val BY_HAND = Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
private val ALGEBRA = arrayOf("semester" to "alle", "suche" to "algebra")

/**
 * How the Pruefungsamt selects, filters and searches the list (user story U14), tested with the
 * complete server and without JavaScript. The current Semester is the Wintersemester 2026/27.
 */
class PruefungsbloeckeAuswahlTest {
    private lateinit var pruefungsamt: TestClient
    private var created = 0

    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        pruefungsamt = loggedIn("uhoffmann")
    }

    // ---------- Semester, filters and search ----------

    @Test
    fun `offers all Semesters, all Studiengaenge, the search and the missing Pruefer`() {
        val html = pruefungsamt.get(LISTE).body()

        assertThat(options(html, "semester")).containsExactly(
            "<option value=\"2026-SS\">Sommersemester 2026</option>",
            "<option value=\"2026-WS\" selected>$CURRENT (aktuelles Semester)</option>",
            "<option value=\"2027-SS\">Sommersemester 2027</option>",
            "<option value=\"alle\">Alle Semester</option>",
        )
        // Studiengaenge are searched, no list of all of them is shown.
        assertThat(html)
            .contains("<input id=\"studiengang-alle\" type=\"radio\"")
            .doesNotContain("<select id=\"studiengang\"", "Angewandte Informatik (AI-B)")
        assertThat(fields(html)).isEqualTo("2026-WS|||")
        assertThat(html).contains(
            "<form id=\"auswahl\" method=\"post\" action=\"$LISTE\" autocomplete=\"off\"",
            "<label for=\"suche\">Suche in den Namen</label>",
            "<label for=\"ohnePruefer\">Nur ohne Prüfer*innen</label>",
        )
        // The Enter key uses the first button, which nobody sees and which works like Anzeigen.
        val buttons = Regex("<button.*?</button>").findAll(html.substringAfter("<main"))
        assertThat(buttons.map { it.value }.toList()).containsExactly(
            "<button class=\"nur-enter\" tabindex=\"-1\" aria-hidden=\"true\">Anzeigen</button>",
            "<button id=\"studiengaengeSuchen\" name=\"aktion\" " +
                "value=\"suchenStudiengaenge\">Studiengänge suchen</button>",
            "<button id=\"anzeigen\">Anzeigen</button>",
            "<button form=\"auswahl-zuruecksetzen\" name=\"aktion\" " +
                "value=\"zuruecksetzen\">Auswahl zurücksetzen</button>",
        )
    }

    /** The fields show what was sent. */
    @ParameterizedTest
    @CsvSource(
        "2026-SS, '',    '',          '', $SUMMER: 1 Prüfungsblock,             Algebra davor",
        "2026-WS, '',    '',          '', $CURRENT: 3 Prüfungsblöcke, $THREE",
        "alle,    '',    '',          '', Alle Semester: 5 Prüfungsblöcke, $FIVE",
        "2026-WS, WIN-B, '',          '', '$CURRENT, gefiltert: 1 Prüfungsblock', Analysis",
        "2026-WS, '',    ' AN,al ',   '', '$CURRENT, gefiltert: 1 Prüfungsblock', Analysis",
        "2026-WS, '',    '',          ja, '$CURRENT, gefiltert: 1 Prüfungsblock', Datenbanken",
        "2026-WS, '',    ' , ',       '', $CURRENT: 3 Prüfungsblöcke, $THREE",
        "alle,    AI-B,  algebra,     '', '$ALL, gefiltert: 3 Prüfungsblöcke', $ALGEBRAS",
        "alle,    AI-B,  'BANK daten', ja, '$ALL, gefiltert: 1 Prüfungsblock', Datenbanken",
    )
    fun `combines the Semester, the filters and the search`(
        semester: String,
        studiengang: String,
        suche: String,
        ohnePruefer: String,
        caption: String,
        expected: String,
    ) {
        createExamples()

        val html =
            select(
                pruefungsamt,
                "semester" to semester,
                "studiengang" to studiengang,
                "suche" to suche,
                "ohnePruefer" to ohnePruefer,
            )

        assertThat(fields(html)).isEqualTo("$semester|$studiengang|$suche|$ohnePruefer")
        assertThat(html).contains("<caption id=\"liste-titel\">$caption</caption>")
        assertThat(names(html)).isEqualTo(expected.split(";"))
    }

    /** This works without JavaScript. The Sitzung remembers the button for one page. */
    @Test
    fun `a search for Studiengaenge without a word says so once`() {
        val button = "aktion" to "suchenStudiengaenge"
        val note = "Es wurde nichts gesucht, weil der Suchbegriff fehlt."

        assertThat(select(pruefungsamt, button)).contains(note)
        assertThat(pruefungsamt.get(LISTE).body()).doesNotContain(note)
        assertThat(select(pruefungsamt, button, "studiengangSuche" to " , ")).contains(note)
        assertThat(select(pruefungsamt, button, "studiengangSuche" to "win-b"))
            .contains("1 Treffer zum Auswählen:", "Wirtschaftsinformatik (WIN-B)")
            .doesNotContain(note)
        // The other buttons and a choice do not search for a Studiengang.
        assertThat(select(pruefungsamt, "suche" to "algebra")).doesNotContain(note)
        assertThat(select(pruefungsamt, "aktion" to "zuruecksetzen")).doesNotContain(note)
        // Only the page after the search shows it, whatever comes in between.
        post(pruefungsamt, button)
        assertThat(select(pruefungsamt, "suche" to "algebra")).doesNotContain(note)
        post(pruefungsamt, button)
        assertThat(pruefungsamt.get("$LISTE?semester=2026-WS").body()).doesNotContain(note)
        assertThat(pruefungsamt.get(LISTE).body()).doesNotContain(note)
    }

    @Test
    fun `an empty list says whether a filter is the reason`() {
        fun text(vararg fields: Pair<String, String>): String {
            val html = select(pruefungsamt, *fields)
            assertThat(html).doesNotContain("<table")
            val result = html.substringAfter("<div id=\"ergebnis\" tabindex=\"-1\">")
            return result.substringBefore("</div>").trim()
        }

        assertThat(text("semester" to "2026-WS"))
            .isEqualTo("<p>Im $CURRENT gibt es keine Prüfungsblöcke.</p>")
        assertThat(text("semester" to "alle"))
            .isEqualTo("<p>Es gibt noch keine Prüfungsblöcke.</p>")
        assertThat(text("semester" to "2026-WS", "ohnePruefer" to "ja"))
            .isEqualTo("<p>Im $CURRENT passt kein Prüfungsblock zu dieser Auswahl.</p>")
        assertThat(text("semester" to "alle", "suche" to "x"))
            .isEqualTo("<p>Kein Prüfungsblock passt zu dieser Auswahl.</p>")
    }

    @Test
    fun `an unknown value counts as if nothing was selected`() {
        createExamples()

        listOf("2025-WS", "", "x", "<script>").forEach {
            val html = select(pruefungsamt, "semester" to it, "studiengang" to "XYZ")
            assertThat(fields(html)).isEqualTo("2026-WS|||")
            assertThat(names(html)).hasSize(3)
            assertThat(html).contains("$CURRENT: 3 Prüfungsblöcke</caption>")
        }
        // Without any field.
        assertThat(fields(select(pruefungsamt))).isEqualTo("2026-WS|||")
    }

    @Test
    fun `a search has at most 200 characters`() {
        val longest = "a".repeat(200)
        create(longest)

        listOf(longest, longest + "b").forEach {
            val html = select(pruefungsamt, "suche" to it)
            assertThat(fields(html)).isEqualTo("2026-WS||$longest|")
            assertThat(names(html)).containsExactly(longest)
        }
        assertThat(pruefungsamt.get(LISTE).body()).contains(" maxlength=\"200\"")
        // Half of a character that needs two places.
        val html = select(pruefungsamt, "suche" to "b".repeat(199) + "\uD83D\uDE00")
        assertThat(html).contains("passt kein Prüfungsblock zu dieser Auswahl")
    }

    // ---------- The remembered selection ----------

    @Test
    fun `the list shows the selection until it is reset`() {
        createExamples()
        val id = create("Algebra zwei", pruefer = emptyArray())
        select(pruefungsamt, *ALGEBRA)

        // The navigation and "/" lead to this address.
        assertThat(pruefungsamt.get("/").location).isEqualTo(LISTE)
        repeat(2) {
            val html = pruefungsamt.get(LISTE).body()
            assertThat(fields(html)).isEqualTo("alle||algebra|")
            assertThat(names(html)).hasSize(4).contains("Algebra zwei")
        }
        assertThat(pruefungsamt.get("$PAGE$id").body()).contains(backLink(LISTE, TITLE))

        // After removing one, the list says so and still has the selection.
        val url = "$PAGE$id/entfernen"
        val removal = pruefungsamt.get(url).body()
        val version = Regex("name=\"version\" value=\"(\\d+)\"").find(removal)!!.groupValues[1]
        val removed = pruefungsamt.post(url, pruefungsamt.csrf(url), "version" to version)
        assertThat(removed.statusCode()).isEqualTo(303)
        assertThat(removed.location).isEqualTo(LISTE)
        val list = pruefungsamt.get(LISTE).body()
        assertThat(list).contains("Der Prüfungsblock wurde entfernt.")
        assertThat(fields(list)).isEqualTo("alle||algebra|")
        assertThat(names(list)).hasSize(3).doesNotContain("Algebra zwei")

        // The button sends no other field.
        val html = select(pruefungsamt, "aktion" to "zuruecksetzen")
        assertThat(fields(html)).isEqualTo("2026-WS|||")
        assertThat(names(html)).containsExactly("Algebra", "Analysis", "Datenbanken")
        val other = create("Physik", "2026-07-13")
        assertThat(pruefungsamt.get("$PAGE$other").body())
            .contains(backLink("$LISTE?semester=2026-SS", TITLE))
    }

    @ParameterizedTest
    @CsvSource(
        "2026-SS, 2026-SS, Algebra davor",
        "alle, 2026-WS, $THREE",
        "'', 2026-WS, $THREE",
        "2019-SS, 2026-WS, $THREE",
    )
    fun `an address with a Semester shows it without filters and changes no selection`(
        value: String,
        semester: String,
        expected: String,
    ) {
        createExamples()
        select(pruefungsamt, *ALGEBRA)

        // Other parameters have no effect.
        val html = pruefungsamt.get("$LISTE?semester=$value&suche=x&ohnePruefer=ja").body()

        assertThat(fields(html)).isEqualTo("$semester|||")
        assertThat(names(html)).isEqualTo(expected.split(";"))
        assertThat(html).doesNotContain("gefiltert")
        assertThat(fields(pruefungsamt.get(LISTE).body())).isEqualTo("alle||algebra|")
    }

    // ---------- Permissions ----------

    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "amueller"])
    fun `only the Pruefungsamt may send the form`(kennung: String) {
        createExamples()
        val client = loggedIn(kennung)
        val events = events()
        val unknown = client.post("/gibt-es-nicht", client.csrf("/"), *ALGEBRA)

        val response = client.post(LISTE, client.csrf("/"), *ALGEBRA)

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(response.location).isNull()
        assertThat(withoutToken(response)).isEqualTo(withoutToken(unknown))
        assertThat(events()).isEqualTo(events)
    }

    @Test
    fun `the form of a Pruefer leaves nothing behind, also for a later Rolle`() {
        createExamples()
        val pruefer = loggedIn("tfischer")
        assertThat(post(pruefer, *ALGEBRA).statusCode()).isEqualTo(404)

        sql("UPDATE benutzer SET rolle = 'pruefungsamt' WHERE kennung = 'tfischer'")

        val html = pruefer.get(LISTE).body()
        assertThat(html).contains("<h1>$TITLE</h1>")
        assertThat(fields(html)).isEqualTo("2026-WS|||")
    }

    @Test
    fun `a Pruefer gets only the Semester to select`() {
        createExamples()

        listOf(LISTE, "$LISTE?semester=alle").forEach {
            val html = loggedIn("tfischer").get(it).body()

            assertThat(options(html, "semester")).hasSize(3)
            assertThat(names(html)).containsExactly("Algebra")
            assertThat(html)
                .contains("<form method=\"get\" action=\"$LISTE\">")
                .doesNotContain("Alle Semester", "studiengang", "suche", "ohnePruefer")
                .doesNotContain("zurücksetzen", "gefiltert", "htmx", " hx-", "liste.js")
        }
    }

    @Test
    fun `without a login or a valid CSRF token nothing is selected`() {
        createExamples()
        select(pruefungsamt, *ALGEBRA)

        val withoutLogin = TestClient(server.url()).post(LISTE, "suche" to "Physik")
        val withoutToken = pruefungsamt.post(LISTE, "suche" to "Physik")
        val invalid = pruefungsamt.post(LISTE, "_csrf" to "invalid", "suche" to "Physik")

        assertThat(withoutLogin.statusCode()).isEqualTo(302)
        assertThat(withoutLogin.location).startsWith("/login").doesNotContain("Physik")
        assertThat(listOf(withoutToken, invalid)).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Formular veraltet").doesNotContain("Physik")
        }
        assertThat(fields(pruefungsamt.get(LISTE).body())).isEqualTo("alle||algebra|")
    }

    /** The Rolle is read for every request (ADR 10). */
    @Test
    fun `without the Rolle Pruefungsamt the selection has no effect any more`() {
        createExamples()
        val id = create("Eigener", pruefer = arrayOf("uhoffmann"))
        val old = create("Eigener davor", "2026-07-13", pruefer = arrayOf("uhoffmann"))
        select(pruefungsamt, "semester" to "2026-SS", "suche" to "algebra")
        assertThat(pruefungsamt.get("$PAGE$id").body()).contains(backLink(LISTE, TITLE))

        sql("UPDATE benutzer SET rolle = 'pruefer' WHERE kennung = 'uhoffmann'")

        val html = pruefungsamt.get(LISTE).body()
        assertThat(html).contains("<h1>Meine Prüfungsblöcke</h1>", "$CURRENT: 1 Prüfungsblock<")
        assertThat(html).doesNotContain("algebra", "Algebra")
        assertThat(names(html)).containsExactly("Eigener")
        val own = "Meine Prüfungsblöcke"
        assertThat(pruefungsamt.get("$PAGE$id").body())
            .contains(backLink("$LISTE?semester=2026-WS", own))
        assertThat(pruefungsamt.get("$PAGE$old").body())
            .contains(backLink("$LISTE?semester=2026-SS", own))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `somebody else in the same browser does not get the selection`(logsOut: Boolean) {
        createExamples()
        select(pruefungsamt, *ALGEBRA)

        if (logsOut) pruefungsamt.post("/logout", pruefungsamt.csrf(LISTE))
        assertThat(pruefungsamt.login("irichter").statusCode()).isEqualTo(303)

        assertThat(fields(pruefungsamt.get(LISTE).body())).isEqualTo("2026-WS|||")
        // The next Sitzung of the same person starts without it, too.
        pruefungsamt.login("uhoffmann")
        assertThat(fields(pruefungsamt.get(LISTE).body())).isEqualTo("2026-WS|||")
    }

    // ---------- Protection ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the search appears as text, but in no address and in no log`(output: CapturedOutput) {
        createExamples()
        val events = events()
        val suche = "Geheim\"><script>x</script>"

        val response = post(pruefungsamt, "suche" to suche, "studiengangSuche" to suche)
        val html = pruefungsamt.get(LISTE).body()

        assertThat(response.location).isEqualTo(LISTE)
        assertThat(response.body()).isNullOrEmpty()
        assertThat(html).doesNotContain("<script>x", "Geheim\"")
        // In both fields.
        assertThat(html.split("value=\"Geheim&#34;")).hasSize(3)
        val addresses =
            Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }
        assertThat(addresses.toList()).isNotEmpty().allSatisfy {
            assertThat(it).doesNotContain("Geheim")
        }

        // Also if the query fails.
        sql("ALTER TABLE pruefungsblock RENAME TO missing")
        try {
            val error = pruefungsamt.get(LISTE)
            assertThat(error.statusCode()).isEqualTo(500)
            assertThat(error.body()).contains("Technischer Fehler").doesNotContain("Geheim")
        } finally {
            sql("ALTER TABLE missing RENAME TO pruefungsblock")
        }
        assertThat(output.all).contains("ERROR").doesNotContain("Geheim", "geheim")
        // Selecting changes nothing.
        assertThat(events()).isEqualTo(events)
    }

    // ---------- Helpers ----------

    /** Three in the current Semester, one before it and one that no Semester of the list has. */
    private fun createExamples() {
        create("Algebra", pruefer = arrayOf("tfischer"))
        create("Analysis", studiengang = "WIN-B")
        create("Datenbanken", pruefer = emptyArray())
        create("Algebra davor", "2026-07-13")
        create("Algebra alt", "2019-01-15")
    }

    private fun create(
        name: String,
        datum: String = "2027-02-01",
        studiengang: String = "AI-B",
        vararg pruefer: String = arrayOf("sfischer"),
    ): PruefungsblockId {
        val id = pruefungsblockId(++created)
        val stammdaten =
            STAMMDATEN.copy(
                datum = LocalDate.parse(datum),
                namen = listOf(name),
                pruefer = pruefer.map(::kennung).toSet(),
                studiengaenge = studiengangIds(studiengang),
            )
        val outcome =
            repository.change(id, BY_HAND) {
                ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(stammdaten)))
            }
        check(outcome is ActionOutcome.Accepted)
        return id
    }

    private fun post(
        client: TestClient,
        vararg fields: Pair<String, String>,
    ) = client.post(LISTE, client.csrf(LISTE), *fields)

    /** Sends the form and returns the page to which the answer leads. */
    private fun select(
        client: TestClient,
        vararg fields: Pair<String, String>,
    ): String {
        val response = post(client, *fields)
        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(LISTE)
        return client.get(LISTE).body()
    }

    /** The values that the form shows and would send again, separated by "|". */
    private fun fields(html: String): String {
        val semester = options(html, "semester").singleOrNull { " selected>" in it }
        val studiengang =
            Regex("<input[^>]* name=\"studiengang\"[^>]* checked[^>]*>").find(html)?.value
        val suche = Regex("<input id=\"suche\"[^>]* value=\"([^\"]*)\">").find(html)!!
        val checkbox = Regex("<input id=\"ohnePruefer\"[^>]*>").find(html)!!.value
        assertThat(checkbox).contains(" value=\"ja\"")
        val ohnePruefer = if (" checked>" in checkbox) "ja" else ""
        return listOf(
            semester?.substringAfter("value=\"")?.substringBefore("\"").orEmpty(),
            studiengang?.let { Regex("value=\"([^\"]*)\"").find(it)!!.groupValues[1] }.orEmpty(),
            suche.groupValues[1],
            ohnePruefer,
        ).joinToString("|")
    }

    private fun options(
        html: String,
        name: String,
    ): List<String> {
        val field = html.substringAfter("<select id=\"$name\"").substringBefore("</select>")
        return Regex("<option.*?</option>").findAll(field).map { it.value }.toList()
    }

    /** The names of the Pruefungsbloecke of the list, in its order. */
    private fun names(html: String): List<String> =
        Regex("<th scope=\"row\"><a [^>]*>([^<]*)</a>")
            .findAll(html)
            .map { it.groupValues[1] }
            .toList()

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private fun events(): Int =
        database.asApplication().connection.use { connection ->
            connection
                .createStatement()
                .executeQuery(
                    "SELECT count(*) FROM pruefungsblock_events",
                ).use {
                    it.next()
                    it.getInt(1)
                }
        }

    /** Changes what the application itself must not change. */
    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private companion object {
        const val TITLE = "Prüfungsblöcke"
        const val SUMMER = "Sommersemester 2026"
        const val ALL = "Alle Semester"
        const val THREE = "Algebra;Analysis;Datenbanken"
        const val FIVE = "Algebra alt;Algebra davor;$THREE"
        const val ALGEBRAS = "Algebra alt;Algebra davor;Algebra"

        val database = TestDatabase().withBenutzer()
        val server = startServer(database, clock = TestClock())
        val repository =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
