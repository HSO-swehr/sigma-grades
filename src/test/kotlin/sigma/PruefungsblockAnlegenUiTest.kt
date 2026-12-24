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
import sigma.domain.BenutzerRolle
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.Vorgang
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
        assertThat(field("Semester")).hasValue("2026-WS")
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

        tabTo(field("Angewandte Informatik (AI-B)"))
        page.keyboard().press("Space")
        tabTo(field("Wirtschaftsinformatik (WIN-B)"))
        page.keyboard().press("Space")
        tabTo(button("Prüfungsblock anlegen"))
        page.keyboard().press("Enter")

        // HTML in a name is shown as text.
        assertThat(heading()).hasText("Programmieren 1, <b>Einführung</b> in die Informatik")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde angelegt.")
        listOf(
            "ohne Bewertungen",
            "Wintersemester 2026/27",
            "01.02.2027",
            "08:00 Uhr",
            "Thomas Fischer (tfischer)",
            "Angewandte Informatik (AI-B)",
            "Wirtschaftsinformatik (WIN-B)",
        ).forEach { assertThat(page.getByText(it, exactText())).isVisible() }
        assertThat(page.getByText("Sabine Fischer")).hasCount(0)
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
        assertThat(page.getByText("Der Prüfungsblock ist noch nicht angelegt.").first())
            .isVisible()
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
    fun `the error about an existing Pruefungsblock leads to it`() {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val existing = STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))
        val vorgang = Vorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Angelegt")
        repository.change(PRUEFUNGSBLOCK_ID, vorgang) {
            ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(existing)))
        }
        openForm(javaScript = true)
        enterDatumAndBeginn()
        tabTo(field("Namen", exact = true))
        page.keyboard().type("Andere")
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
            "Fehler: Datum: Diesen Prüfungsblock gibt es schon. Das Semester hat einen mit " +
                "demselben Datum, demselben Beginn und denselben Prüfer*innen. " +
                "Vorhandenen Prüfungsblock öffnen",
        )
        val link = page.getByRole(AriaRole.LINK, linkName("Vorhandenen Prüfungsblock öffnen"))
        // A date field has several stops for the Tab key.
        tabTo(link, maxTabs = 6)
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Einführung in die Informatik, Informatik 1")
        assertThat(page.url()).endsWith("/pruefungsblock/$PRUEFUNGSBLOCK_ID")
    }

    /** The order of the parts of a date or time depends on the language of the browser. */
    private fun enterDatumAndBeginn() {
        tabTo(field("Datum"))
        field("Datum").fill("2027-02-01")
        tabTo(field("Beginn"))
        field("Beginn").fill("08:00")
    }

    private fun selectThomasFischer() {
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("fischer")
        page.keyboard().press("Enter")
        // The page continues at the results, not at the top.
        tabTo(field("Thomas Fischer (tfischer)"), maxTabs = 5)
        page.keyboard().press("Space")
    }

    private fun openForm(javaScript: Boolean) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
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

    private fun heading() = page.getByRole(AriaRole.HEADING)

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
