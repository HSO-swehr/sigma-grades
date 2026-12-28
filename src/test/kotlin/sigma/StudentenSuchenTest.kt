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
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAngelegt

private const val STUDENTEN = "/studenten"
private const val LISTE = "/pruefungsbloecke"
private const val SCRIPTS = "/assets/(htmx\\.min|liste)\\.js"
private const val NOBODY = "Zu dieser Suche wurde niemand gefunden."
private const val NOTHING = "Bitte geben Sie einen Namen oder eine Matrikelnummer ein."

/**
 * The Pruefungsamt searches for students (user story U17), tested with the complete server and
 * without JavaScript.
 */
class StudentenSuchenTest {
    private lateinit var pruefungsamt: TestClient

    @BeforeEach
    fun restore() {
        server.restore()
        pruefungsamt = server.loggedIn("uhoffmann")
    }

    // ---------- Search ----------

    @Test
    fun `the page starts with an empty form`() {
        val html = pruefungsamt.get(STUDENTEN).body()

        assertThat(html).contains(
            "<h1>Studierende</h1>",
            "<form id=\"auswahl\" method=\"post\" action=\"$STUDENTEN\" autocomplete=\"off\"",
            "<label for=\"suche\">Name oder Matrikelnummer</label>",
            " type=\"text\" maxlength=\"200\"",
        )
        assertThat(suche(html)).isEmpty()
        assertThat(result(html)).isEqualTo("<p>$NOTHING</p>")
        // The Enter key uses the first button, which only sends the field.
        val buttons = Regex("<button.*?</button>").findAll(html.substringAfter("<main"))
        assertThat(buttons.map { it.value }.toList()).containsExactly(
            "<button>Suchen</button>",
            "<button form=\"auswahl-zuruecksetzen\" name=\"aktion\" " +
                "value=\"zuruecksetzen\">Suche zurücksetzen</button>",
        )
    }

    /** The field shows what was sent. */
    @ParameterizedTest
    @CsvSource(
        "Müller,         'Müller, Anna|100001'",
        "mueller,        'Müller, Anna|100001'",
        "' anna,MULLER ', 'Müller, Anna|100001'",
        "Yildiz,         'Yıldız, Ayşe|100006'",
        "100008,         'van den Berg, Lars|100008'",
        "emma,           'Maier, Emma|100011;Meier, Emma|100012'",
    )
    fun `finds students by name and Matrikelnummer, also in another spelling`(
        text: String,
        expected: String,
    ) {
        val html = search(text)

        assertThat(suche(html)).isEqualTo(text)
        val hits = expected.split(";")
        assertThat(tableRows(html)).isEqualTo(listOf("Name|Matrikelnummer") + hits.map(::linked))
        assertThat(html).contains("<caption id=\"treffer-titel\">Treffer: ${hits.size}</caption>")
    }

    @Test
    fun `says that nobody was found, also for people who are no students`() {
        listOf("Mustermann", "Fischer", "Hoffmann", "Rollenlos", "amueller", "Müller René", "%")
            .forEach {
                val html = search(it)
                assertThat(result(html)).describedAs(it).isEqualTo("<p>$NOBODY</p>")
                assertThat(suche(html)).isEqualTo(it)
            }
    }

    @Test
    fun `shows at most 20 students and says that there are more`() {
        fun hits() = tableRows(pruefungsamt.get(STUDENTEN).body()).drop(1)
        addStudents(1..20)
        assertThat(search("zahlreich")).contains(">Treffer: 20</caption>")
        assertThat(hits()).hasSize(20)

        addStudents(21..21)

        assertThat(pruefungsamt.get(STUDENTEN).body()).contains(
            ">Die ersten 20 Treffer, es gibt noch mehr. " +
                "Bitte geben Sie weitere Suchbegriffe ein.</caption>",
        )
        assertThat(hits()).hasSize(20)
        assertThat(hits().first()).contains("Zahlreich, Vera 01")
        assertThat(hits().last()).contains("Zahlreich, Vera 20")
    }

    @Test
    fun `without a word nothing is searched, and an earlier search ends`() {
        listOf("", " ", " , ", "\u0000").forEach {
            search("Müller")
            val html = search(it)
            assertThat(result(html)).isEqualTo("<p>$NOTHING</p>")
            assertThat(suche(html)).isEmpty()
        }
        // Without any field.
        search("Müller")
        assertThat(result(search())).isEqualTo("<p>$NOTHING</p>")
    }

    @Test
    fun `a search has at most 200 characters`() {
        val longest = "a".repeat(200)
        listOf(longest, longest + "b").forEach {
            assertThat(suche(search(it))).isEqualTo(longest)
        }
        // Half of a character that needs two places.
        assertThat(result(search("b".repeat(199) + "\uD83D\uDE00"))).isEqualTo("<p>$NOBODY</p>")
    }

    @Test
    fun `an inactive student is found`() {
        server.sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'")

        assertThat(tableRows(search("Müller"))).contains(linked("Müller, Anna|100001"))
    }

