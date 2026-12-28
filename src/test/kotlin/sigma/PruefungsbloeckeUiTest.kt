package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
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
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import java.time.Clock
import java.time.LocalDate

private const val BLUE = "rgb(29, 78, 137)"
private const val RED = "rgb(166, 27, 27)"
private const val WHITE = "rgb(255, 255, 255)"
private const val GREY = "rgb(82, 96, 109)"
private const val YELLOW = "rgb(138, 83, 0)"
private const val GREEN = "rgb(29, 107, 58)"

/** The list of the Pruefungsbloecke in a browser, only operated with the keyboard. */
class PruefungsbloeckeUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private lateinit var page: Page
    private var created = 0

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `a Pruefer finds the own Pruefungsbloecke of every Semester with the keyboard`(
        javaScript: Boolean,
    ) {
        create("Algebra", "2027-01-20", "tfischer")
        create("Datenbanksysteme 1|Datenbanken", "2027-02-01", "tfischer", "cdupont")
        create("Programmieren 2", "2026-07-13", "tfischer")
        create("Fremd", "2027-02-01", "sfischer")

        login("tfischer", javaScript)

        assertThat(heading()).hasText("Meine Prüfungsblöcke")
        assertThat(field("Semester")).hasValue("2026-WS")
        assertThat(table("Wintersemester 2026/27: 2 Prüfungsblöcke")).isVisible()
        assertThat(page.getByRole(AriaRole.ROWHEADER))
            .hasText(arrayOf("Algebra", "Datenbanksysteme 1, Datenbanken"))
        assertThat(page.getByText("Fremd")).hasCount(0)
        assertAccessible(javaScript)

        // The arrow key selects the previous Semester without opening the list of options.
        tabTo(field("Semester"))
        page.keyboard().press("ArrowUp")
        assertThat(field("Semester")).hasValue("2026-SS")
        tabTo(button("Anzeigen"))
        page.keyboard().press("Enter")

        assertThat(table("Sommersemester 2026: 1 Prüfungsblock")).isVisible()
        assertThat(field("Semester")).hasValue("2026-SS")
        // The address contains nothing but the Semester.
        assertThat(path()).isEqualTo("/pruefungsbloecke?semester=2026-SS")
        assertAccessible(javaScript)

        tabTo(link("Programmieren 2"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Programmieren 2")
        assertThat(page.getByText("13.07.2026")).isVisible()
        assertAccessible(javaScript)

        // Back to the list of the same Semester.
        tabTo(link("Zurück: Meine Prüfungsblöcke"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Meine Prüfungsblöcke")
        assertThat(table("Sommersemester 2026: 1 Prüfungsblock")).isVisible()
        assertThat(path()).isEqualTo("/pruefungsbloecke?semester=2026-SS")
    }

    @Test
    fun `the empty list and the list of the Pruefungsamt are accessible`() {
        create("Algebra", "2027-01-20", "tfischer")
        create("Zoologie", "2027-02-01")
        // Somebody who is missing in the Benutzerverzeichnis.
        create("Compilerbau", "2027-02-03", "sfischer", "nobody")

        login("uhoffmann")

        assertThat(heading()).hasText("Prüfungsblöcke")
        assertThat(table("Wintersemester 2026/27: 3 Prüfungsblöcke")).isVisible()
        assertThat(page.getByRole(AriaRole.COLUMNHEADER))
            .hasText(arrayOf("Datum", "Beginn", "Namen", "Prüfer*innen", "Zustand"))
        val rows = page.getByRole(AriaRole.ROW)
        assertThat(rows.filter(Locator.FilterOptions().setHasText("Zoologie")))
            .containsText("keine zugeordnet")
        assertThat(rows.filter(Locator.FilterOptions().setHasText("Compilerbau")))
            .containsText("nobody Sabine Fischer (sfischer)")
        assertAccessible()

        tabTo(field("Semester"))
        page.keyboard().press("ArrowDown")
        tabTo(button("Anzeigen"))
        page.keyboard().press("Enter")

        // The first one is only for screen readers, see PruefungsbloeckeAuswahlUiTest.
        assertThat(page.getByText("Im Sommersemester 2027 gibt es keine Prüfungsblöcke.").last())
            .isVisible()
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        assertAccessible()
    }

    @Test
    fun `actions are links, the next step is filled and deleting is red`() {
        val id = create("Algebra", "2027-01-20", "tfischer")
        val entered = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
        write(id, entered)
        login("uhoffmann")

        press(link("Algebra"))

        assertThat(look("Prüfungsblock abschließen")).isEqualTo("$BLUE $BLUE $WHITE")
        assertThat(look("Prüfungsblock ändern")).isEqualTo("$WHITE $BLUE $BLUE")
        assertThat(look("Alle Bewertungen löschen")).isEqualTo("$WHITE $RED $RED")
        // The last step is red and filled.
        press(link("Alle Bewertungen löschen"))
        assertThat(look(button("Endgültig löschen"))).isEqualTo("$RED $RED $WHITE")
    }

    @Test
    fun `every Zustand has its own colour, in the list and on its page`() {
        val entered = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
        create("Algebra", "2027-01-20", "tfischer")
        write(create("Biologie", "2027-01-21", "tfischer"), entered)
        val closed = create("Chemie", "2027-01-22", "tfischer")
        write(closed, entered)
        write(closed, PruefungsblockAbgeschlossen(1))
        login("tfischer")

        // Background, border and text.
        val looks =
            mapOf(
                "ohne Bewertungen" to "rgb(238, 241, 244) $GREY $GREY",
                "Bewertungen eingetragen" to "rgb(255, 246, 224) $YELLOW $YELLOW",
                "abgeschlossen" to "rgb(237, 247, 240) $GREEN $GREEN",
            )

        looks.keys.zip(listOf("Algebra", "Biologie", "Chemie")).forEach { (zustand, name) ->
            assertThat(look(mark(zustand))).describedAs("list").isEqualTo(looks[zustand])
            press(link(name))
            assertThat(heading()).hasText(name)
            assertThat(look(mark(zustand))).describedAs("page").isEqualTo(looks[zustand])
            page.goBack()
        }
    }

    @Test
    fun `on a narrow screen only the table scrolls, in a region for the keyboard`() {
        // German has long words, and several Pruefer make a row wide.
        val namen = "Wirtschaftsingenieurwesen/Elektrotechnik|Rechnungswesen und Controlling"
        create(namen, "2027-02-01", "tfischer", "cdupont", "sfischer")
        create("Algebra", "2027-02-02", "tfischer")

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        login("tfischer", width = 320)
        assertThat(heading()).hasText("Meine Prüfungsblöcke")
        page.waitForLoadState()

        // The page itself is not wider than the screen, the table is.
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        val outside =
            page.evaluate(
                """
                [...document.querySelectorAll('body *')]
                    .filter(e => !e.closest('.tabelle table'))
                    .filter(e => e.getBoundingClientRect().right > innerWidth)
                    .map(e => e.id || e.tagName)
                """,
            )
        assertThat(outside as List<*>).isEmpty()
        val region =
            page.getByRole(
                AriaRole.REGION,
                Page.GetByRoleOptions().setName("Wintersemester 2026/27: 2 Prüfungsblöcke"),
            )
        assertThat(region.evaluate("e => e.scrollWidth > e.clientWidth")).isEqualTo(true)

        // The Tab key reaches the region, and the arrow keys scroll it.
        tabTo(region)
        assertThat(region.evaluate("e => e.scrollLeft")).isEqualTo(0)
        page.keyboard().press("ArrowRight")
        assertThat(scrollsRight(region)).isTrue()
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        assertAccessible()
    }

    private fun create(
        namen: String,
        datum: String,
        vararg pruefer: String,
    ): PruefungsblockId {
        val stammdaten: PruefungsblockStammdaten =
            STAMMDATEN.copy(
                datum = LocalDate.parse(datum),
                namen = namen.split("|"),
                pruefer = pruefer.map(::kennung).toSet(),
            )
        return pruefungsblockId(++created).also { write(it, PruefungsblockAngelegt(stammdaten)) }
    }

    private fun write(
        id: PruefungsblockId,
        event: PruefungsblockEvent,
    ) {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
        repository.change(id, aenderungsvorgang) { ActionOutcome.Accepted(listOf(event)) }
    }

    private fun press(target: Locator) {
        tabTo(target)
        page.keyboard().press("Enter")
    }

    /** The colours of the background, the border and the text. */
    private fun look(target: Locator): Any? {
        // An element is there before the stylesheet.
        target.waitFor()
        page.waitForLoadState()
        return target.evaluate(
            "e => { const s = getComputedStyle(e); " +
                "return [s.backgroundColor, s.borderTopColor, s.color].join(' ') }",
        )
    }

    private fun look(link: String) = look(link(link))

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

    private fun tabTo(
        target: Locator,
        maxTabs: Int = 40,
    ) {
        repeat(maxTabs) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    /**
     * The browser scrolls after the key was handled. The Content Security Policy forbids
     * `waitForFunction`, which evaluates a string inside the page.
     */
    private fun scrollsRight(region: Locator): Boolean {
        repeat(50) {
            if ((region.evaluate("e => e.scrollLeft") as Number).toDouble() > 0) return true
            page.waitForTimeout(100.0)
        }
        return false
    }

    /** Exact, because the caption of the table names the region and contains a Semester. */
    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun link(name: String) =
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true))

    /** The [zustand] of a Pruefungsblock, which is always a text. */
    private fun mark(zustand: String) =
        page.getByText(zustand, Page.GetByTextOptions().setExact(true))

    /** The caption is the name of the table. */
    private fun table(caption: String) =
        page.getByRole(AriaRole.TABLE, Page.GetByRoleOptions().setName(caption).setExact(true))

    /** The heading of the page. There are others below it. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
