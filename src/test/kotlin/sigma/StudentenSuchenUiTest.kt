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

private const val STUDENTEN = "/studenten"
private const val SEARCH = "Name oder Matrikelnummer"
private const val NOTHING = "Bitte geben Sie einen Namen oder eine Matrikelnummer ein."
private const val WINTER = "Wintersemester 2026/27"
private const val KLAUSUR = "Analysis, Mathematik 1"

/**
 * The Pruefungsamt searches for students and looks at one of them (user story U17) in a browser,
 * only operated with the keyboard. Anna Müller and two others have Bewertungen, see
 * [KorrekturServer.restore].
 */
class StudentenSuchenUiTest {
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
    fun `the Pruefungsamt finds a student, opens a Pruefungsblock and gets back to the search`(
        javaScript: Boolean,
    ) {
        login(javaScript)
        press(link("Studierende"))
        assertThat(heading()).hasText("Studierende")
        assertThat(page.getByText(NOTHING)).isVisible()
        assertAccessible(javaScript)

        tabTo(field(SEARCH))
        page.keyboard().type("mueller")
        page.keyboard().press("Enter")

        fun assertFound() {
            assertThat(table("Treffer: 1")).isVisible()
            assertThat(field(SEARCH)).hasValue("mueller")
            assertThat(path()).isEqualTo(STUDENTEN)
        }
        assertFound()
        assertAccessible(javaScript)

        press(link("Müller, Anna"))
        assertThat(heading()).hasText("Anna Müller")
        assertThat(path()).isEqualTo("$STUDENTEN/amueller")
        tabTo(region(WINTER))
        assertThat(rows(WINTER)).hasCount(3)
        assertThat(rows(WINTER).nth(1)).containsText("$KLAUSUR 01.02.2027 abgeschlossen 1,3")
        assertAccessible(javaScript)

        press(link(KLAUSUR))
        assertThat(heading()).hasText(KLAUSUR)
        page.goBack()
        assertThat(heading()).hasText("Anna Müller")
        press(link("Zurück: Studierende"))
        assertFound()

        press(button("Suche zurücksetzen"))
        assertThat(page.getByText(NOTHING)).isVisible()
        assertThat(field(SEARCH)).hasValue("")
        assertThat(path()).isEqualTo(STUDENTEN)
    }

    @Test
    fun `two tabs with two students stay apart`() {
        login()
        val tabs =
            listOf("amueller" to "Anna Müller", "rlefevre" to "René Lefèvre").map {
                page.context().newPage().apply {
                    navigate(
                        "${server.url()}$STUDENTEN/${it.first}",
                    )
                } to
                    it.second
            }

        tabs.forEach { (tab, name) ->
            tab.reload()
            assertThat(tab.getByRole(AriaRole.HEADING, level(1))).hasText(name)
        }
    }

    // ---------- Helpers ----------

    private fun login(javaScript: Boolean = true) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill("uhoffmann")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
        page.waitForLoadState()
    }

    private fun press(target: Locator) {
        tabTo(target)
        page.keyboard().press("Enter")
    }

    private fun tabTo(target: Locator) {
        // A page is there before its scripts and its stylesheet.
        target.waitFor()
        page.waitForLoadState()
        repeat(50) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) = page.getByRole(AriaRole.BUTTON, named(name))

    private fun link(name: String) = page.getByRole(AriaRole.LINK, named(name))

    /** The caption is the name of the table and of the region in which it scrolls. */
    private fun table(caption: String) = page.getByRole(AriaRole.TABLE, named(caption))

    private fun region(caption: String) = page.getByRole(AriaRole.REGION, named(caption))

    private fun rows(caption: String) = table(caption).getByRole(AriaRole.ROW)

    private fun heading() = page.getByRole(AriaRole.HEADING, level(1))

    private fun level(level: Int) = Page.GetByRoleOptions().setLevel(level)

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        page.waitForLoadState()
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
