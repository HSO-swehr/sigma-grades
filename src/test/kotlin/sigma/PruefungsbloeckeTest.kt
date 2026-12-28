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
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEntfernt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.net.URLEncoder
import java.net.http.HttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

private const val LISTE = "/pruefungsbloecke"
private const val PAGE = "/pruefungsblock/"
private val VORGANG = Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
private val EINGETRAGEN = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)

/**
 * The list of the Pruefungsbloecke, tested with the complete server. Its current Semester is the
 * Wintersemester 2026/27.
 */
class PruefungsbloeckeTest {
    private lateinit var pruefer: TestClient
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
        pruefer = loggedIn("tfischer")
        pruefungsamt = loggedIn("uhoffmann")
    }

    // ---------- What each Rolle sees ----------

    @Test
    fun `a Pruefer sees exactly the own Pruefungsbloecke of the current Semester`() {
        val first = create(stammdaten("Algebra", "2027-01-20"))
        val namen = "Datenbanksysteme 1|Datenbanken"
        val second =
            create(stammdaten(namen, "2027-02-01", "10:30", "cdupont", "tfischer"), EINGETRAGEN)
        val third =
            create(
                stammdaten("Compilerbau", "2027-02-03", "13:00"),
                EINGETRAGEN,
                PruefungsblockAbgeschlossen(1),
            )
        create(stammdaten("Fremd", pruefer = arrayOf("sfischer")))
        create(stammdaten("Ohne", pruefer = emptyArray()))
        create(stammdaten("Hydrologie", "2026-07-13"))
        val events = rows("SELECT count(*) FROM pruefungsblock_events")

        val html = pruefer.get(LISTE).body()

        assertThat(html).contains(
            "<h1>Meine Prüfungsblöcke</h1>",
            "<caption id=\"liste-titel\">Wintersemester 2026/27: 3 Prüfungsblöcke</caption>",
            "<a href=\"$PAGE$first\">Algebra</a>",
            "<a href=\"$PAGE$second\">Datenbanksysteme 1, Datenbanken</a>",
            "<a href=\"$PAGE$third\">Compilerbau</a>",
        )
        assertThat(headers(html))
            .containsExactly("Datum", "Beginn", "Namen", "Prüfer*innen", "Zustand")
        assertThat(tableRows(html)).containsExactly(
            "20.01.2027|08:00 Uhr|Algebra|Thomas Fischer (tfischer)|ohne Bewertungen",
            "01.02.2027|10:30 Uhr|Datenbanksysteme 1, Datenbanken|" +
                "Chloé Dupont-Lang (cdupont) Thomas Fischer (tfischer)|Bewertungen eingetragen",
            "03.02.2027|13:00 Uhr|Compilerbau|Thomas Fischer (tfischer)|abgeschlossen",
        )
        assertThat(html).doesNotContain("Fremd", "Ohne", "Hydrologie", "Sabine")
        // Showing a list changes nothing.
        assertThat(rows("SELECT count(*) FROM pruefungsblock_events")).isEqualTo(events)
    }

    @Test
    fun `the Pruefungsamt sees all Pruefungsbloecke of the Semester`() {
        create(stammdaten("Algebra", "2027-01-20"))
        create(stammdaten("Fremd", pruefer = arrayOf("sfischer")))
        create(stammdaten("Ohne", "2027-02-10", pruefer = emptyArray()))
        create(stammdaten("Hydrologie", "2026-07-13"))

        val html = pruefungsamt.get(LISTE).body()

        assertThat(html).contains(
            "<h1>Prüfungsblöcke</h1>",
            "<caption id=\"liste-titel\">Wintersemester 2026/27: 3 Prüfungsblöcke</caption>",
        )
        assertThat(tableRows(html)).containsExactly(
            "20.01.2027|08:00 Uhr|Algebra|Thomas Fischer (tfischer)|ohne Bewertungen",
            "01.02.2027|08:00 Uhr|Fremd|Sabine Fischer (sfischer)|ohne Bewertungen",
            "10.02.2027|08:00 Uhr|Ohne|keine zugeordnet|ohne Bewertungen",
        )
        assertThat(html).doesNotContain("Hydrologie", "Meine Prüfungsblöcke")
    }

    @Test
    fun `one Pruefungsblock is counted in the singular`() {
        create(stammdaten("Algebra"))

        assertThat(pruefer.get(LISTE).body())
            .contains("Wintersemester 2026/27: 1 Prüfungsblock</caption>")
    }

    /** Students see their Bewertungen, never a list of Pruefungsbloecke (requirements 2.2). */
    @ParameterizedTest
    @ValueSource(strings = [LISTE, "$LISTE?semester=2026-WS", "$LISTE?semester=2026-SS"])
    fun `for a student the list answers exactly like an unknown address`(url: String) {
        create(stammdaten("Algebra"))
        val student = loggedIn("amueller")
        val unknown = student.get("/gibt-es-nicht")

        val response = student.get(url)

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(unknown.body()).contains("Diese Seite gibt es nicht.")
        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(withoutToken(response)).isEqualTo(withoutToken(unknown))
        assertThat(response.body()).doesNotContain("Algebra", "Semester")
    }

    @Test
    fun `the navigation links to the list with the name that fits the Rolle`() {
        val forPruefer = pruefer.get("/gibt-es-nicht").body()
        val forPruefungsamt = pruefungsamt.get("/gibt-es-nicht").body()

        assertThat(forPruefer)
            .contains("<a href=\"$LISTE\">Meine Prüfungsblöcke</a>")
            .doesNotContain(">Prüfungsblöcke</a>")
        assertThat(forPruefungsamt)
            .contains("<a href=\"$LISTE\">Prüfungsblöcke</a>")
            .doesNotContain("Meine Prüfungsblöcke")
        assertThat(loggedIn("amueller").firstPage().body())
            .doesNotContain(LISTE, "Prüfungsblöcke")
    }

    // ---------- Semester ----------

    @Test
    fun `offers the previous, the current and the next Semester and shows the current one`() {
        create(stammdaten("Sommer davor", "2026-07-13"))
        create(stammdaten("Winter", "2027-02-01"))
        create(stammdaten("Sommer danach", "2027-07-12"))

        val html = pruefer.get(LISTE).body()

        assertThat(options(html)).containsExactly(
            "<option value=\"2026-SS\">Sommersemester 2026</option>",
            "<option value=\"2026-WS\" selected>Wintersemester 2026/27 (aktuelles Semester)" +
                "</option>",
            "<option value=\"2027-SS\">Sommersemester 2027</option>",
        )
        assertThat(html).contains("<form method=\"get\" action=\"$LISTE\">", ">Anzeigen</button>")
        assertThat(names(html)).containsExactly("Winter")
    }

    @ParameterizedTest
    @CsvSource(
        "2026-SS, Sommersemester 2026, Sommer davor",
        "2026-WS, Wintersemester 2026/27, Winter",
        "2027-SS, Sommersemester 2027, Sommer danach",
    )
    fun `shows the Pruefungsbloecke of the selected Semester`(
        semester: String,
        text: String,
        name: String,
    ) {
        create(stammdaten("Sommer davor", "2026-07-13"))
        create(stammdaten("Winter", "2027-02-01"))
        create(stammdaten("Sommer danach", "2027-07-12"))

        listOf(pruefer, pruefungsamt).forEach {
            val html = it.get("$LISTE?semester=$semester").body()

            assertThat(options(html).single { option -> "selected" in option })
                .startsWith("<option value=\"$semester\" selected>$text")
            assertThat(html).contains("$text: 1 Prüfungsblock</caption>")
            assertThat(names(html)).containsExactly(name)
        }
    }

    /** The Datum decides, on the first and on the last day of a Semester (requirements 4.1). */
    @Test
    fun `a Semester reaches from its first to its last day`() {
        create(stammdaten("Letzter Tag im Winter davor", "2026-02-28"))
        create(stammdaten("Erster Tag im Sommer", "2026-03-01"))
        create(stammdaten("Letzter Tag im Sommer", "2026-08-31"))
        create(stammdaten("Erster Tag im Winter", "2026-09-01"))
        create(stammdaten("Letzter Tag im Winter", "2027-02-28"))
        create(stammdaten("Erster Tag im Sommer danach", "2027-03-01"))
        create(stammdaten("Letzter Tag im Sommer danach", "2027-08-31"))
        create(stammdaten("Erster Tag im Winter danach", "2027-09-01"))

        assertThat(names(pruefer.get("$LISTE?semester=2026-SS").body()))
            .containsExactly("Erster Tag im Sommer", "Letzter Tag im Sommer")
        assertThat(names(pruefer.get("$LISTE?semester=2026-WS").body()))
            .containsExactly("Erster Tag im Winter", "Letzter Tag im Winter")
        assertThat(names(pruefer.get("$LISTE?semester=2027-SS").body()))
            .containsExactly("Erster Tag im Sommer danach", "Letzter Tag im Sommer danach")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "2025-WS",
            "2027-WS",
            "",
            "2026-ws",
            "WS%202026",
            "alle",
            "2026-SS&semester=2027-SS",
            "%3Cscript%3Ex%3C%2Fscript%3E",
        ],
    )
    fun `every other value shows the current Semester and is not shown itself`(value: String) {
        create(stammdaten("Sommer davor", "2026-07-13"))
        create(stammdaten("Winter", "2027-02-01"))
        create(stammdaten("Winter davor", "2026-02-02"))
        create(stammdaten("Winter danach", "2027-10-01"))

        listOf(pruefer, pruefungsamt).forEach {
            val response = it.get("$LISTE?semester=$value")

            assertThat(response.statusCode()).isEqualTo(200)
            assertThat(options(response.body()).single { option -> "selected" in option })
                .startsWith("<option value=\"2026-WS\" selected>")
            assertThat(names(response.body())).containsExactly("Winter")
            assertThat(response.body()).doesNotContain("<script>x")
        }
    }

    @Test
    fun `the list of a Semester opens after the login`() {
        create(stammdaten("Sommer davor", "2026-07-13"))
        val url = "$LISTE?semester=2026-SS"
        val client = TestClient(server.url())

        val redirect = client.get(url)
        val login = client.login("tfischer", target = url)

        assertThat(redirect.statusCode()).isEqualTo(302)
        assertThat(redirect.location).isEqualTo(loginWith(url))
        assertThat(login.statusCode()).isEqualTo(303)
        assertThat(login.location).isEqualTo(url)
        assertThat(names(client.get(url).body())).containsExactly("Sommer davor")
    }

    @Test
    fun `an empty list says so instead of showing a table`() {
        create(stammdaten("Fremd", pruefer = arrayOf("sfischer")))

        val own = pruefer.get(LISTE).body()
        val next = pruefer.get("$LISTE?semester=2027-SS").body()
        val all = pruefungsamt.get("$LISTE?semester=2026-SS").body()

        assertThat(own)
            .contains("<p>Im Wintersemester 2026/27 sind Ihnen keine Prüfungsblöcke zugeordnet.")
        assertThat(next)
            .contains("<p>Im Sommersemester 2027 sind Ihnen keine Prüfungsblöcke zugeordnet.</p>")
        assertThat(all).contains("<p>Im Sommersemester 2026 gibt es keine Prüfungsblöcke.</p>")
        assertThat(listOf(own, next, all)).allSatisfy { assertThat(it).doesNotContain("<table") }
        // The form of the Pruefungsamt has more fields, see PruefungsbloeckeAuswahlTest.
        assertThat(listOf(own, next)).allSatisfy { assertThat(options(it)).hasSize(3) }
        assertThat(pruefungsamt.get(LISTE).body()).contains("<table").doesNotContain("keine Prüf")
    }

    @Test
    fun `a Pruefer who is missing in the Benutzerverzeichnis appears with the Kennung`() {
        create(stammdaten("Algebra", pruefer = arrayOf("tfischer", "gwagner", "nobody")))
        sql("DELETE FROM benutzer WHERE kennung = 'gwagner'")

        assertThat(tableRows(pruefer.get(LISTE).body())).containsExactly(
            "01.02.2027|08:00 Uhr|Algebra|gwagner nobody Thomas Fischer (tfischer)|" +
                "ohne Bewertungen",
        )
    }

    // ---------- Outside of the lists (requirements 4.5) ----------

    @ParameterizedTest
    @ValueSource(strings = ["2026-02-28", "2019-01-15", "2027-09-01", "2031-05-06"])
    fun `a Pruefungsblock outside the three Semester is in no list but opens by its address`(
        datum: String,
    ) {
        val id = create(stammdaten("Theoretische Informatik", datum))
        val url = "$PAGE$id"

        listOf(
            pruefer to "Meine Prüfungsblöcke",
            pruefungsamt to "Prüfungsblöcke",
        ).forEach { (client, title) ->
            listOf(LISTE, "$LISTE?semester=2026-SS", "$LISTE?semester=2027-SS").forEach {
                assertThat(client.get(it).body()).doesNotContain("Theoretische Informatik", url)
            }
            assertThat(client.get(url).body())
                .contains("<h1>Theoretische Informatik</h1>")
                // The list without a Semester shows the current one.
                .contains(backLink(LISTE, title))
        }
        // A saved link also works when the Sitzung has ended.
        val later = TestClient(server.url())
        assertThat(later.get(url).location).isEqualTo(loginWith(url))
        assertThat(later.login("tfischer", target = url).location).isEqualTo(url)
        assertThat(later.get(url).body()).contains("<h1>Theoretische Informatik</h1>")
    }

    @ParameterizedTest
    @CsvSource(
        "2026-07-13, 2026-SS",
        "2026-09-01, 2026-WS",
        "2027-02-28, 2026-WS",
        "2027-08-31, 2027-SS",
    )
    fun `the page of a Pruefungsblock leads to the list of its Semester`(
        datum: String,
        semester: String,
    ) {
        val id = create(stammdaten("Algebra", datum))

        val html = pruefer.get("$PAGE$id").body()

        assertThat(html)
            .contains(backLink("$LISTE?semester=$semester", "Meine Prüfungsblöcke"))
        assertThat(names(pruefer.get("$LISTE?semester=$semester").body()))
            .containsExactly("Algebra")
    }

    // ---------- Permissions ----------

    /**
     * Opening its page is the only action of this story that names a Pruefungsblock. Nobody can
     * find out which ones exist (architecture, section 8.5).
     */
    @ParameterizedTest
    @ValueSource(strings = ["sfischer", "amueller"])
    fun `a foreign, a removed and an unknown Pruefungsblock get the same answer`(kennung: String) {
        val current = create(stammdaten("Algebra"))
        val outside = create(stammdaten("Theoretische Informatik", "2026-02-02"))
        val withoutPruefer = create(stammdaten("Ohne", pruefer = emptyArray()))
        val own = stammdaten("Entfernt", pruefer = arrayOf(kennung))
        val removed = create(own, PruefungsblockEntfernt(own))
        val other = loggedIn(kennung)
        val unknown = other.get("$PAGE${pruefungsblockId(99)}")

        val answers =
            listOf(current, outside, withoutPruefer, removed).map { other.get("$PAGE$it") }

        assertThat(unknown.statusCode()).isEqualTo(404)
        assertThat(unknown.body()).contains("Diese Seite gibt es nicht.")
        assertThat(answers).allSatisfy {
            assertThat(it.statusCode()).isEqualTo(404)
            assertThat(withoutToken(it)).isEqualTo(withoutToken(unknown))
        }
        // The lists do not reveal them either.
        listOf(LISTE, "$LISTE?semester=2026-SS", "$LISTE?semester=2027-SS").forEach {
            assertThat(other.get(it).body())
                .doesNotContain("Algebra", "Theoretische", "Ohne", "Entfernt")
                .doesNotContain("$current", "$outside", "$withoutPruefer", "$removed")
        }
    }

    @Test
    fun `a removed Pruefungsblock is in no list`() {
        val stammdaten = stammdaten("Entfernt")
        val id = create(stammdaten)
        assertThat(names(pruefer.get(LISTE).body())).containsExactly("Entfernt")

        change(id, PruefungsblockEntfernt(stammdaten))

        listOf(pruefer, pruefungsamt).forEach {
            assertThat(it.get(LISTE).body()).doesNotContain("Entfernt", "$id")
            assertThat(it.get("$PAGE$id").statusCode()).isEqualTo(404)
        }
    }

    /** The assignment is read for every request (ADR 10). */
    @Test
    fun `a Pruefer who is removed from a Pruefungsblock loses it at the next request`() {
        val both = stammdaten("Algebra", pruefer = arrayOf("tfischer", "sfischer"))
        val id = create(both)
        val unknown = pruefer.get("$PAGE${pruefungsblockId(99)}")
        assertThat(names(pruefer.get(LISTE).body())).containsExactly("Algebra")
        assertThat(pruefer.get("$PAGE$id").statusCode()).isEqualTo(200)

        val one = stammdaten("Algebra", pruefer = arrayOf("sfischer"))
        change(id, PruefungsblockStammdatenGeaendert(both, one))

        assertThat(pruefer.get(LISTE).body()).doesNotContain("Algebra", "$id")
        assertThat(withoutToken(pruefer.get("$PAGE$id"))).isEqualTo(withoutToken(unknown))
        assertThat(names(loggedIn("sfischer").get(LISTE).body())).containsExactly("Algebra")
    }

    @Test
    fun `a new Rolle takes effect at the next request`() {
        create(stammdaten("Algebra"))
        create(stammdaten("Fremd", pruefer = arrayOf("sfischer")))
        assertThat(names(pruefer.get(LISTE).body())).containsExactly("Algebra")

        sql("UPDATE benutzer SET rolle = 'pruefungsamt' WHERE kennung = 'tfischer'")
        assertThat(names(pruefer.get(LISTE).body())).containsExactly("Algebra", "Fremd")

        sql("UPDATE benutzer SET rolle = NULL WHERE kennung = 'tfischer'")
        val response = pruefer.get(LISTE)
        assertThat(response.statusCode()).isEqualTo(302)
        assertThat(response.location).startsWith("/login?meldung=zugang")
        assertThat(response.body()).doesNotContain("Algebra")
    }

    // ---------- Actions ----------

    @Test
    fun `a Pruefungsblock offers the next step first and what deletes something last`() {
        val upload = "gefuellt|hochladen|Bewertungen hochladen"
        val uploadAgain = "umriss|hochladen|Bewertungen hochladen"
        val close = "gefuellt|abschliessen|Prüfungsblock abschließen"
        val add = "umriss|bewertung-hinzufuegen|Bewertung hinzufügen"
        val revoke = "umriss|abschluss-aufheben|Abschluss aufheben"
        val change = "umriss|aendern|Prüfungsblock ändern"
        val delete = "umriss rot|bewertungen-loeschen|Alle Bewertungen löschen"
        val remove = "umriss rot|entfernen|Prüfungsblock entfernen"

        val empty = create(stammdaten("Algebra"))
        assertThat(actions(pruefer, empty)).containsExactly(upload)
        assertThat(actions(pruefungsamt, empty)).containsExactly(upload, change, remove)

        val entered = create(stammdaten("Algebra"), EINGETRAGEN)
        assertThat(actions(pruefer, entered)).containsExactly(close, uploadAgain, delete)
        assertThat(actions(pruefungsamt, entered))
            .containsExactly(close, uploadAgain, change, delete, remove)

        val closed =
            create(stammdaten("Algebra"), EINGETRAGEN, PruefungsblockAbgeschlossen(1))
        assertThat(actions(pruefer, closed)).isEmpty()
        assertThat(actions(pruefungsamt, closed)).containsExactly(add, revoke, change, remove)
    }

    @Test
    fun `the list offers actions only to the Pruefungsamt`() {
        assertThat(actions(pruefungsamt.get(LISTE).body())).containsExactly(
            "gefuellt|${PAGE}anlegen|Prüfungsblock anlegen",
            "umriss|$LISTE/importieren|Liste importieren",
        )
        assertThat(actions(pruefer.get(LISTE).body())).isEmpty()
    }

    // ---------- Protection ----------

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML appears as text and names are neither in an address nor in the log`(
        output: CapturedOutput,
    ) {
        sql("UPDATE benutzer SET nachname = '<b>Fischer</b>' WHERE kennung = 'tfischer'")
        val id = create(stammdaten("<script>x</script>|Einführung"))

        val html = pruefungsamt.get(LISTE).body()
        pruefer.get(LISTE)
        pruefer.get("$LISTE?semester=Einf%C3%BChrung")

        assertThat(html)
            .contains("&lt;script&gt;x&lt;/script&gt;, Einführung", "&lt;b&gt;Fischer&lt;/b&gt;")
            .doesNotContain("<script>x", "<b>Fischer")
        // The addresses of the page contain nothing but an ID (architecture, section 8.7).
        val addresses =
            Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }
        assertThat(addresses.filterNot { it.matches(Regex(FRAME_ADDRESS)) }.toSet())
            .containsExactlyInAnyOrder(
                "$PAGE$id",
                "${PAGE}anlegen",
                "$LISTE/importieren",
                "/assets/htmx.min.js",
                "/assets/liste.js",
                "/assets/suche.js",
            )
        assertThat(output.all).doesNotContain("Einführung", "Fischer", "<script>")
    }

    // ---------- Helpers ----------

    private fun stammdaten(
        namen: String,
        datum: String = "2027-02-01",
        beginn: String = "08:00",
        vararg pruefer: String = arrayOf("tfischer"),
    ): PruefungsblockStammdaten =
        STAMMDATEN.copy(
            datum = LocalDate.parse(datum),
            beginn = LocalTime.parse(beginn),
            namen = namen.split("|"),
            pruefer = pruefer.map(::kennung).toSet(),
        )

    /** Writes the events like the application, which no page of this story can do yet. */
    private fun create(
        stammdaten: PruefungsblockStammdaten,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockId {
        val id = pruefungsblockId(++created)
        change(id, PruefungsblockAngelegt(stammdaten), *events)
        return id
    }

    private fun change(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val outcome = repository.change(id, VORGANG) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    /** The look, the address and the text of every link to an action. */
    private fun actions(html: String): List<String> =
        Regex("<li class=\"([^\"]*)\"><a href=\"([^\"]*)\">([^<]*)</a></li>")
            .findAll(html)
            .map { it.groupValues.drop(1).joinToString("|") }
            .toList()

    private fun actions(
        client: TestClient,
        id: PruefungsblockId,
    ) = actions(client.get("$PAGE$id").body()).map { it.replace("$PAGE$id/", "") }

    private fun headers(html: String): List<String> =
        Regex("<th scope=\"col\">([^<]*)</th>").findAll(html).map { it.groupValues[1] }.toList()

    /** The cells of every row of the list, without markup and separated by "|". */
    private fun tableRows(html: String): List<String> =
        Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
            .findAll(html.substringAfter("<tbody>", ""))
            .map { row ->
                Regex("<t[dh][^>]*>(.*?)</t[dh]>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(row.groupValues[1])
                    .joinToString("|") { text(it.groupValues[1]) }
            }.toList()

    /** The names of the Pruefungsbloecke of the list, in its order. */
    private fun names(html: String): List<String> = tableRows(html).map { it.split("|")[2] }

    private fun text(html: String): String =
        html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun options(html: String): List<String> =
        Regex("<option[^>]*>[^<]*</option>").findAll(html).map { it.value }.toList()

    /** Where a request without a Sitzung is sent, so that the [url] opens after the login. */
    private fun loginWith(url: String) = "/login?ziel=" + URLEncoder.encode(url, Charsets.UTF_8)

    /** The token looks different in every response. */
    private fun withoutToken(response: HttpResponse<String>) =
        response.body().replace(Regex("name=\"_csrf\" value=\"[^\"]+\""), "")

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private fun rows(query: String): List<String> =
        database.asApplication().connection.use { connection ->
            connection.createStatement().executeQuery(query).use {
                generateSequence { if (it.next()) it.getString(1) else null }.toList()
            }
        }

    /** Changes the Benutzerdatenbank, which the application itself must not do. */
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
