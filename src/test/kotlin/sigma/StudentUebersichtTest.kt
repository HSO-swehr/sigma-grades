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
import sigma.KorrekturServer.Companion.KLAUSUR
import sigma.KorrekturServer.Companion.KLAUSUR_ID
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.KorrekturServer.Companion.MUELLER
import sigma.KorrekturServer.Companion.MUELLER_NUMMER
import sigma.KorrekturServer.Companion.WHY
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import java.time.LocalDate

private const val STUDENTEN = "/studenten"
private const val PAGE = "$STUDENTEN/amueller"
private const val PROJEKT_URL = "/pruefungsblock/00000000-0000-0000-0000-000000000002"
private const val HEADER = "Prüfungsblock|Datum|Zustand|Bewertung"
private const val EMPTY = "Für diese Person gibt es keine Bewertungen."
private const val INVISIBLE =
    "Bewertungen, die noch nicht abgeschlossen sind, können Studierende noch nicht sehen."

private val CLOSED = zustandMark("abgeschlossen")
private val OPEN = zustandMark("Bewertungen eingetragen")
private val ANALYSIS_LINK = "<a href=\"$KLAUSUR_URL\">Analysis, Mathematik 1</a>"
private val PROJEKT_ROW = "<a href=\"$PROJEKT_URL\">Projekt</a>|01.02.2027|$CLOSED|5,0"

/**
 * The Uebersicht pro Person (user story U17), tested with the complete server. Anna Müller has two
 * Bewertungen in the Wintersemester 2026/27, see [KorrekturServer.restore].
 */
class StudentUebersichtTest {
    private lateinit var pruefungsamt: TestClient

    @BeforeEach
    fun restore() {
        server.restore()
        pruefungsamt = server.loggedIn("uhoffmann")
    }

    // ---------- The page ----------

    @Test
    fun `shows the person and all Bewertungen by Semester, the newest one first`() {
        // One in the next Semester that is not abgeschlossen, one that no list offers any more.
        enter(3, LocalDate.of(2027, 7, 8), "Physik")
        enter(4, LocalDate.of(2019, 1, 15), "Chemie", PruefungsblockAbgeschlossen(1))

        val html = pruefungsamt.get(PAGE).body()

        assertThat(html).contains("<h1>Anna Müller</h1>", backLink(STUDENTEN, "Studierende"))
        assertThat(angaben(html)).containsExactly(
            "Matrikelnummer: 100001",
            "Studiengang: Angewandte Informatik (AI-B)",
            "Fachsemester: 1",
        )
        assertThat(captions(html)).containsExactly(
            "Sommersemester 2027",
            "Wintersemester 2026/27",
            "Wintersemester 2018/19",
        )
        assertThat(tableRows(html)).containsExactly(
            HEADER,
            "<a href=\"/pruefungsblock/${pruefungsblockId(3)}\">Physik</a>|08.07.2027|$OPEN|1,3",
            HEADER,
            "$ANALYSIS_LINK|01.02.2027|$CLOSED|1,3",
            PROJEKT_ROW,
            HEADER,
            "<a href=\"/pruefungsblock/${pruefungsblockId(4)}\">Chemie</a>|15.01.2019|$CLOSED|1,3",
        )
        assertThat(html).contains("<p>$INVISIBLE</p>").doesNotContain(EMPTY)
        // It only informs: there is nothing to send but the forms of the frame.
        assertThat(html.substringAfter("<h1>")).doesNotContain("<form", "<button", "Ändern")
        listOf(KLAUSUR_URL, PROJEKT_URL).forEach {
            assertThat(pruefungsamt.get(it).statusCode()).isEqualTo(200)
        }
    }

    @Test
    fun `without a Pruefungsblock that is not abgeschlossen there is no note`() {
        assertThat(pruefungsamt.get(PAGE).body()).doesNotContain(INVISIBLE)
    }

    @Test
    fun `says that there are no Bewertungen`() {
        val html = pruefungsamt.get("$STUDENTEN/ayildiz").body()

        assertThat(html).contains("<h1>Ayşe Yıldız</h1>", "<p>$EMPTY</p>")
        assertThat(html).doesNotContain("<table", INVISIBLE)
    }

    @Test
    fun `a missing Studiengang or Fachsemester is not known`() {
        assertThat(angaben(pruefungsamt.get("$STUDENTEN/nohnefach").body())).containsExactly(
            "Matrikelnummer: 100016",
            "Studiengang: nicht bekannt",
            "Fachsemester: nicht bekannt",
        )
        assertThat(angaben(pruefungsamt.get("$STUDENTEN/ksschulz").body())).containsExactly(
            "Matrikelnummer: 100003",
            "Studiengang: Angewandte Informatik (AI-B)",
            "Fachsemester: nicht bekannt",
        )
        // The Studiengang is not in the list any more.
        server.sql("UPDATE benutzer SET studiengang = 'XYZ' WHERE kennung = 'amueller'")
        assertThat(angaben(pruefungsamt.get(PAGE).body())).contains("Studiengang: XYZ")
    }

