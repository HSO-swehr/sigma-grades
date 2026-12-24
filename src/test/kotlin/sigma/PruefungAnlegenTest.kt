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
import sigma.adapter.persistence.JooqPruefungRepository
import sigma.domain.ActionOutcome
import sigma.domain.BenutzerRolle
import sigma.domain.EventNr
import sigma.domain.PruefungAngelegt
import sigma.domain.PruefungEntfernt
import sigma.domain.Vorgang
import sigma.main.studiengaenge
import java.net.http.HttpResponse
import java.time.Clock
import java.util.concurrent.CompletableFuture

private const val FORM = "/pruefung/anlegen"
private val CREATE = "aktion" to "anlegen"
private val SEARCH = "aktion" to "suchen"

/** Creating and viewing a Pruefung, tested with the complete server. */
class PruefungAnlegenTest {
    private val client = TestClient(server.url())

    private val valid =
        listOf(
            "semester" to "2026-WS",
            "id" to "INF 007a",
            "name" to "Einführung",
            "datum" to "2027-02-01",
            "art" to "benotet",
            "pruefer" to "tfischer",
            "studiengang" to "AI-B",
        )

    @BeforeEach
    fun restoreBenutzer() {
        execute(
            database.asMigration(),
            "TRUNCATE events, pruefung, pruefung_pruefer, pruefung_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        client.login("uhoffmann")
    }

    // ---------- Creating ----------

    @Test
    fun `creates a Pruefung with a complete event`() {
        val response =
            create(valid + ("pruefer" to "cdupont") + ("studiengang" to "WIN-B"))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo("/pruefung?semester=2026-WS&id=INF+007a")
        assertThat(
            rows(
                "SELECT semester, pruefungsnummer, nr, typ, version, " +
                    "zeitpunkt = '2026-12-23T08:00Z', kennung, rolle, begruendung, vorgang_id IS NOT NULL FROM events",
            ),
        ).containsExactly(
            "2026-WS|INF 007a|1|PruefungAngelegt|1|t|uhoffmann|pruefungsamt|Prüfung angelegt|t",
        )
        val pruefung = repository.find(PRUEFUNG_ID)!!
        assertThat(pruefung.version).isEqualTo(EventNr(1))
        assertThat(pruefung.stammdaten).isEqualTo(
            STAMMDATEN.copy(
                name = "Einführung",
                pruefer = setOf(kennung("tfischer"), kennung("cdupont")),
                studiengaenge = studiengangIds("AI-B", "WIN-B"),
            ),
        )
        assertThat(rows("SELECT name, art, abgeschlossen, version FROM pruefung"))
            .containsExactly("Einführung|benotet|f|1")
    }

    @Test
    fun `the page of the new Pruefung confirms once and shows everything`() {
        val url = create(valid).location!!

        val html = client.get(url).body()

        assertThat(html).contains(
            "Die Prüfung wurde angelegt.",
            "<h1>Einführung</h1>",
            "ohne Bewertungen",
            "Wintersemester 2026/27",
            "INF 007a",
            "01.02.2027",
            "benotet",
            "Thomas Fischer (tfischer)",
            "Angewandte Informatik (AI-B)",
        )
        assertThat(client.get(url).body()).doesNotContain("Die Prüfung wurde angelegt.")
    }

    @Test
    fun `Pruefer and Studiengaenge may be missing, and the page says so`() {
        val url =
            create(
                valid.filterNot { it.first in listOf("pruefer", "studiengang") },
            ).location!!

        assertThat(client.get(url).body())
            .contains("Es sind keine Prüfer*innen zugeordnet.", "Es sind keine Studiengänge")
    }

    @ParameterizedTest
    @ValueSource(strings = ["A/B", "a b", "Ü&1=2?#%", "+", "007", "<b>"])
    fun `the ID can be any text`(id: String) {
        val response = create(valid.with("id", " $id "))

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(client.get(response.location!!).statusCode()).isEqualTo(200)
        assertThat(rows("SELECT pruefungsnummer FROM events")).containsExactly(id)
    }

    @Test
    fun `the ID is only unique within a Semester`() {
        listOf("2026-SS", "2026-WS", "2027-SS").forEach {
            assertThat(create(valid.with("semester", it)).statusCode()).isEqualTo(303)
        }
        val before = data()
        assertThat(before.first()).hasSize(3)

        val response = create(valid.with("name", "Andere"))

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(
            "In diesem Semester gibt es schon eine Prüfung",
            "href=\"/pruefung?semester=2026-WS&amp;id=INF+007a\"",
            "value=\"Andere\"",
        )
        assertThat(data()).isEqualTo(before)
    }

    @Test
    fun `only one of several simultaneous requests creates the Pruefung`() {
        val csrf = client.csrf("/")
        val fields = (valid + CREATE + csrf).toTypedArray()
        val clients = List(8) { TestClient(server.url()).apply { cookie = client.cookie } }

        val responses =
            clients
                .map { CompletableFuture.supplyAsync { it.post(FORM, *fields) } }
                .map { it.join() }

        assertThat(responses.map { it.statusCode() }.sorted())
            .isEqualTo(List(7) { 200 } + 303)
        assertThat(responses.filter { it.statusCode() == 200 })
            .allMatch { "gibt es schon eine Prüfung" in it.body() }
        assertThat(rows("SELECT nr FROM events")).containsExactly("1")
    }

    @Test
    fun `the ID of a removed Pruefung can be used again`() {
        create(valid)
        val vorgang = Vorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Entfernt")
        repository.change(PRUEFUNG_ID, vorgang) {
            ActionOutcome.Accepted(listOf(PruefungEntfernt(it!!.stammdaten)))
        }
        val url = "/pruefung?semester=2026-WS&id=INF+007a"
        assertThat(client.get(url).statusCode()).isEqualTo(404)

        assertThat(create(valid).statusCode()).isEqualTo(303)

        assertThat(client.get(url).statusCode()).isEqualTo(200)
        assertThat(rows("SELECT nr FROM events ORDER BY nr")).containsExactly("1", "2", "3")
    }

    // ---------- Rejections ----------

    @ParameterizedTest
    @CsvSource(
        "semester, 2025-WS,    Semester: Bitte wählen",
        "semester, 2027-WS,    Semester: Bitte wählen",
        "semester, '',         Semester: Bitte wählen",
        "id,       ' ',        ID: Bitte geben",
        "name,     ' ',        Name: Bitte geben",
        "datum,    '',         Datum: Bitte geben",
        "datum,    2027-02-30, Datum: Bitte geben",
        "datum,    01.02.2027, Datum: Bitte geben",
        "datum,    0027-02-01, Datum: Bitte geben",
        "art,      '',         Art der Bewertung: Bitte",
        "art,      other,      Art der Bewertung: Bitte",
        "pruefer,  amueller,   Prüfer*innen: Mindestens",
        "pruefer,  uhoffmann,  Prüfer*innen: Mindestens",
        "pruefer,  orollenlos, Prüfer*innen: Mindestens",
        "pruefer,  unknown,    Prüfer*innen: Mindestens",
        "pruefer,  a b,        Prüfer*innen: Mindestens",
        "studiengang, AI-B3,   Studiengänge: Mindestens",
        "studiengang, XY,      Studiengänge: Mindestens",
        "studiengang, ai-b,    Studiengänge: Mindestens",
    )
    fun `rejects invalid values, also in a manipulated form`(
        field: String,
        value: String,
        message: String,
    ) {
        assertRejected(valid.with(field, value), message)
    }

    @ParameterizedTest
    @CsvSource("id, ID", "name, Name")
    fun `rejects texts that are too long or contain invisible characters`(
        field: String,
        label: String,
    ) {
        listOf("x".repeat(201), "a\u0000b", "a\u200Bb", "a\uDB40\uDC61b").forEach {
            assertRejected(valid.with(field, it), "$label: ")
        }
        assertThat(create(valid.with(field, "ü".repeat(200))).statusCode()).isEqualTo(303)
    }

    @Test
    fun `rejects an inactive Pruefer, also together with a valid one`() {
        sql("UPDATE benutzer SET aktiv = false, rolle = NULL WHERE kennung = 'tfischer'")

        assertRejected(
            valid + ("pruefer" to "cdupont"),
            "tfischer (kann nicht zugeordnet werden)",
            "Chloé Dupont-Lang (cdupont)",
        )
    }

    @Test
    fun `shows all errors at once`() {
        create(valid)

        val html =
            create(
                listOf(
                    "semester" to "2026-WS",
                    "id" to "INF 007a",
                    "pruefer" to "x",
                    "studiengang" to "\t\u0001",
                ),
            ).body()

        val links = Regex("<li><a href=\"#([a-z]+)\">").findAll(html).map { it.groupValues[1] }
        assertThat(links.toList())
            .containsExactly("id", "name", "datum", "art", "pruefer", "studiengaenge")
        assertThat(rows("SELECT nr FROM events")).hasSize(1)
    }

    @Test
    fun `keeps the input after an error`() {
        val fields =
            valid.with("datum", "").with("semester", "2027-SS").with("art", "unbenotet") +
                ("prueferSuche" to "dupont")

        assertThat(create(fields).body())
            .contains("<option value=\"2027-SS\" selected>", "value=\"INF 007a\"")
            .contains("value=\"Einführung\"", "value=\"unbenotet\" checked")
            .contains("value=\"tfischer\" checked", "value=\"AI-B\" checked")
            .doesNotContain("value=\"WIN-B\" checked")
            .contains("value=\"dupont\"", "Chloé Dupont-Lang (cdupont)")
    }

    @Test
    fun `rejects a form without a valid CSRF token`() {
        val response = client.post(FORM, *(valid + CREATE).toTypedArray())

        assertThat(response.statusCode()).isEqualTo(403)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    // ---------- Form and search ----------

    @Test
    fun `offers three Semester with the current one selected`() {
        val html = client.get(FORM).body()

        assertThat(
            Regex("<option value=\"([^\"]+)\"( selected)?").findAll(html).map { it.value }.toList(),
        ).containsExactly(
            "<option value=\"2026-SS\"",
            "<option value=\"2026-WS\" selected",
            "<option value=\"2027-SS\"",
        )
        assertThat(html).doesNotContain("checked", "role=\"alert\"><p>")
    }

    @Test
    fun `offers all Studiengaenge of the list`() {
        assertThat(client.get(FORM).body()).contains(
            studiengaenge().all().map { "${it.name} (${it.id.value})" },
        )
    }

    @Test
    fun `a Studiengang that is not in the list any more is shown with its ID`() {
        val vorgang = Vorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Angelegt")
        repository.change(PRUEFUNG_ID, vorgang) {
            val stammdaten = STAMMDATEN.copy(studiengaenge = studiengangIds("AI-B", "ALT"))
            ActionOutcome.Accepted(listOf(PruefungAngelegt(stammdaten)))
        }

        assertThat(client.get("/pruefung?semester=2026-WS&id=INF+007a").body())
            .contains("<dd>Angewandte Informatik (AI-B)</dd>", "<dd>ALT</dd>")
    }

    @Test
    fun `a search keeps the input and creates nothing`() {
        val fields = valid + ("prueferSuche" to "fischer")

        val html = post(fields + SEARCH).body()

        assertThat(html)
            .contains("value=\"INF 007a\"", "value=\"tfischer\" checked")
            .contains("value=\"AI-B\" checked", "Sabine Fischer (sfischer)")
            .doesNotContain("Die Prüfung wurde nicht angelegt")
        // The selected one is not offered a second time.
        assertThat(html.split("value=\"tfischer\"")).hasSize(2)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `without a known button nothing is created`() {
        assertThat(post(valid).statusCode()).isEqualTo(200)
        assertThat(post(valid + ("aktion" to "other")).statusCode()).isEqualTo(200)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `says if there is nothing to search for, nothing found or too much`() {
        assertThat(post(listOf(SEARCH)).body()).contains("weil der Suchbegriff fehlt")
        assertThat(post(listOf(SEARCH, "prueferSuche" to "xyz")).body())
            .contains("Keine weiteren Treffer.")
            .doesNotContain("weil der Suchbegriff fehlt")
        sql(
            "INSERT INTO benutzer (kennung, vorname, nachname, rolle) " +
                "SELECT 'z' || i, 'Zoe', 'Zahl', 'pruefer' FROM generate_series(1, 20) i",
        )
        assertThat(post(listOf(SEARCH, "prueferSuche" to "zahl")).body())
            .contains("Treffer zum Auswählen:")
        sql("INSERT INTO benutzer VALUES ('z21', 'Zoe', 'Zahl', 'pruefer', NULL, NULL, true)")

        val html = post(listOf(SEARCH, "prueferSuche" to "zahl")).body()

        assertThat(html).contains("Die ersten 20 Treffer, es gibt noch mehr.")
        assertThat(html.split("Zoe Zahl")).hasSize(21)
    }

    // ---------- Permissions ----------

    @Test
    fun `only the Pruefungsamt sees the link`() {
        assertThat(client.get("/").body()).contains("href=\"$FORM\"")
        listOf("amueller", "tfischer").forEach {
            assertThat(loggedIn(it).get("/").body()).doesNotContain(FORM)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "tfischer"])
    fun `other Rollen can neither open the form nor search nor create`(kennung: String) {
        val other = loggedIn(kennung)
        val csrf = other.csrf("/")

        listOf(
            other.get(FORM),
            other.post(FORM, csrf, SEARCH, "prueferSuche" to "dupont"),
            other.post(FORM, *(valid + CREATE + csrf).toTypedArray()),
        ).forEach {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(it.body())
                .contains("Diese Seite gibt es nicht.")
                .doesNotContain("Dupont")
        }
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @ParameterizedTest
    @CsvSource("'pruefer', 404, ''", "'', 302, /login?meldung=zugang")
    fun `losing the Rolle takes effect while the form is open`(
        rolle: String,
        status: Int,
        location: String,
    ) {
        val csrf = client.csrf(FORM)
        sql("UPDATE benutzer SET rolle = nullif('$rolle', '') WHERE kennung = 'uhoffmann'")

        val response = client.post(FORM, *(valid + CREATE + csrf).toTypedArray())

        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.location.orEmpty()).isEqualTo(location)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    @Test
    fun `only the Pruefungsamt and assigned Pruefer see a Pruefung`() {
        val url = create(valid).location!!

        assertThat(client.get(url).statusCode()).isEqualTo(200)
        assertThat(loggedIn("tfischer").get(url).body())
            .contains("<h1>Einführung</h1>")
            .doesNotContain("Die Prüfung wurde angelegt.")
        listOf("sfischer", "amueller").forEach {
            val other = loggedIn(it)
            val foreign = other.get(url)
            val missing = other.get("/pruefung?semester=2026-WS&id=missing")
            assertThat(foreign.statusCode()).isEqualTo(404)
            assertThat(missing.statusCode()).isEqualTo(404)
            assertThat(withoutToken(foreign)).isEqualTo(withoutToken(missing))
            assertThat(foreign.body()).doesNotContain("Einführung")
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = ["", "?semester=2026-WS", "?id=1", "?semester=x&id=1", "?semester=2026-WS&id="],
    )
    fun `an incomplete URL leads to no Pruefung`(query: String) {
        assertThat(client.get("/pruefung$query").statusCode()).isEqualTo(404)
    }

    // ---------- Protection ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text and names are neither in the URL nor in the log`(
        output: CapturedOutput,
    ) {
        val html = "<script>x</script>"
        sql("UPDATE benutzer SET nachname = '$html' WHERE kennung = 'tfischer'")
        val fields = valid.with("name", html).with("id", html)

        val response = create(fields)
        val pages =
            listOf(
                client.get(response.location!!),
                create(fields + ("prueferSuche" to html)),
                post(listOf(SEARCH, "prueferSuche" to "thomas")),
            )

        assertThat(pages).allSatisfy {
            assertThat(it.body()).contains("&lt;script&gt;x").doesNotContain("<script>x")
        }
        val url = create(valid).location!!
        assertThat(url).doesNotContain("Einf", "Fischer")
        assertThat(output.all).doesNotContain("Einführung", "Fischer")
    }

    private fun assertRejected(
        fields: List<Pair<String, String>>,
        vararg texts: String,
    ) {
        val response = create(fields)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains("Die Prüfung wurde nicht angelegt", *texts)
        assertThat(data()).allMatch { it.isEmpty() }
    }

    private fun create(fields: List<Pair<String, String>>) = post(fields + CREATE)

    private fun post(fields: List<Pair<String, String>>): HttpResponse<String> =
        client.post(FORM, *(fields + client.csrf("/")).toTypedArray())

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private fun List<Pair<String, String>>.with(
        name: String,
        value: String,
    ) = filterNot { it.first == name } + (name to value)

    /** Everything that creating a Pruefung can change. */
    private fun data(): List<List<String>> =
        listOf("events", "pruefung", "pruefung_pruefer", "pruefung_studiengang")
            .map { rows("SELECT * FROM $it ORDER BY 1, 2, 3") }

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

    /** Changes the Benutzerdatenbank, which the application itself must not do. */
    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private companion object {
        val database = TestDatabase().ready()
        val server = startServer(database, clock = TestClock())
        val repository = JooqPruefungRepository(database.asApplication(), Clock.systemUTC())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
