package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.LoadState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

/** Login and the hints before the end of the Sitzung, only operated with the keyboard. */
class SitzungUiTest {
    private val clock = TestClock()
    private val server = startServer(TestDatabase().withBenutzer(), clock = clock)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private val page = browser.newContext().newPage()

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @CsvSource(
        "amueller, Meine Noten, 'Anna Müller Rolle: Student*in'",
        "tfischer, Meine Prüfungsblöcke, 'Thomas Fischer Rolle: Prüfer*in'",
        "uhoffmann, Prüfungsblöcke, 'Ute Hoffmann Rolle: Prüfungsamt'",
    )
    fun `every Rolle can log in and out`(
        kennung: String,
        title: String,
        expected: String,
    ) {
        page.navigate(server.url())
        assertThat(heading()).hasText("Anmeldung")
        assertThat(page.getByRole(AriaRole.BANNER)).containsText("TESTSYSTEM")
        assertAccessible()

        logIn(kennung)

        assertThat(heading()).hasText(title)
        assertThat(page.getByRole(AriaRole.BANNER)).containsText(expected)
        assertAccessible()

        tabTo("Abmelden")
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.ALERT)).hasText("Sie sind abgemeldet.")
        assertAccessible()
    }

    @Test
    fun `a rejected login shows the reason`() {
        page.navigate(server.url())

        logIn("amueller", "wrong")

        assertThat(page.getByRole(AriaRole.ALERT))
            .hasText("Kennung unbekannt oder Passwort falsch.")
        assertThat(page.getByLabel("Kennung")).hasValue("amueller")
        assertAccessible()
    }

    @Test
    fun `an error page is accessible`() {
        page.navigate(server.url() + "/unknown")
        logIn("amueller")

        assertThat(heading()).hasText("Seite nicht gefunden")
        assertAccessible()
    }

    @Test
    fun `the hint appears, the Sitzung can be extended and ends later`() {
        page.clock().install()
        page.navigate(server.url())
        logIn("amueller")
        assertThat(extend()).isHidden()

        advance(Duration.ofMinutes(26))
        assertThat(alert()).containsText("Ihre Sitzung endet um 09:30 Uhr")
        assertAccessible()

        page.evaluate("window.notReloaded = true")
        tabTo("Verlängern")
        page.keyboard().press("Enter")
        assertThat(alert()).hasText("Ihre Sitzung wurde verlängert.")
        assertThat(extend()).isHidden()
        assertThat(page.evaluate("window.notReloaded")).isEqualTo(true)

        advance(Duration.ofMinutes(29))
        assertThat(alert()).containsText("Ihre Sitzung endet um 09:56 Uhr")
        assertThat(extend()).isVisible()

        advance(Duration.ofMinutes(1))
        assertThat(heading()).hasText("Anmeldung")
        assertThat(alert()).containsText("weil Sie 30 Minuten nicht aktiv waren")
    }

    @Test
    fun `the focus returns to where it was before extending`() {
        page.clock().install()
        page.navigate(server.url())
        logIn("amueller")
        advance(Duration.ofMinutes(26))
        assertThat(extend()).isVisible()
        val logout = page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Abmelden"))
        logout.focus()

        page.keyboard().press("Tab")
        assertThat(extend()).isFocused()
        page.keyboard().press("Enter")

        assertThat(alert()).hasText("Ihre Sitzung wurde verlängert.")
        assertThat(logout).isFocused()
    }

    @Test
    fun `activity in another tab removes the hint`() {
        page.clock().install()
        page.navigate(server.url())
        logIn("amueller")
        advance(Duration.ofMinutes(26))
        assertThat(extend()).isVisible()

        page.context().newPage().navigate(server.url())
        advance(Duration.ofMinutes(1))

        assertThat(alert()).isEmpty()
        assertThat(extend()).isHidden()
    }

    @Test
    fun `a tab does not keep showing the Benutzer of an earlier Sitzung`() {
        page.clock().install()
        page.navigate(server.url())
        logIn("uhoffmann")
        val other = page.context().newPage()
        other.navigate(server.url())
        button(other, "Abmelden").click()
        other.getByLabel("Kennung").fill("amueller")
        other.getByLabel("Passwort").fill(TEST_PASSWORD)
        button(other, "Anmelden").click()
        assertThat(other.getByRole(AriaRole.BANNER)).containsText("Anna Müller")
        assertThat(page.getByRole(AriaRole.BANNER)).containsText("Ute Hoffmann")

        advance(Duration.ofMinutes(1))

        assertThat(page.getByRole(AriaRole.BANNER)).containsText("Anna Müller")
        assertThat(page.getByText("Ute Hoffmann")).hasCount(0)
    }

    @Test
    fun `there is a hint without a button before the end after 8 hours`() {
        page.clock().install()
        page.navigate(server.url())
        logIn("amueller")
        repeat(23) {
            clock.advance(Duration.ofMinutes(20))
            page.navigate(server.url())
        }

        advance(Duration.ofMinutes(5))
        assertThat(alert()).containsText("Ihre Sitzung endet um 17:00 Uhr")
        assertThat(extend()).isHidden()

        advance(Duration.ofMinutes(15))
        assertThat(alert()).containsText("Ihre Sitzung wurde nach 8 Stunden beendet.")
    }

    /** Changes the time of the server and of the browser. */
    private fun advance(duration: Duration) {
        clock.advance(duration)
        page.clock().runFor(Duration.ofMinutes(1).toMillis())
    }

    private fun logIn(
        kennung: String,
        password: String = TEST_PASSWORD,
    ) {
        assertThat(heading()).hasText("Anmeldung")
        // The first link leads to the content.
        page.keyboard().press("Tab")
        page.keyboard().press("Tab")
        page.keyboard().type(kennung)
        page.keyboard().press("Tab")
        page.keyboard().type(password)
        page.keyboard().press("Enter")
        // The script has asked for the status once.
        page.waitForLoadState(LoadState.NETWORKIDLE)
    }

    private fun tabTo(button: String) {
        val target = page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(button))
        repeat(5) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun button(
        page: Page,
        name: String,
    ) = page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun heading() = page.getByRole(AriaRole.HEADING)

    private fun alert() = page.getByRole(AriaRole.ALERT)

    private fun extend() =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName("Verlängern"))

    private fun assertAccessible() = assertThat(AxeBuilder(page).analyze().violations).isEmpty()
}