    @Test
    fun `an inactive student still has the page`() {
        val before = main(PAGE)

        server.sql("UPDATE benutzer SET aktiv = false WHERE kennung = 'amueller'")

        assertThat(main(PAGE)).isEqualTo(before).contains("Anna Müller", "1,3")
    }

    /** The page shows what is stored now, whatever has happened before. */
    @Test
    fun `follows every Korrektur and the revocation of the Abschluss`() {
        fun row(): String? =
            tableRows(pruefungsamt.get(PAGE).body())
                .filter { "Analysis" in it }
                .also { assertThat(it).hasSizeLessThanOrEqualTo(1) }
                .singleOrNull()
                ?.removePrefix("$ANALYSIS_LINK|01.02.2027|")

        fun send(
            url: String,
            vararg fields: Pair<String, String>,
        ) = TestForm(pruefungsamt.get(url)).send(pruefungsamt, *fields)

        fun assertSaved(
            url: String,
            vararg fields: Pair<String, String>,
        ) = assertThat(send(url, *fields).statusCode()).isEqualTo(303)
        val bewertung = "$KLAUSUR_URL/bewertung"
        assertThat(row()).isEqualTo("$CLOSED|1,3")

        val change = "$bewertung/$MUELLER_NUMMER/aendern"
        assertSaved(change, "bewertung" to "2,7", "begruendung" to WHY)
        assertThat(row()).isEqualTo("$CLOSED|2,7")

        val changed =
            server
                .klausur()
                .bewertungen
                .getValue(MUELLER.matrikelnummer)
                .letzteEventNummer
        assertSaved("$bewertung/$changed/loeschen", "begruendung" to WHY)
        assertThat(row()).isNull()

        val second =
            send(
                "$KLAUSUR_URL/bewertung-hinzufuegen",
                "matrikelnummer" to MUELLER.matrikelnummer.value,
                "bewertung" to "4,0",
                "begruendung" to WHY,
                "aktion" to "pruefen",
            )
        val added = TestForm(second).send(pruefungsamt, "aktion" to "hinzufuegen")
        assertThat(added.statusCode()).isEqualTo(303)
        assertThat(row()).isEqualTo("$CLOSED|4,0")
        assertThat(pruefungsamt.get(PAGE).body()).doesNotContain(INVISIBLE)

        assertSaved("$KLAUSUR_URL/abschluss-aufheben", "begruendung" to WHY)
        assertThat(row()).isEqualTo("$OPEN|4,0")
        assertThat(pruefungsamt.get(PAGE).body()).contains(INVISIBLE)
        assertThat(server.note("amueller")).isNull()
    }

    // ---------- The address ----------

    @Test
    fun `the Kennung in the address can have upper case and special characters`() {
        assertThat(main("$STUDENTEN/AMueller")).isEqualTo(main(PAGE))

        val rolle = BenutzerRolle.Student(matrikelnummer("200001"), null)
        val student = Benutzer(kennung("jörg+1&x"), "Jörg", "Sonderfall", rolle)
        JooqBenutzerRepository(server.database.asMigration()).addOrUpdate(listOf(student))
        val url = "$STUDENTEN/j%C3%B6rg%2B1%26x"
        val token = pruefungsamt.csrf(STUDENTEN)
        pruefungsamt.post(STUDENTEN, token, "suche" to "Sonderfall")
        assertThat(pruefungsamt.get(STUDENTEN).body())
            .contains("<a href=\"$url\" id=\"student-200001\">Sonderfall, Jörg</a>")
        assertThat(pruefungsamt.get(url).body()).contains("<h1>Jörg Sonderfall</h1>")
    }

    @ParameterizedTest
    @CsvSource(
        // Unknown, invalid, a Pruefer, the Pruefungsamt itself and somebody without a Rolle.
        "gibtesnicht",
        "a%20b",
        "%20",
        "tfischer",
        "uhoffmann",
        "orollenlos",
        // The Matrikelnummer and the name are no Kennung.
        "100001",
        "M%C3%BCller",
        // The Base64 of nothing, of "gibtesnicht", of the character U+0000, and no Base64 at all.
        "~",
        "~Z2lidGVzbmljaHQ",
        "~AA",
        "~A",
        "~%21",
    )
    fun `whoever is no student has the answer of an unknown address`(kennung: String) {
        assertUnknownAddress(pruefungsamt.get("$STUDENTEN/$kennung"), pruefungsamt)
    }

