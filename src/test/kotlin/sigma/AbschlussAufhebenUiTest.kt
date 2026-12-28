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
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.domain.PruefungsblockAbschlussAufgehoben

private const val REVOKE = "Abschluss aufheben"
private const val NAMEN = "Analysis, Mathematik 1"

/** Revoking an Abschluss (user story U16) in a browser, only with the keyboard. */
class AbschlussAufhebenUiTest {
    private val server = KorrekturServer().apply { restore() }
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
    fun `the Pruefungsamt revokes an Abschluss with the keyboard`(javaScript: Boolean) {
        login(javaScript)
        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        assertThat(page.getByText("abgeschlossen", exactly)).isVisible()
        press(link(REVOKE))

        assertThat(heading()).hasText(REVOKE)
        assertThat(path()).isEqualTo("$KLAUSUR_URL/abschluss-aufheben")
        assertThat(alert()).hasCount(0)
        assertAccessible(javaScript)
        // Without a Begruendung nothing happens.
        press(button(REVOKE))
        assertThat(alert()).containsText("Der Abschluss wurde nicht aufgehoben.")
        assertThat(field()).hasAccessibleDescription(
            Regex("Fehler: Begründung: Bitte geben Sie eine Begründung ein\\.").toPattern(),
        )
        assertAccessible(javaScript)
        assertThat(server.newEvents()).isEmpty()
        press(alert().getByRole(AriaRole.LINK))
        assertThat(field()).isFocused()
        page.keyboard().type("Falsche Datei")
        // In this field the Enter key begins a new line. It becomes a space.
        page.keyboard().press("Enter")
        page.keyboard().type("hochgeladen")
        press(button(REVOKE))

        assertThat(heading()).hasText(NAMEN)
        assertThat(path()).isEqualTo(KLAUSUR_URL)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(
            "Der Abschluss wurde aufgehoben. Die Studierenden sehen die Bewertungen nicht mehr. " +
                "Bitte informieren Sie die Prüfer*innen.",
        )
        assertThat(page.getByText("Bewertungen eingetragen", exactly)).isVisible()
        assertThat(link(REVOKE)).hasCount(0)
        assertAccessible(javaScript)
        assertThat(server.newEvents()).containsExactly(PruefungsblockAbschlussAufgehoben)
        assertThat(server.korrekturen().single()).endsWith("|Falsche Datei hochgeladen")
    }

    private fun login(javaScript: Boolean) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        page.getByLabel("Kennung").fill("uhoffmann")
        page.getByLabel("Passwort").fill(TEST_PASSWORD)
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
        maxTabs: Int = 40,
    ) {
        repeat(maxTabs) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private val exactly = Page.GetByTextOptions().setExact(true)

    private fun field() = page.getByLabel("Begründung", Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name).setExact(true))

    private fun link(name: String) =
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true))

    /** The message of the page. The layout has another alert for the end of the Sitzung. */
    private fun alert() = page.locator("main [role=alert]")

    /** The heading of the page. There are others below it. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
