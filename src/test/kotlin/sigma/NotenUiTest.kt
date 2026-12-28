package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.LocatorAssertions
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.FilePayload
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockStammdaten
import java.time.Clock
import java.time.LocalDate

private const val TITLE = "Meine Noten"
private const val EMPTY = "Für Sie gibt es hier noch keine Noten."
private const val CREATE = "Prüfungsblock anlegen"
private const val UPLOAD = "Bewertungen hochladen"
private const val CLOSE = "Prüfungsblock abschließen"
private const val NAME = "Analysis"
private const val WINTER = "Wintersemester 2026/27"
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** The number of lines that the text of a cell needs. */
private const val LINES =
    """
    cell => {
        const range = document.createRange()
        range.selectNodeContents(cell)
        return new Set([...range.getClientRects()].map(e => e.top)).size
    }
    """

/** Students see their Noten (user story U11) in a browser, only operated with the keyboard. */
class NotenUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database, clock = TestClock())
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()

    /** The page of the person who acts at the moment. Each one has a browser of their own. */
    private lateinit var page: Page

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    /** The whole way of a Note: create the Pruefungsblock, upload, close and look at it. */
    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `two students see their own Note after the Abschluss`(javaScript: Boolean) {
        login("uhoffmann", javaScript)
        assertThat(link(TITLE)).hasCount(0)
        createPruefungsblock()

        login("tfischer", javaScript)
        val pruefer = page
        upload()

        val students =
            listOf("amueller" to "1,3", "rlefevre" to "krank").map { (kennung, bewertung) ->
                login(kennung, javaScript)
                assertThat(heading()).hasText(TITLE)
                assertThat(page.url()).isEqualTo("${server.url()}/noten")
                assertThat(page.getByText(EMPTY)).isVisible()
                assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
                assertAccessible(javaScript)
                page to bewertung
            }

        page = pruefer
        press(link(CLOSE))
        assertThat(heading()).hasText(CLOSE)
        press(button(CLOSE))
        assertThat(page.getByRole(AriaRole.STATUS))
            .containsText("Die Studierenden sehen jetzt ihre Bewertungen.")

        students.forEach { (student, bewertung) ->
            page = student
            page.reload()
            assertThat(heading()).hasText(TITLE)
            assertThat(page.getByText(EMPTY)).hasCount(0)
            tabTo(region(WINTER))
            assertThat(page.getByRole(AriaRole.TABLE)).hasCount(1)
            // The Datum is on a line of its own.
            assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(
                "$NAME 01.02.2027",
                LocatorAssertions.HasTextOptions().setUseInnerText(true),
            )
            assertThat(page.getByRole(AriaRole.CELL)).hasText(bewertung)
            assertAccessible(javaScript)
        }
    }

    @Test
    fun `on a narrow screen neither the page nor a table scrolls sideways`() {
        // German has long words, and a name has up to 200 characters without any space. WCAG 2.1
        // asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        val word = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
        store(1, "2027-02-01", listOf("W".repeat(200), word), Bewertung.NICHT_BESTANDEN)
        store(2, "2027-02-02", listOf(NAME), Bewertung.TAEUSCHUNG)
        store(3, "2027-07-01", listOf(word), Bewertung.NICHT_BESTANDEN)
        login("amueller", width = 320)

        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(2)
        assertFitsScreen()
        assertAccessible()
        listOf("Sommersemester 2027", WINTER).forEach {
            tabTo(region(it))
            assertThat(region(it).evaluate("e => e.scrollWidth <= e.clientWidth")).isEqualTo(true)
        }
        // Only the names break within a word. "nicht bestanden" may need a second line.
        val lines =
            page.getByRole(AriaRole.CELL).all().associate {
                it.textContent() to (it.evaluate(LINES) as Int)
            }
        assertThat(lines["taeuschung"]).isEqualTo(1)
        assertThat(lines["nicht bestanden"]).isLessThanOrEqualTo(2)
    }

    private fun createPruefungsblock() {
        press(link(CREATE))
        assertThat(heading()).hasText(CREATE)
        // The order of the parts of a date or time depends on the language of the browser.
        tabTo(field("Datum"))
        field("Datum").fill("2027-02-01")
        tabTo(field("Beginn"))
        field("Beginn").fill("08:00")
        tabTo(field("Namen"))
        page.keyboard().type(NAME)
        tabTo(field("unbenotet").or(field("benotet")).first())
        page.keyboard().press("Space")
        if (!field("benotet").isChecked) page.keyboard().press("ArrowDown")
        assertThat(field("benotet")).isChecked()
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("fischer")
        page.keyboard().press("Enter")
        tabTo(field("Thomas Fischer (tfischer)"))
        page.keyboard().press("Space")
        tabTo(field("Name oder ID"))
        page.keyboard().type("Angewandte Inf")
        page.keyboard().press("Enter")
        tabTo(field("Angewandte Informatik (AI-B)"))
        page.keyboard().press("Space")
        press(button(CREATE))
        assertThat(heading()).hasText(NAME)
    }

    private fun upload() {
        press(link(NAME))
        press(link(UPLOAD))
        assertThat(heading()).hasText(UPLOAD)
        tabTo(field("Excel-Datei"))
        // The dialog of the browser for choosing a file cannot be operated here.
        val file =
            bewertungen(
                listOf(100001, "Anna", "Müller", "1,3"),
                listOf(100002, "René", "Lefèvre", "krank"),
            )
        field("Excel-Datei").setInputFiles(FilePayload("bewertungen.xlsx", XLSX, file))
        press(button("Datei prüfen"))
        assertThat(heading()).hasText("Bewertungen prüfen")
        press(button("Bewertungen speichern"))
        assertThat(heading()).hasText(NAME)
        assertThat(page.getByRole(AriaRole.STATUS)).containsText("2 neu")
    }

    /** An abgeschlossener Pruefungsblock with a Bewertung of amueller, without the browser. */
    private fun store(
        number: Int,
        datum: String,
        namen: List<String>,
        bewertung: Bewertung,
    ) {
        val stammdaten: PruefungsblockStammdaten =
            STAMMDATEN.copy(
                datum = LocalDate.parse(datum),
                namen = namen,
                art = BewertungArt.UNBENOTET,
            )
        val events =
            listOf(
                PruefungsblockAngelegt(stammdaten),
                BewertungEingetragen(matrikelnummer("100001"), bewertung),
                PruefungsblockAbgeschlossen(1),
            )
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
        val outcome =
            repository.change(
                pruefungsblockId(number),
                aenderungsvorgang,
            ) { ActionOutcome.Accepted(events) }
        check(outcome is ActionOutcome.Accepted)
    }

    /** No exception for the tables, unlike on the other pages. */
    private fun assertFitsScreen() {
        // A heading is there before the stylesheet.
        page.waitForLoadState()
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        val outside =
            page.evaluate(
                """
                [...document.querySelectorAll('body *')]
                    .filter(e => e.getBoundingClientRect().right > innerWidth)
                    .map(e => e.id || e.tagName)
                """,
            )
        assertThat(outside as List<*>).isEmpty()
    }

    private fun login(
        kennung: String,
        javaScript: Boolean = true,
        width: Int = 1280,
    ) {
        val options =
            Browser.NewContextOptions().setJavaScriptEnabled(javaScript).setViewportSize(width, 720)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill(kennung)
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    /** Reaches the link or the button with the keyboard and uses it. */
    private fun press(target: Locator) {
        tabTo(target)
        page.keyboard().press("Enter")
    }

    private fun tabTo(
        target: Locator,
        maxTabs: Int = 80,
    ) {
        repeat(maxTabs) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun link(name: String) =
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true))

    /** The caption is the name of the region in which the table is. */
    private fun region(caption: String) =
        page.getByRole(AriaRole.REGION, Page.GetByRoleOptions().setName(caption).setExact(true))

    /** The heading of the page. There are others below it. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
