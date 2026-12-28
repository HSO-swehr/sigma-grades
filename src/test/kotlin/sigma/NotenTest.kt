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
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAbschlussAufgehoben
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private const val NOTEN = "/noten"
private const val LINK = "<a href=\"/noten\">Meine Noten</a>"
private const val EMPTY =
    "<p>Für Sie gibt es hier noch keine Noten. Eine Note erscheint, sobald die Bewertungen der " +
        "Prüfung abgeschlossen sind.</p>"
private const val HEADERS = "Prüfung|Bewertung"
private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")

/** The Pruefer is tfischer. */
private val KLAUSUR = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
private const val KLAUSUR_NAMEN = "Einführung in die Informatik, Informatik 1"

/**
 * The page on which students see their Bewertungen (user story U11), with the complete server. The
 * student amueller has the Matrikelnummer 100001, rlefevre has 100002.
 */
class NotenTest {
    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
    }

    // ---------- Only the own ones, and only after the Abschluss ----------

    @Test
    fun `two students see nothing before the Abschluss and exactly the own Note after it`() {
        write(1, PruefungsblockAngelegt(KLAUSUR))
        val pruefer = loggedIn("tfischer")
        val anna = loggedIn("amueller")
        val rene = loggedIn("rlefevre")
        // Has no Bewertung.
        val karl = loggedIn("ksschulz")
        val nothing = main(karl.get(NOTEN))
        assertThat(nothing).contains("<h1>Meine Noten</h1>", EMPTY).doesNotContain("<table")

        val file =
            bewertungen(
                listOf(100001, "Anna", "Müller", "1,3"),
                listOf(100002, "René", "Lefèvre", "krank"),
            )
        val preview = pruefer.uploadBewertungen(pruefungsblockId(1), file)
        assertThat(pruefer.saveBewertungen(pruefungsblockId(1), preview).statusCode())
            .isEqualTo(303)
        // The page does not even tell that there is a Bewertung.
        listOf(anna, rene).forEach { assertThat(main(it.get(NOTEN))).isEqualTo(nothing) }

        val confirmation = "/pruefungsblock/${pruefungsblockId(1)}/abschliessen"
        val closed = pruefer.post(confirmation, pruefer.csrf("/"), "version" to "3")
        assertThat(closed.statusCode()).isEqualTo(303)

        assertThat(main(anna.get(NOTEN)))
            .contains("<h1>Meine Noten</h1>", "Wintersemester 2026/27</caption>")
            .doesNotContain(EMPTY, "Lefèvre", "100002", "krank")
        assertThat(noten(anna)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|1,3")
        assertThat(main(rene.get(NOTEN))).doesNotContain("Müller", "100001", "1,3")
        assertThat(noten(rene)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|krank")
        assertThat(main(karl.get(NOTEN))).isEqualTo(nothing)
    }

    /** Architecture, section 8.5: the Matrikelnummer is the one of the Sitzung. */
    @Test
    fun `a Matrikelnummer in the request has no effect`() {
        create(1, entered("100001", Bewertung.NOTE_1_3), entered("100002", Bewertung.NOTE_5_0))
        val anna = loggedIn("amueller")
        val expected = main(anna.get(NOTEN))
        assertThat(expected).contains("1,3").doesNotContain("5,0")

        listOf("matrikelnummer=100002", "kennung=rlefevre", "benutzer=rlefevre&student=100002")
            .forEach { assertThat(main(anna.get("$NOTEN?$it"))).isEqualTo(expected) }
        // Already at the login, as a header with every request, and as another cookie.
        val headers = mapOf("Matrikelnummer" to "100002", "X-Matrikelnummer" to "100002")
        val prepared = TestClient(server.url(), headers)
        val login =
            prepared.post(
                "/login",
                "kennung" to "amueller",
                "passwort" to TEST_PASSWORD,
                "matrikelnummer" to "100002",
            )
        assertThat(login.statusCode()).isEqualTo(303)
        prepared.cookie += "; matrikelnummer=100002"
        assertThat(main(prepared.get(NOTEN))).isEqualTo(expected)
        // There is no form and no page of a single person.
        listOf(
            anna.post(NOTEN, anna.csrf("/"), "matrikelnummer" to "100002"),
            anna.get("$NOTEN/100002"),
        ).forEach {
            assertThat(it.statusCode()).isIn(404, 405)
            assertThat(it.body()).doesNotContain("<table", "5,0")
        }
        assertThat(main(anna.get(NOTEN))).isEqualTo(expected)
    }

    /** Requirements, section 6.2. */
    @Test
    fun `a student who has left the university still sees the Noten`() {
        create(1, entered("100001", Bewertung.NOTE_1_3))
        val anna = loggedIn("amueller")
        sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'")

        listOf(anna, loggedIn("amueller")).forEach {
            assertThat(noten(it)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|1,3")
        }
    }

    @Test
    fun `every correction and a revoked Abschluss apply to the next request`() {
        val old = Bewertung.NOTE_1_3
        val new = Bewertung.NOTE_2_7
        create(1, entered("100001", old), entered("100002", Bewertung.KRANK))
        val anna = loggedIn("amueller")
        val rene = loggedIn("rlefevre")
        assertThat(noten(anna)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|1,3")

        write(1, BewertungGeaendert(matrikelnummer("100001"), old, new))
        assertThat(noten(anna)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|2,7")

        write(1, BewertungGeloescht(matrikelnummer("100001"), new))
        assertThat(main(anna.get(NOTEN))).contains(EMPTY).doesNotContain("<table", "2,7")
        assertThat(noten(rene)).containsExactly(HEADERS, "$KLAUSUR_NAMEN 01.02.2027|krank")

        write(1, PruefungsblockAbschlussAufgehoben)
        assertThat(main(rene.get(NOTEN))).contains(EMPTY).doesNotContain("<table", "krank")
    }

    // ---------- What the page shows ----------

    @Test
    fun `there is a table for each Semester, the newest one first`() {
        fun note(
            number: Int,
            datum: String,
            beginn: Int,
            namen: String,
        ) = write(
            number,
            PruefungsblockAngelegt(
                KLAUSUR.copy(
                    datum = LocalDate.parse(datum),
                    beginn = LocalTime.of(beginn, 0),
                    namen = namen.split("|"),
                ),
            ),
            entered("100001", Bewertung.NOTE_2_0),
            PruefungsblockAbgeschlossen(1),
        )
        note(1, "2027-02-28", 8, "Statistik")
        note(2, "2027-01-20", 10, "Zoologie")
        note(3, "2027-01-20", 10, "Ökologie|Algebra")
        note(4, "2027-01-20", 8, "Physik")
        note(5, "2027-03-01", 8, "Hydrologie")
        // The lists of the other Rollen do not offer these two Semester.
        note(6, "2024-02-29", 8, "Compilerbau")
        note(7, "2030-07-01", 8, "Raumfahrt")
        // A typing error that the form accepts. Its Semester begins before the year 1000.
        note(8, "1000-01-15", 8, "Geschichte")

        val anna = loggedIn("amueller")
        val html = main(anna.get(NOTEN))

        val captions = Regex("<caption id=\"([^\"]+)\">([^<]+)</caption>").findAll(html).toList()
        assertThat(captions.map { it.groupValues[2] }).containsExactly(
            "Sommersemester 2030",
            "Sommersemester 2027",
            "Wintersemester 2026/27",
            "Wintersemester 2023/24",
            "Wintersemester 999/00",
        )
        // Every caption names the region of its table.
        val regions = Regex("role=\"region\" aria-labelledby=\"([^\"]+)\" tabindex=\"0\"")
        assertThat(regions.findAll(html).map { it.groupValues[1] }.toList())
            .isEqualTo(captions.map { it.groupValues[1] })
            .doesNotHaveDuplicates()
        assertThat(noten(anna)).containsExactly(
            HEADERS,
            "Raumfahrt 01.07.2030|2,0",
            HEADERS,
            "Hydrologie 01.03.2027|2,0",
            HEADERS,
            "Physik 20.01.2027|2,0",
            "Ökologie, Algebra 20.01.2027|2,0",
            "Zoologie 20.01.2027|2,0",
            "Statistik 28.02.2027|2,0",
            HEADERS,
            "Compilerbau 29.02.2024|2,0",
            HEADERS,
            "Geschichte 15.01.1000|2,0",
        )
    }

    /** Requirements, section 5. */
    @Test
    fun `every Bewertung has the notation of the requirements`() {
        val benotet =
            "1,0;1,3;1,7;2,0;2,3;2,7;3,0;3,3;3,7;4,0;4,3;4,7;5,0;krank;fehlt;taeuschung"
        val unbenotet = "bestanden;nicht bestanden;krank;fehlt;taeuschung"
        val expected =
            benotet.split(";").map { BewertungArt.BENOTET to it } +
                unbenotet.split(";").map { BewertungArt.UNBENOTET to it }
        expected.forEachIndexed { index, (art, notation) ->
            val datum = LocalDate.of(2027, 1, 1).plusDays(index.toLong())
            write(
                index + 1,
                PruefungsblockAngelegt(KLAUSUR.copy(datum = datum, art = art)),
                entered("100001", Bewertung.of(notation)!!),
                PruefungsblockAbgeschlossen(1),
            )
        }

        assertThat(noten(loggedIn("amueller")).drop(1).map { it.substringAfter("|") })
            .isEqualTo(expected.map { it.second })
    }

    @Test
    fun `the page tells nothing else about the Pruefungsblock`() {
        create(1, entered("100001", Bewertung.NOTE_1_3))

        assertThat(main(loggedIn("amueller").get(NOTEN))).doesNotContain(
            "08:00",
            "Fischer",
            "tfischer",
            "AI-B",
            "WIN-B",
            "benotet",
            "abgeschlossen",
            "${pruefungsblockId(1)}",
            "/pruefungsblock",
        )
    }

    // ---------- Permissions and protection ----------

    /** Also the Pruefer of the Pruefungsblock, who sees its Bewertungen elsewhere. */
    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "sfischer", "uhoffmann"])
    fun `for everybody else the page is an unknown address`(kennung: String) {
        create(1, entered("100001", Bewertung.NOTE_1_3))
        val benutzer = loggedIn(kennung)

        listOf(NOTEN, "$NOTEN?matrikelnummer=100001").forEach {
            val response = benutzer.get(it)

            assertThat(response.statusCode()).isEqualTo(404)
            assertThat(withoutToken(response))
                .contains("Diese Seite gibt es nicht.")
                .isEqualTo(withoutToken(benutzer.get("/gibt-es-nicht")))
        }
    }

    @Test
    fun `without a login the page leads to the login and back`() {
        val client = TestClient(server.url())

        val response = client.get(NOTEN)

        assertThat(response.statusCode()).isIn(302, 303)
        assertThat(response.location).isEqualTo("/login?ziel=%2Fnoten")
        assertThat(client.login("amueller", target = NOTEN).location).isEqualTo(NOTEN)
    }

    /** The Rolle is read with every request (ADR 10). */
    @ParameterizedTest
    @CsvSource(
        "'rolle = NULL, matrikelnummer = NULL', /login?meldung=zugang",
        "'rolle = ''pruefer'', matrikelnummer = NULL', /login?meldung=matrikelnummer",
        "matrikelnummer = '999999', /login?meldung=matrikelnummer",
    )
    fun `whoever is not the same student any more sees no Note`(
        change: String,
        location: String,
    ) {
        create(1, entered("100001", Bewertung.NOTE_1_3))
        val anna = loggedIn("amueller")
        assertThat(noten(anna)).hasSize(2)
        sql(
            "UPDATE benutzer SET studiengang = NULL, fachsemester = NULL WHERE kennung = " +
                "'amueller'",
        )
        sql("UPDATE benutzer SET $change WHERE kennung = 'amueller'")

        val response = anna.get(NOTEN)

        assertThat(response.location).isEqualTo("$location&ziel=%2Fnoten")
        assertThat(response.body()).doesNotContain("1,3", "Informatik")
    }

    @Test
    fun `only the navigation of a student links to the page`() {
        assertThat(loggedIn("amueller").get("/gibt-es-nicht").body()).contains(LINK)
        listOf("tfischer", "uhoffmann").forEach {
            assertThat(loggedIn(it).firstPage().body()).doesNotContain(NOTEN, "Meine Noten")
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text, and the page changes and logs nothing`(output: CapturedOutput) {
        val geheim = KLAUSUR.copy(namen = listOf("Geheim<script>x</script>", "A & B"))
        val note = entered("100001", Bewertung.TAEUSCHUNG)
        write(1, PruefungsblockAngelegt(geheim), note, PruefungsblockAbgeschlossen(1))
        val anna = loggedIn("amueller")
        val before = data()

        val html = main(anna.get(NOTEN))

        assertThat(html)
            .contains("Geheim&lt;script&gt;x&lt;/script&gt;, A &amp; B", "taeuschung")
            .doesNotContain("<script>")
        assertThat(html).doesNotContain("href", "action", "src")
        assertThat(data()).isEqualTo(before)
        assertThat(output.all).doesNotContain("Geheim", "100001", "taeuschung", "Müller")
    }

    @ParameterizedTest
    @CsvSource(
        // A value that nobody can have stored, and a failure of the database.
        "UPDATE bewertung SET bewertung = '1,4', SELECT 1",
        "ALTER TABLE bewertung RENAME geloescht TO x, ALTER TABLE bewertung RENAME x TO geloescht",
        quoteCharacter = '"',
        delimiterString = ", ",
    )
    @ExtendWith(OutputCaptureExtension::class)
    fun `an error reveals nothing, neither on the page nor in the log`(
        damage: String,
        repair: String,
        output: CapturedOutput,
    ) {
        create(1, entered("100001", Bewertung.TAEUSCHUNG))
        val anna = loggedIn("amueller")
        sql(damage)

        val response =
            try {
                anna.get(NOTEN)
            } finally {
                sql(repair)
            }

        assertThat(response.statusCode()).isEqualTo(500)
        assertThat(response.body())
            .contains("Technischer Fehler")
            .doesNotContain("Informatik", "1,4", "taeuschung", "100001")
        assertThat(output.all)
            .contains("Exception")
            .doesNotContain("Informatik", "1,4", "taeuschung", "100001", "Müller")
    }

    // ---------- Helpers ----------

    /** An abgeschlossener Pruefungsblock with the Stammdaten of the [KLAUSUR]. */
    private fun create(
        number: Int,
        vararg bewertungen: BewertungEingetragen,
    ) = write(
        number,
        PruefungsblockAngelegt(KLAUSUR),
        *bewertungen,
        PruefungsblockAbgeschlossen(bewertungen.size),
    )

    private fun entered(
        matrikelnummer: String,
        bewertung: Bewertung,
    ) = BewertungEingetragen(matrikelnummer(matrikelnummer), bewertung)

    private fun write(
        number: Int,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome =
            repository.change(pruefungsblockId(number), BY_HAND) {
                ActionOutcome.Accepted(events.toList())
            }
        check(outcome is ActionOutcome.Accepted)
    }

    /** The rows of all tables, with a space between the names and the Datum. */
    private fun noten(client: TestClient): List<String> {
        val html = client.get(NOTEN).body()
        return tableRows(html.replace("<br><small>", " ").replace("</small>", ""))
    }

    /** Without the parts of the layout, which contain the name of the Benutzer. */
    private fun main(response: HttpResponse<String>): String {
        assertThat(response.statusCode()).isEqualTo(200)
        return response.body().substringAfter("<main ").substringBefore("</main>")
    }

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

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
