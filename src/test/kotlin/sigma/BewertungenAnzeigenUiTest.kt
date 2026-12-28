package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAngelegt
import java.time.Clock

/** The Bewertungen on the page of a Pruefungsblock (user story U9) in a browser. */
class BewertungenAnzeigenUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @Test
    fun `on a narrow screen only the table scrolls, in a region for the keyboard`() {
        val word = "Wirtschaftsingenieurwesen-Elektrotechnik"
        execute(
            database.asMigration(),
            "UPDATE benutzer SET nachname = '$word', vorname = '$word' WHERE kennung = 'amueller'",
        )
        store()
        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        val options = Browser.NewContextOptions().setViewportSize(320, 720)
        val page = browser.newContext(options).newPage()
        page.navigate(server.url() + "/login?ziel=/pruefungsblock/$PRUEFUNGSBLOCK_ID")
        page.getByLabel("Kennung").fill("tfischer")
        page.getByLabel("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")

        assertThat(page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1)))
            .hasText(STAMMDATEN.namen.joinToString(", "))
        assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(arrayOf("100001", "999999"))
        assertThat(page.getByText("nicht im Benutzerverzeichnis")).isVisible()
        // The text is there before the stylesheet.
        page.waitForLoadState()
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        assertThat(AxeBuilder(page).analyze().violations).isEmpty()
        // The table is wider than the screen, and the keyboard scrolls it.
        val named = Page.GetByRoleOptions().setName("Bewertungen: 2").setExact(true)
        val region = page.getByRole(AriaRole.REGION, named)
        assertThat(page.getByRole(AriaRole.TABLE, named)).isVisible()
        assertThat(region.evaluate("e => e.scrollWidth > e.clientWidth")).isEqualTo(true)
        repeat(20) {
            if (region.evaluate("e => e === document.activeElement") != true) {
                page.keyboard().press("Tab")
            }
        }
        assertThat(region).isFocused()
        assertThat(page.getByRole(AriaRole.TABLE).getByRole(AriaRole.LINK)).hasCount(0)
    }

    private fun store() {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
        val events =
            listOf(
                PruefungsblockAngelegt(STAMMDATEN.copy(pruefer = setOf(kennung("tfischer")))),
                BewertungEingetragen(matrikelnummer("999999"), Bewertung.KRANK),
                BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3),
            )
        val outcome =
            repository.change(
                PRUEFUNGSBLOCK_ID,
                aenderungsvorgang,
            ) { ActionOutcome.Accepted(events) }
        check(outcome is ActionOutcome.Accepted)
    }
}
