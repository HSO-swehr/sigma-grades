package sigma

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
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
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

/** The bar, the logo, the link to the content and the hint about the Sitzung (user story U33). */
class FrameUiTest {
    private val clock = TestClock()
    private val server = startServer(TestDatabase().withBenutzer(), clock = clock)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private lateinit var page: Page

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @CsvSource(
        "amueller, Meine Noten, /noten",
        "tfischer, Meine Prüfungsblöcke, /pruefungsbloecke",
        "uhoffmann, Prüfungsblöcke, /pruefungsbloecke",
    )
    fun `the logo leads every Rolle to its first page`(
        kennung: String,
        title: String,
        path: String,
    ) {
        login(kennung)
        open("/gibt-es-nicht")
        assertThat(heading()).hasText("Seite nicht gefunden")

        // Screen readers read "sigma".
        link("sigma").press("Enter")

        assertThat(heading()).hasText(title)
        assertThat(page.url()).isEqualTo(server.url() + path)
        assertThat(link(title)).hasAttribute("aria-current", "page")
    }

    @Test
    fun `the login page shows the logo as an image`() {
        newPage()
        open("/login")

        assertThat(page.getByRole(AriaRole.IMG, named("sigma"))).isVisible()
        assertThat(page.getByRole(AriaRole.NAVIGATION)).hasCount(0)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the first link leads past the bar to the content`(javaScript: Boolean) {
        newPage(javaScript = javaScript)
        open("/login")
        page.keyboard().press("Tab")
        assertThat(link("Zum Inhalt")).isFocused()
        assertThat(link("Zum Inhalt")).isInViewport()
        page.keyboard().press("Enter")
        page.keyboard().press("Tab")
        assertThat(page.getByLabel("Kennung")).isFocused()
        assertThat(link("Zum Inhalt")).not().isInViewport()

        login("uhoffmann", javaScript = javaScript)
        assertThat(link("Zum Inhalt")).not().isInViewport()
        page.keyboard().press("Tab")
        assertThat(link("Zum Inhalt")).isFocused()
        page.keyboard().press("Enter")
        page.keyboard().press("Tab")

        // The first link of the page itself.
        assertThat(link("Prüfungsblock anlegen")).isFocused()
    }

    @Test
    fun `the bar and the hint about the Sitzung stay visible while scrolling`() {
        login("uhoffmann")
        open(LONG_PAGE)
        assertThat(hint()).isEmpty()
        val withoutHint = top(heading())
        showHint()
        // The hint takes its place only now.
        assertThat(top(heading())).isGreaterThan(withoutHint)

        scrollDown()

        listOf(link("sigma"), link("Prüfungsblöcke"), button("Abmelden"), hint()).forEach {
            assertThat(it).isInViewport()
        }
        assertThat(button("Verlängern")).isInViewport()
        assertThat(top(hint())).isEqualTo(0)
        // The bar is next to the content and the hint does not cover it.
        val bar = box(page.locator(".leiste"))
        assertThat(bar.width).isEqualTo(240.0)
        assertThat(box(hint()).x).isGreaterThanOrEqualTo(bar.width)
    }

    @Test
    fun `on a narrow screen the bar scrolls away and the hint stays`() {
        login("uhoffmann", width = 320)
        open(LONG_PAGE)
        assertThat(box(page.locator(".leiste")).width).isEqualTo(320.0)
        showHint()

        scrollDown()

        assertThat(link("sigma")).not().isInViewport()
        assertThat(button("Abmelden")).not().isInViewport()
        assertThat(hint()).isInViewport()
        assertThat(button("Verlängern")).isInViewport()
    }

    @Test
    fun `in a low window the bar itself scrolls to the button for the logout`() {
        login("uhoffmann", height = 200)
        assertThat(button("Abmelden")).not().isInViewport()

        // The logo, the entry of the navigation and the button.
        button("Abmelden").focus()

        assertThat(button("Abmelden")).isInViewport()
        page.keyboard().press("Enter")
        assertThat(page.getByText("Sie sind abgemeldet.")).isVisible()
    }

    /** The clock of the browser asks the server again after a minute. */
    private fun showHint() {
        clock.advance(Duration.ofMinutes(26))
        page.clock().runFor(Duration.ofMinutes(1).toMillis())
        assertThat(hint()).containsText("Ihre Sitzung endet um")
    }

    private fun scrollDown() {
        page.evaluate("scrollTo(0, document.documentElement.scrollHeight)")
        assertThat(heading()).not().isInViewport()
    }

    private fun newPage(
        javaScript: Boolean = true,
        width: Int = 1280,
        height: Int = 720,
    ) {
        val options =
            Browser
                .NewContextOptions()
                .setJavaScriptEnabled(javaScript)
                .setViewportSize(width, height)
        page = browser.newContext(options).newPage()
        page.clock().install()
    }

    private fun login(
        kennung: String,
        javaScript: Boolean = true,
        width: Int = 1280,
        height: Int = 720,
    ) {
        newPage(javaScript, width, height)
        open("/")
        page.getByLabel("Kennung").fill(kennung)
        page.getByLabel("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    private fun open(path: String) {
        page.navigate(server.url() + path)
        // The script has asked for the status once.
        page.waitForLoadState(LoadState.NETWORKIDLE)
    }

    private fun box(element: Locator) = checkNotNull(element.boundingBox())

    private fun top(element: Locator) = box(element).y.toInt()

    private fun hint() = page.locator("#sitzung-hinweis")

    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    private fun link(name: String) = page.getByRole(AriaRole.LINK, named(name))

    private fun button(name: String) = page.getByRole(AriaRole.BUTTON, named(name))

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    private companion object {
        /** The form with all Studiengaenge. */
        const val LONG_PAGE = "/pruefungsblock/anlegen"
    }
}
