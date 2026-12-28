package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeaendert
import sigma.domain.BewertungGeloescht
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import java.time.Clock

private val BY_HAND = Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
private val KLAUSUR = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
private val PAGE = "/pruefungsblock/$PRUEFUNGSBLOCK_ID"
private const val HEADERS = "Nachname|Vorname|Matrikelnummer|Bewertung"

/** The Bewertungen on the page of a Pruefungsblock (user story U9), with the complete server. */
class BewertungenAnzeigenTest {
    @BeforeEach
    fun restore() {
        execute(
            database.asMigration(),
            "TRUNCATE pruefungsblock_events, pruefungsblock, pruefungsblock_pruefer, " +
                "pruefungsblock_studiengang, bewertung, benutzer",
        )
        database.withBenutzer()
        write(PruefungsblockAngelegt(KLAUSUR))
    }

    @Test
    fun `the page shows all Bewertungen, sorted by name like German text`() {
        // Two people with the same name, and two with the same Nachname.
        name("amueller", "Ina", "Österle")
        name("rlefevre", "Ina", "Österle")
        name("ksschulz", "Änne", "Osterwald")
        name("mlweber", "Bea", "Osterwald")
        name("jgross", "Uwe", "Zander")
        name("ayildiz", "Udo", "Ähre")
        sql("UPDATE benutzer SET matrikelnummer = '99999' WHERE kennung = 'rlefevre'")
        // Students who have left the university keep their name (requirements, section 6.2).
        sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'mlweber'")
        write(
            entered("100005", Bewertung.NOTE_5_0),
            // Nobody has these two. As a text, the second one would come first.
            entered("888888", Bewertung.KRANK),
            entered("1000000", Bewertung.NOTE_1_0),
            entered("100001", Bewertung.NOTE_1_3),
            entered("99999", Bewertung.FEHLT),
            entered("100004", Bewertung.TAEUSCHUNG),
            entered("100003", Bewertung.NOTE_4_7),
            entered("100006", Bewertung.NOTE_2_0),
            entered("100007", Bewertung.NOTE_3_0),
            // Deleted, and with another value.
            BewertungGeloescht(matrikelnummer("100007"), Bewertung.NOTE_3_0),
            BewertungGeaendert(
                matrikelnummer("100001"),
                Bewertung.NOTE_1_3,
                Bewertung.NOTE_1_7,
            ),
        )

        val pages = listOf("tfischer", "uhoffmann").map { loggedIn(it).get(PAGE).body() }

        pages.forEach {
            assertThat(tableRows(it)).containsExactly(
                HEADERS,
                "Ähre|Udo|100006|2,0",
                "Österle|Ina|99999|fehlt",
                "Österle|Ina|100001|1,7",
                "Osterwald|Änne|100003|4,7",
                "Osterwald|Bea|100004|taeuschung",
                "Zander|Uwe|100005|5,0",
                "nicht im Benutzerverzeichnis|888888|krank",
                "nicht im Benutzerverzeichnis|1000000|1,0",
            )
            assertThat(it)
                .contains("<caption id=\"bewertungen-titel\">Bewertungen: 8</caption>")
                .contains("role=\"region\" aria-labelledby=\"bewertungen-titel\" tabindex=\"0\"")
                .contains(zustandMark("Bewertungen eingetragen"))
                .doesNotContain("Nguyen", "100007")
        }
    }

    @Test
    fun `without Bewertungen there is no table, also after the last one was deleted`() {
        val pruefer = loggedIn("tfischer")
        val before = pruefer.get(PAGE).body()
        write(
            entered("100001", Bewertung.NOTE_1_3),
            BewertungGeloescht(matrikelnummer("100001"), Bewertung.NOTE_1_3),
        )
        val after = pruefer.get(PAGE).body()

        listOf(before, after).forEach {
            assertThat(it)
                .contains(zustandMark("ohne Bewertungen"))
                .doesNotContain("<table", "Bewertungen: ")
        }
    }

    @Test
    fun `after the Abschluss the Bewertungen are still there`() {
        write(entered("100001", Bewertung.NOTE_1_3), PruefungsblockAbgeschlossen(1))

        assertThat(tableRows(loggedIn("tfischer").get(PAGE).body()))
            .containsExactly(HEADERS, "Müller|Anna|100001|1,3")
        // The Pruefungsamt also gets a link to correct each of them, see BewertungAendernTest.
        val rows = tableRows(loggedIn("uhoffmann").get(PAGE).body())
        assertThat(rows.map { it.substringBeforeLast("|") })
            .containsExactly(HEADERS, "Müller|Anna|100001|1,3")
    }

    @ParameterizedTest
    @ValueSource(strings = ["amueller", "sfischer"])
    fun `a student and a Pruefer who is not assigned see no Bewertung`(kennung: String) {
        // Also the student whose Bewertung it is: the own ones are on another page (U11).
        write(entered("100001", Bewertung.NOTE_1_3), PruefungsblockAbgeschlossen(1))
        val other = loggedIn(kennung)

        val response = other.get(PAGE)

        assertThat(response.statusCode()).isEqualTo(404)
        assertThat(response.body())
            .contains("Diese Seite gibt es nicht.")
            .doesNotContain("100001", "1,3", "<table")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `HTML in a name appears as text, and nothing of a Bewertung is in an address or a log`(
        output: CapturedOutput,
    ) {
        name("amueller", "Anna", "<script>x</script>")
        write(entered("100001", Bewertung.TAEUSCHUNG), entered("888888", Bewertung.NOTE_1_3))

        val html = loggedIn("tfischer").get(PAGE).body()

        assertThat(html)
            .contains("&lt;script&gt;x&lt;/script&gt;", "100001", "888888")
            .doesNotContain("<script>x")
        val addresses =
            Regex("(?:href|action|src)=\"([^\"]*)\"").findAll(html).map { it.groupValues[1] }
        assertThat(addresses.joinToString()).doesNotContain("script>", "100001", "888888")
        assertThat(output.all).doesNotContain("<script>", "100001", "888888", "taeuschung")
    }

    // ---------- Helpers ----------

    private fun entered(
        matrikelnummer: String,
        bewertung: Bewertung,
    ) = BewertungEingetragen(matrikelnummer(matrikelnummer), bewertung)

    private fun write(vararg events: PruefungsblockEvent) {
        val outcome =
            repository.change(PRUEFUNGSBLOCK_ID, BY_HAND) {
                ActionOutcome.Accepted(events.toList())
            }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun name(
        kennung: String,
        vorname: String,
        nachname: String,
    ) = sql(
        "UPDATE benutzer SET vorname = '$vorname', nachname = '$nachname' " +
            "WHERE kennung = '$kennung'",
    )

    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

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
