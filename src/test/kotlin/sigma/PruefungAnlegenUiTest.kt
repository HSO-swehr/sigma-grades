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

/** Creating a Pruefung, only operated with the keyboard. */
class PruefungAnlegenUiTest {
    private val server = startServer(TestDatabase().withTestdaten())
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
    fun `the Pruefungsamt creates a Pruefung with the keyboard`(javaScript: Boolean) {
        openForm(javaScript)
        assertThat(field("Semester")).hasValue("2026-WS")
        assertAccessible(javaScript)

        tabTo(field("ID"))
        page.keyboard().type("INF/1")
        tabTo(field("Name", exact = true))
        page.keyboard().type("Programmieren 1")
        tabTo(field("Datum"))
        // The order of day, month and year depends on the language of the browser.
        field("Datum").fill("2027-02-01")
        tabTo(field("unbenotet").or(field("benotet", exact = true)).first())
        page.keyboard().press("Space")

        tabTo(field("Name oder Kennung"))
        page.keyboard().type("fischer")
        page.keyboard().press("Enter")
        assertThat(field("Sabine Fischer (sfischer)")).isVisible()
        assertThat(page.url()).doesNotContain("fischer")
        assertAccessible(javaScript)
        // The page continues at the results, not at the top.
        tabTo(field("Thomas Fischer (tfischer)"), maxTabs = 5)
        page.keyboard().press("Space")

        tabTo(field("Bekannter Studiengang"))
        page.keyboard().type("wirtschaft")
        tabTo(button("Studiengänge suchen"))
        page.keyboard().press("Enter")
        assertThat(field("Thomas Fischer (tfischer)")).isChecked()
        tabTo(field("Wirtschaftsinformatik"), maxTabs = 5)
        page.keyboard().press("Space")
        tabTo(field("Weitere Studiengänge"))
        page.keyboard().type("Physik")
        page.keyboard().press("Enter")
        page.keyboard().type("Chemie")
        tabTo(button("Prüfung anlegen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Programmieren 1")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Die Prüfung wurde angelegt.")
        listOf(
            "ohne Bewertungen",
            "INF/1",
            "01.02.2027",
            "Thomas Fischer (tfischer)",
            "Wirtschaftsinformatik",
            "Physik",
            "Chemie",
        ).forEach { assertThat(page.getByText(it, exactText())).isVisible() }
        assertThat(page.getByText("Sabine Fischer")).hasCount(0)
        assertAccessible(javaScript)
    }

    @Test
    fun `errors lead to their fields, and the Enter key creates nothing`() {
        openForm(javaScript = true)
        tabTo(field("ID"))
        page.keyboard().type("1")
        page.keyboard().press("Enter")
        assertThat(page.getByText("Die Prüfung ist noch nicht angelegt.").first()).isVisible()
        assertThat(field("ID")).hasValue("1")

        button("Prüfung anlegen").press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("korrigieren"))
        assertThat(alert.getByRole(AriaRole.LISTITEM)).hasCount(3)
        assertAccessible(javaScript = true)
        assertThat(field("Name", exact = true)).hasAccessibleDescription(
            "Fehler: Name: Bitte geben Sie einen Namen ein. " +
                "Erlaubt sind höchstens 200 Zeichen und keine unsichtbaren Zeichen.",
        )
        alert.getByRole(AriaRole.LINK).first().press("Enter")
        assertThat(field("Name", exact = true)).isFocused()
    }

    private fun openForm(javaScript: Boolean) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill("uhoffmann")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        val link = page.getByRole(AriaRole.LINK, linkName("Prüfung anlegen"))
        tabTo(link)
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Prüfung anlegen")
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