    // ---------- Permissions ----------

    /** The Pruefer is assigned to a Pruefungsblock of the student. */
    @ParameterizedTest
    @ValueSource(strings = ["tfischer", "sfischer", "amueller", "rlefevre"])
    fun `everybody else has the answer of an unknown address, also for the own Kennung`(
        kennung: String,
    ) {
        val client = server.loggedIn(kennung)

        listOf("amueller", kennung, "gibtesnicht").forEach {
            assertUnknownAddress(client.get("$STUDENTEN/$it"), client)
        }
    }

    @Test
    fun `without a login the login comes first and leads to the page`() {
        val client = server.client()

        val response = client.get(PAGE)

        assertThat(response.statusCode()).isEqualTo(302)
        assertThat(response.location).isEqualTo("/login?ziel=%2Fstudenten%2Famueller")
        assertThat(client.login("uhoffmann", target = PAGE).location).isEqualTo(PAGE)
        assertThat(client.get(PAGE).body()).contains("<h1>Anna Müller</h1>")
    }

    // ---------- Protection ----------

    @Test
    fun `HTML in a name appears as text`() {
        enter(3, LocalDate.of(2027, 7, 8), "<i>Kunst</i>")
        server.sql("UPDATE benutzer SET nachname = '<b>Fett</b>' WHERE kennung = 'amueller'")

        assertThat(pruefungsamt.get(PAGE).body())
            .contains("&lt;b&gt;Fett&lt;/b&gt;", "&lt;i&gt;Kunst&lt;/i&gt;")
            .doesNotContain("<b>", "<i>")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `no address and no log contains a name, a Matrikelnummer or a Bewertung`(
        output: CapturedOutput,
    ) {
        val secrets = arrayOf("Müller", "100001", "Analysis", "1,3", "1,4")
        val html = server.withoutChange { pruefungsamt.get(PAGE).body() }
        val addresses =
            Regex("(?:href|action|src)=\"([^\"]*)\"")
                .findAll(html)
                .map { it.groupValues[1] }
                .toSet()
        assertThat(addresses).contains(KLAUSUR_URL).allSatisfy {
            assertThat(it).matches("$FRAME_ADDRESS|$KLAUSUR_URL|$PROJEKT_URL")
        }

        // An invalid value, and a query that fails.
        val matrikelnummer = MUELLER.matrikelnummer.value
        server.sql(
            "UPDATE bewertung SET bewertung = '1,4' WHERE pruefungsblock_id = '$KLAUSUR_ID' " +
                "AND matrikelnummer = '$matrikelnummer'",
        )
        assertTechnicalError(*secrets)
        server.sql("ALTER TABLE bewertung RENAME COLUMN matrikelnummer TO missing")
        try {
            assertTechnicalError(*secrets)
        } finally {
            server.sql("ALTER TABLE bewertung RENAME COLUMN missing TO matrikelnummer")
        }
        assertThat(output.all).contains("ERROR", "$KLAUSUR_ID").doesNotContain(*secrets)
    }

    private fun assertTechnicalError(vararg secrets: String) {
        val error = pruefungsamt.get(PAGE)
        assertThat(error.statusCode()).isEqualTo(500)
        assertThat(error.body()).contains("Technischer Fehler").doesNotContain(*secrets)
    }

    // ---------- Helpers ----------

    /** Anna Müller gets a 1,3 in another Pruefungsblock. */
    private fun enter(
        number: Int,
        datum: LocalDate,
        name: String,
        vararg events: PruefungsblockEvent,
    ) = server.write(
        PruefungsblockAngelegt(KLAUSUR.copy(datum = datum, namen = listOf(name))),
        BewertungEingetragen(MUELLER.matrikelnummer, Bewertung.NOTE_1_3),
        *events,
        id = pruefungsblockId(number),
    )

    /** The content without the frame, whose tokens look different in every response. */
    private fun main(url: String) =
        pruefungsamt
            .get(url)
            .body()
            .substringAfter("<main")
            .substringBefore("</main>")

    /** For example `Fachsemester: 1`. */
    private fun angaben(html: String): List<String> =
        Regex("<dt>(.*?)</dt>\\s*<dd>(.*?)</dd>")
            .findAll(html)
            .map { "${it.groupValues[1]}: ${it.groupValues[2]}" }
            .toList()

    private fun captions(html: String): List<String> =
        Regex("<caption[^>]*>(.*?)</caption>").findAll(html).map { it.groupValues[1] }.toList()

    private companion object {
        val server = KorrekturServer()

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
