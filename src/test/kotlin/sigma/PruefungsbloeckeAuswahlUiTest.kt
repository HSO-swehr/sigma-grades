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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.BenutzerRolle
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.Vorgang
import java.time.Clock
import java.time.LocalDate

private const val LISTE = "/pruefungsbloecke"
private const val NO_MATCH = "Kein Prüfungsblock passt zu dieser Auswahl."

/**
 * How the Pruefungsamt selects, filters and searches the list (user story U14) in a browser, only
 * operated with the keyboard.
 */
class PruefungsbloeckeAuswahlUiTest {
    private val clock = TestClock()
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database, clock = clock)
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
    fun `the Pruefungsamt finds a Pruefungsblock, assigns a Pruefer and gets back to the selection`(
        javaScript: Boolean,
    ) {
        create("Algebra")
        create("Datenbanksysteme 1|Datenbanken", OLD)
        create("Datenbanksysteme 2", OLD, "WIN-B")
        create("Datenbanksysteme 3", OLD, "AI-B", "tfischer")
        create("Rechnernetze", OLD)
        login("uhoffmann", javaScript)
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        assertFields("2026-WS", "", "", false)
        assertAccessible(javaScript)

        // The last option, and the one that begins with this text.
        tabTo(field("Semester"))
        page.keyboard().press("End")
        tabTo(field("Studiengang"))
        page.keyboard().type("Angewandte Inf")
        tabTo(field("Suche in den Namen"))
        page.keyboard().type("daten")
        tabTo(field("Nur ohne Prüfer*innen"))
        page.keyboard().press("Space")
        press(button("Anzeigen"))

        fun assertSelection() {
            assertThat(table("Alle Semester, gefiltert: 1 Prüfungsblock")).isVisible()
            assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(NAMEN)
            assertFields("alle", "AI-B", "daten", true)
            assertThat(path()).isEqualTo(LISTE)
        }
        assertSelection()
        assertAccessible(javaScript)
        page.reload()
        assertSelection()

        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        page.goBack()
        assertSelection()

        press(link(NAMEN))
        press(link("Prüfungsblock ändern"))
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("Dupont")
        page.keyboard().press("Enter")
        tabTo(field("Chloé Dupont-Lang (cdupont)"))
        page.keyboard().press("Space")
        press(button("Änderungen speichern"))
        assertThat(page.getByText("Der Prüfungsblock wurde geändert.")).isVisible()
        press(link("Zurück: Prüfungsblöcke"))

        // The same selection, to which the Pruefungsblock does not belong any more.
        assertThat(page.getByText(NO_MATCH)).isVisible()
        assertFields("alle", "AI-B", "daten", true)
        assertAccessible(javaScript)

        press(button("Auswahl zurücksetzen"))
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        assertFields("2026-WS", "", "", false)
        assertThat(path()).isEqualTo(LISTE)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Enter key in the search shows the list`(javaScript: Boolean) {
        create("Algebra")
        create("Analysis")
        login("uhoffmann", javaScript)

        tabTo(field("Suche in den Namen"))
        page.keyboard().type("alg")
        page.keyboard().press("Enter")

        assertThat(table("$CURRENT, gefiltert: 1 Prüfungsblock")).isVisible()
        assertThat(link("Algebra")).isVisible()
        assertFields("2026-WS", "", "alg", false)
    }

    private fun create(
        namen: String,
        datum: String = "2027-02-01",
        studiengang: String = "AI-B",
        vararg pruefer: String,
    ) {
        val stammdaten =
            STAMMDATEN.copy(
                datum = LocalDate.parse(datum),
                namen = namen.split("|"),
                pruefer = pruefer.map(::kennung).toSet(),
                studiengaenge = studiengangIds(studiengang),
            )
        val vorgang = Vorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
        val outcome =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
                .change(pruefungsblockId(++created), vorgang) {
                    ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(stammdaten)))
                }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun assertFields(
        semester: String,
        studiengang: String,
        suche: String,
        ohnePruefer: Boolean,
    ) {
        assertThat(field("Semester")).hasValue(semester)
        assertThat(field("Studiengang")).hasValue(studiengang)
        assertThat(field("Suche in den Namen")).hasValue(suche)
        assertThat(field("Nur ohne Prüfer*innen").isChecked).isEqualTo(ohnePruefer)
    }

    private fun login(
        kennung: String,
        javaScript: Boolean = true,
    ) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill(kennung)
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    private fun press(target: Locator) {
        tabTo(target)
        page.keyboard().press("Enter")
    }

    /** The form for changing has a checkbox for every Studiengang. */
    private fun tabTo(target: Locator) {
        repeat(100) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) = page.getByRole(AriaRole.BUTTON, named(name))

    private fun link(name: String) = page.getByRole(AriaRole.LINK, named(name))

    /** The caption is the name of the table. */
    private fun table(caption: String) = page.getByRole(AriaRole.TABLE, named(caption))

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }

    private companion object {
        const val CURRENT = "Wintersemester 2026/27"
        const val NAMEN = "Datenbanksysteme 1, Datenbanken"

        /** In no Semester that the list offers. */
        const val OLD = "2019-01-15"
    }
}