    @Test
    fun `who is missing in the Benutzerverzeichnis is not found, also with a Bewertung`() {
        server.write(
            PruefungsblockAngelegt(OTHER_STAMMDATEN),
            BewertungEingetragen(matrikelnummer("888888"), Bewertung.BESTANDEN),
            id = pruefungsblockId(3),
        )

        assertThat(result(search("888888"))).isEqualTo("<p>$NOBODY</p>")
    }

    // ---------- The remembered search ----------

    @Test
    fun `the search stays until it is reset, with the current students`() {
        search("zahlreich")
        assertThat(result(pruefungsamt.get(STUDENTEN).body())).isEqualTo("<p>$NOBODY</p>")

        addStudents(1..1)
        repeat(2) {
            val html = pruefungsamt.get(STUDENTEN).body()
            assertThat(suche(html)).isEqualTo("zahlreich")
            assertThat(html).contains(">Treffer: 1</caption>")
        }

        // Also if the field is sent.
        val html = search("Müller", "aktion" to "zuruecksetzen")
        assertThat(suche(html)).isEmpty()
        assertThat(result(html)).isEqualTo("<p>$NOTHING</p>")
        assertThat(suche(pruefungsamt.get(STUDENTEN).body())).isEmpty()
    }

    @Test
    fun `the search and the selection of the list do not influence each other`() {
        fun listSearch() = suche(pruefungsamt.get(LISTE).body())

        fun studentSearch() = suche(pruefungsamt.get(STUDENTEN).body())
        search("Müller")
        assertThat(listSearch()).isEmpty()

        pruefungsamt.post(LISTE, pruefungsamt.csrf(LISTE), "suche" to "Analysis")
        assertThat(studentSearch()).isEqualTo("Müller")
        assertThat(listSearch()).isEqualTo("Analysis")

        search("", "aktion" to "zuruecksetzen")
        assertThat(listSearch()).isEqualTo("Analysis")

        search("Müller")
        pruefungsamt.post(LISTE, pruefungsamt.csrf(LISTE), "aktion" to "zuruecksetzen")
        assertThat(listSearch()).isEmpty()
        assertThat(studentSearch()).isEqualTo("Müller")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `somebody else in the same browser does not get the search`(logsOut: Boolean) {
        search("Müller")

        if (logsOut) pruefungsamt.post("/logout", pruefungsamt.csrf(STUDENTEN))
        listOf("irichter", "uhoffmann").forEach {
            assertThat(pruefungsamt.login(it).statusCode()).isEqualTo(303)
            assertThat(suche(pruefungsamt.get(STUDENTEN).body())).isEmpty()
        }
    }

    // ---------- Permissions ----------

    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "amueller"])
    fun `everybody else gets the answer of an unknown address, and nothing is remembered`(
        kennung: String,
    ) {
        val client = server.loggedIn(kennung)
        val search = arrayOf(client.csrf("/"), "suche" to "Müller")

        assertUnknownAddress(client.get(STUDENTEN), client)
        val response = server.withoutChange { client.post(STUDENTEN, *search) }
        assertUnknownAddress(response, client)
        assertThat(response.location).isNull()
        assertThat(client.firstPage().body()).doesNotContain(STUDENTEN, "Studierende")
    }

    @Test
    fun `the search of a Pruefer leaves nothing behind, also for a later Rolle`() {
        val pruefer = server.loggedIn("tfischer")
        pruefer.post(STUDENTEN, pruefer.csrf(LISTE), "suche" to "Müller")

        server.sql("UPDATE benutzer SET rolle = 'pruefungsamt' WHERE kennung = 'tfischer'")

        assertThat(suche(pruefer.get(STUDENTEN).body())).isEmpty()
    }

    /** The Rolle is read for every request (ADR 10). */
    @Test
    fun `without the Rolle Pruefungsamt the search has no effect any more`() {
        search("Müller")
        val token = pruefungsamt.csrf(STUDENTEN)

        server.sql("UPDATE benutzer SET rolle = 'pruefer' WHERE kennung = 'uhoffmann'")

        assertUnknownAddress(pruefungsamt.get(STUDENTEN), pruefungsamt)
        val response = pruefungsamt.post(STUDENTEN, token, "suche" to "Lefèvre")
        assertUnknownAddress(response, pruefungsamt)
        assertUnknownAddress(pruefungsamt.get("$STUDENTEN/amueller"), pruefungsamt)
        assertThat(pruefungsamt.get(LISTE).body())
            .contains("<h1>Meine Prüfungsblöcke</h1>")
            .doesNotContain(STUDENTEN, "Studierende<", "Müller")
    }

    @Test
    fun `without a login or a valid CSRF token nothing is searched`() {
        search("Müller")

        val client = server.client()
        assertThat(client.get(STUDENTEN).location).isEqualTo("/login?ziel=%2Fstudenten")
        val withoutLogin = client.post(STUDENTEN, "suche" to "Weber")
        val withoutToken = pruefungsamt.post(STUDENTEN, "suche" to "Weber")
        val invalid = pruefungsamt.post(STUDENTEN, "_csrf" to "invalid", "suche" to "Weber")

        assertThat(withoutLogin.statusCode()).isEqualTo(302)
        assertThat(withoutLogin.location).startsWith("/login").doesNotContain("Weber")
        assertThat(listOf(withoutToken, invalid)).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Formular veraltet").doesNotContain("Weber")
        }
        assertThat(suche(pruefungsamt.get(STUDENTEN).body())).isEqualTo("Müller")
    }

    // ---------- Protection ----------

    @Test
    fun `the page reads nothing from its address`() {
        val html = pruefungsamt.get("$STUDENTEN?suche=mueller&aktion=zuruecksetzen").body()

        assertThat(suche(html)).isEmpty()
        assertThat(result(html)).isEqualTo("<p>$NOTHING</p>")
        assertThat(html).doesNotContain("mueller")
    }

    @Test
    fun `HTML in the search and in a name appears as text`() {
        addStudents(1..1, nachname = "<b>Fett</b>")

        val html = search("\"><script>x</script>")
        assertThat(html).contains("&#34;>").doesNotContain("<script>x", "\"><script")
        assertThat(result(html)).isEqualTo("<p>$NOBODY</p>")

        assertThat(search("fett")).contains("&lt;b&gt;Fett&lt;/b&gt;").doesNotContain("<b>")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `no address and no log contains a name, a Matrikelnummer or the search`(
        output: CapturedOutput,
    ) {
        val secrets = arrayOf("Geheim", "geheim", "Müller", "M%C3%BCller", "100001")
        server.withoutChange {
            listOf("Geheim", "Müller", "100001").forEach {
                val response =
                    pruefungsamt.post(STUDENTEN, pruefungsamt.csrf(STUDENTEN), "suche" to it)
                assertThat(response.location).isEqualTo(STUDENTEN)
                assertThat(response.body()).isNullOrEmpty()
                val addresses =
                    Regex("(?:href|action|src)=\"([^\"]*)\"")
                        .findAll(pruefungsamt.get(STUDENTEN).body())
                        .map { address -> address.groupValues[1] }
                        .toSet()
                assertThat(addresses).contains(STUDENTEN).allSatisfy { address ->
                    assertThat(address).matches("$FRAME_ADDRESS|$SCRIPTS|$STUDENTEN/amueller")
                }
            }
        }

        // Also if the query fails.
        server.sql("ALTER TABLE benutzer RENAME COLUMN matrikelnummer TO missing")
        try {
            val error = pruefungsamt.get(STUDENTEN)
            assertThat(error.statusCode()).isEqualTo(500)
            assertThat(error.body()).contains("Technischer Fehler").doesNotContain(*secrets)
        } finally {
            server.sql("ALTER TABLE benutzer RENAME COLUMN missing TO matrikelnummer")
        }
        assertThat(output.all).contains("ERROR").doesNotContain(*secrets)
    }

    // ---------- Helpers ----------

    /** Sends the form and returns the page to which the answer leads. */
    private fun search(
        text: String? = null,
        vararg others: Pair<String, String>,
    ): String {
        val fields = listOfNotNull(text?.let { "suche" to it }) + others
        val token = pruefungsamt.csrf(STUDENTEN)
        val response = pruefungsamt.post(STUDENTEN, token, *fields.toTypedArray())
        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo(STUDENTEN)
        return pruefungsamt.get(STUDENTEN).body()
    }

    /** The text in the field of the search. */
    private fun suche(html: String): String {
        val field = Regex("<input id=\"suche\"[^>]* value=\"([^\"]*)\">").find(html)
        return unescapeHtml(checkNotNull(field).groupValues[1])
    }

    private fun result(html: String): String =
        html
            .substringAfter("<div id=\"ergebnis\"")
            .substringAfter(">")
            .substringBefore("</div>")
            .trim()

    /** A row like `Müller, Anna|100001` with the link that belongs to it. */
    private fun linked(row: String): String {
        val (name, nummer) = row.split("|")
        val kennung =
            testBenutzer().single { it.matrikelnummer == matrikelnummer(nummer) }.kennung.value
        return "<a href=\"$STUDENTEN/$kennung\" id=\"student-$nummer\">$name</a>|$nummer"
    }

    private fun addStudents(
        numbers: IntRange,
        nachname: String = "Zahlreich",
    ) {
        val students =
            numbers.map {
                Benutzer(
                    kennung("zahlreich$it"),
                    "Vera %02d".format(it),
                    nachname,
                    BenutzerRolle.Student(matrikelnummer("${200000 + it}"), null),
                )
            }
        JooqBenutzerRepository(server.database.asMigration()).addOrUpdate(students)
    }

    private companion object {
        val server = KorrekturServer()

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
