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
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockStammdaten
import java.time.Clock

/** Creating a Pruefungsblock, only operated with the keyboard. */
class PruefungsblockAnlegenUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private lateinit var page: Page

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt creates a Pruefungsblock with the keyboard`(javaScript: Boolean) {
        openForm(javaScript)
        // Nobody enters a Semester, it follows from the Datum.
        assertThat(field("Semester")).hasCount(0)
        assertAccessible(javaScript)

        enterDatumAndBeginn()
        tabTo(field("Namen", exact = true))
        page.keyboard().type("Programmieren 1")
        // In this field the Enter key begins the next name.
        page.keyboard().press("Enter")
        page.keyboard().type("<b>Einführung</b> in die Informatik")
        tabTo(field("unbenotet").or(field("benotet", exact = true)).first())
        page.keyboard().press("Space")

        selectThomasFischer()
        assertThat(field("Sabine Fischer (sfischer)")).isVisible()
        assertThat(page.url()).doesNotContain("fischer")
        assertAccessible(javaScript)

        searchStudiengang("Angewandte Inf")
        tabTo(field("Angewandte Informatik (AI-B)"))
        page.keyboard().press("Space")
        searchStudiengang("Wirtschaftsinformatik")
        tabTo(field("Wirtschaftsinformatik (WIN-B)"))
        page.keyboard().press("Space")
        tabTo(button("Prüfungsblock anlegen"))
        page.keyboard().press("Enter")

        // HTML in a name is shown as text.
        assertThat(heading()).hasText("Programmieren 1, <b>Einführung</b> in die Informatik")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde angelegt.")
        listOf(
            "ohne Bewertungen",
            "01.02.2027",
            "08:00 Uhr",
            "Thomas Fischer (tfischer)",
            "Angewandte Informatik (AI-B)",
            "Wirtschaftsinformatik (WIN-B)",
        ).forEach { assertThat(page.getByText(it, exactText())).isVisible() }
        assertThat(page.getByText("Sabine Fischer")).hasCount(0)
        assertThat(page.getByText("Semester")).hasCount(0)
        // The address contains nothing but the ID.
        assertThat(page.url().removePrefix(server.url())).matches("/pruefungsblock/[0-9a-f-]{36}")
        assertAccessible(javaScript)
    }

    @Test
    fun `errors lead to their fields, and the Enter key creates nothing`() {
        openForm(javaScript = true)
        tabTo(field("Datum"))
        field("Datum").fill("2027-02-01")
        tabTo(field("Name oder Kennung"))
        page.keyboard().press("Enter")
        assertThat(page.getByText("Der Prüfungsblock ist noch nicht angelegt.")).isVisible()
        assertThat(field("Datum")).hasValue("2027-02-01")

        button("Prüfungsblock anlegen").press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("korrigieren"))
        assertThat(alert.getByRole(AriaRole.LISTITEM)).hasCount(3)
        assertAccessible(javaScript = true)
        assertThat(field("Namen", exact = true)).hasAccessibleDescription(
            "Jede Zeile ist ein Name. Ein Prüfungsblock hat einen oder mehrere Namen. " +
                "Fehler: Namen: Bitte geben Sie mindestens einen und höchstens 20 Namen ein, " +
                "einen pro Zeile. Ein Name hat höchstens 200 Zeichen und keine unsichtbaren " +
                "Zeichen.",
        )
        alert.getByRole(AriaRole.LINK).first().press("Enter")
        assertThat(field("Beginn")).isFocused()
    }

    @Test
    fun `the Enter key searches in the section of its field`() {
        openForm(javaScript = true)

        assertEnterSearchesInItsSection(page)
    }

    /** The hits are in the other section than the address, but no note claims anything wrong. */
    @Test
    fun `without JavaScript the Enter key searches with both fields`() {
        openForm(javaScript = false)

        searchStudiengang("Wirtschaftsinformatik")

        assertThat(field("Wirtschaftsinformatik (WIN-B)")).isVisible()
        assertThat(page.getByText("Es wurde nichts gesucht")).hasCount(0)
    }

    @Test
    fun `the error about an existing Pruefungsblock leads to it`() {
        create(STAMMDATEN.copy(pruefer = emptySet()))
        openForm(javaScript = true)
        enterDatumAndBeginn()
        // The same names in another order, and a Pruefer where the existing one has none.
        tabTo(field("Namen", exact = true))
        page.keyboard().type("Informatik 1")
        page.keyboard().press("Enter")
        page.keyboard().type("Einführung in die Informatik")
        tabTo(field("benotet", exact = true))
        page.keyboard().press("Space")
        selectThomasFischer()

        button("Prüfungsblock anlegen").press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("korrigieren"))
        assertThat(alert.getByRole(AriaRole.LISTITEM)).hasCount(1)
        assertAccessible(javaScript = true)
        alert.getByRole(AriaRole.LINK).press("Enter")
        assertThat(field("Datum")).isFocused()
        assertThat(field("Datum")).hasAccessibleDescription(
            "Fehler: Datum: Diesen Prüfungsblock gibt es schon. Es gibt einen mit demselben " +
                "Datum, demselben Beginn und denselben Namen. Vorhandenen Prüfungsblock öffnen",
        )
        val link = page.getByRole(AriaRole.LINK, linkName("Vorhandenen Prüfungsblock öffnen"))
        // A date field has several stops for the Tab key.
        tabTo(link, maxTabs = 6)
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Einführung in die Informatik, Informatik 1")
        assertThat(page.url()).endsWith("/pruefungsblock/$PRUEFUNGSBLOCK_ID")
    }

    @Test
    fun `a narrow screen needs no horizontal scrolling`() {
        // German has long words, and a heading has large letters.
        val longWord = "Wirtschaftsingenieurwesen/Elektrotechnik"
        create(STAMMDATEN.copy(namen = listOf(longWord), pruefer = setOf(kennung("tfischer"))))

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        openForm(javaScript = true, width = 320)
        assertFitsScreen(320)

        page.navigate(server.url() + "/pruefungsblock/$PRUEFUNGSBLOCK_ID")
        assertThat(heading()).hasText(longWord)
        assertFitsScreen(320)
    }

    private fun assertFitsScreen(width: Int) {
        // A heading is there before the stylesheet.
        page.waitForLoadState()
        val tooWide =
            page.evaluate(
                """
                [...document.querySelectorAll('body *')]
                    .filter(e => e.getBoundingClientRect().right > innerWidth)
                    .map(e => e.id || e.tagName)
                """,
            )
        assertThat(tooWide as List<*>).isEmpty()
        // Text that sticks out of its element.
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(width)
    }

    private fun create(stammdaten: PruefungsblockStammdaten) {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Angelegt")
        repository.change(PRUEFUNGSBLOCK_ID, aenderungsvorgang) {
            ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(stammdaten)))
        }
    }

    /** The order of the parts of a date or time depends on the language of the browser. */
    private fun enterDatumAndBeginn() {
        tabTo(field("Datum"))
        field("Datum").fill("2027-02-01")
        tabTo(field("Beginn"))
        field("Beginn").fill("08:00")
    }

    /** The search for Studiengaenge in the form, the hits are offered as checkboxes. */
    private fun searchStudiengang(search: String) {
        tabTo(field("Name oder ID"))
        page.keyboard().type(search)
        page.keyboard().press("Enter")
    }

    private fun selectThomasFischer() {
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("fischer")
        page.keyboard().press("Enter")
        // The page continues at the results, not at the top.
        tabTo(field("Thomas Fischer (tfischer)"), maxTabs = 5)
        page.keyboard().press("Space")
    }

    private fun openForm(
        javaScript: Boolean,
        width: Int = 1280,
    ) {
        val options =
            Browser.NewContextOptions().setJavaScriptEnabled(javaScript).setViewportSize(width, 720)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill("uhoffmann")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        val link = page.getByRole(AriaRole.LINK, linkName("Prüfungsblock anlegen"))
        tabTo(link)
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Prüfungsblock anlegen")
    }

    private fun tabTo(
        target: Locator,
        maxTabs: Int = 80,
    ) {
        // A page continues where an address like "#pruefer" leads, but only with its stylesheet.
        target.waitFor()
        page.waitForLoadState()
        repeat(maxTabs) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun field(
        label: String,
        exact: Boolean = false,
    ) = page.getByLabel(label, Page.GetByLabelOptions().setExact(exact))

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun linkName(name: String) = Page.GetByRoleOptions().setName(name)

    private fun exactText() = Page.GetByTextOptions().setExact(true)

    /** The heading of the page. There are others below it. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
