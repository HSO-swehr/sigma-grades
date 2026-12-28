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
import sigma.domain.BewertungArt
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockStammdaten
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/** The heading, the link to the page and its button. */
private const val TITLE = "Prüfungsblock abschließen"
private const val CANCEL = "Abbrechen"
private const val HINT_BEFORE = "Studierende sehen die Bewertungen erst nach dem Abschluss."
private const val HINT_AFTER = "Korrekturen macht nur noch das Prüfungsamt."
private const val NOTICE =
    "Der Prüfungsblock wurde abgeschlossen. Die Studierenden sehen jetzt ihre Bewertungen."
private const val NAME = "Analysis"
private val ID = pruefungsblockId(1)
private const val URL = "/pruefungsblock/00000000-0000-0000-0000-000000000001"

/** The Pruefer is tfischer. */
private val KLAUSUR =
    PruefungsblockStammdaten(
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf(NAME),
        pruefer = setOf(kennung("tfischer")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B"),
    )

/** Closing a Pruefungsblock (user story U10) in a browser, only operated with the keyboard. */
class PruefungsblockAbschliessenUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database, clock = TestClock())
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
    fun `a Pruefer closes a Pruefungsblock with the keyboard`(javaScript: Boolean) {
        store(PruefungsblockAngelegt(KLAUSUR), entered("100001"), entered("100002"))
        login(javaScript = javaScript)
        press(link(NAME))
        assertThat(heading()).hasText(NAME)
        assertThat(page.getByText(HINT_BEFORE)).isVisible()
        assertAccessible(javaScript)
        press(link(TITLE))

        assertThat(heading()).hasText(TITLE)
        assertThat(path()).isEqualTo("$URL/abschliessen")
        assertThat(page.getByText("Dieser Prüfungsblock hat 2 Bewertungen.")).isVisible()
        assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(arrayOf("100002", "100001"))
        assertThat(alert()).hasCount(0)
        assertAccessible(javaScript)
        // The way back closes nothing.
        press(link(CANCEL))
        assertThat(heading()).hasText(NAME)
        assertThat(page.getByText("Bewertungen eingetragen", exactly)).isVisible()
        press(link(TITLE))
        // The table comes before the button.
        tabTo(region("Bewertungen: 2"))
        press(button(TITLE))

        assertThat(heading()).hasText(NAME)
        assertThat(path()).isEqualTo(URL)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(NOTICE)
        assertThat(page.getByText("abgeschlossen", exactly)).isVisible()
        assertThat(page.getByText(HINT_AFTER)).isVisible()
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(1)
        assertThat(link(TITLE)).hasCount(0)
        assertAccessible(javaScript)
    }

    @Test
    fun `the page with each alert and the pages without a button are accessible`() {
        store(PruefungsblockAngelegt(KLAUSUR))
        login()
        open()
        assertThat(page.getByText("Dieser Prüfungsblock hat keine Bewertungen.")).isVisible()
        assertThat(button(TITLE)).hasCount(0)
        assertAccessible()

        store(entered("100001"))
        open()
        assertThat(page.getByText("Dieser Prüfungsblock hat 1 Bewertung.")).isVisible()
        // Somebody else enters another one, so the first attempt closes nothing.
        store(entered("100002"))
        press(button(TITLE))
        assertThat(heading()).hasText(TITLE)
        assertThat(alert()).containsText("Der Prüfungsblock wurde nicht abgeschlossen")
        assertThat(page.getByRole(AriaRole.ROWHEADER)).hasCount(2)
        assertAccessible()

        // Another tab of the same Sitzung is faster.
        val first = page
        page = first.context().newPage()
        open()
        press(button(TITLE))
        assertThat(heading()).hasText(NAME)
        page = first
        press(button(TITLE))
        assertThat(alert()).containsText("Der Prüfungsblock wurde inzwischen abgeschlossen.")
        assertThat(button(TITLE)).hasCount(0)
        assertAccessible()

        open()
        assertThat(alert()).hasCount(0)
        assertThat(page.getByText("Dieser Prüfungsblock ist abgeschlossen.")).isVisible()
        assertAccessible()
        press(link("Zurück: $NAME"))
        assertThat(heading()).hasText(NAME)
    }

    @Test
    fun `on a narrow screen only the table scrolls sideways`() {
        // German has long words. WCAG 2.1 asks for this at a width of 320 CSS pixels
        // (criterion 1.4.10).
        val word = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
        val long = KLAUSUR.copy(namen = listOf("$word-".repeat(3) + "Grundlagen", word))
        execute(
            database.asMigration(),
            "UPDATE benutzer SET nachname = 'Wirtschaftsingenieurwesen-Elektrotechnik' " +
                "WHERE kennung = 'amueller'",
        )
        store(PruefungsblockAngelegt(long), entered("100001"))
        login(width = 320)
        open()
        assertThat(button(TITLE)).isVisible()
        assertThat(region("Bewertungen: 1").evaluate("e => e.scrollWidth > e.clientWidth"))
            .isEqualTo(true)
        assertFitsScreen()

        store(entered("100002"))
        press(button(TITLE))
        assertThat(alert()).isVisible()
        assertFitsScreen()

        press(button(TITLE))
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(NOTICE)
        assertFitsScreen()
        open()
        assertThat(page.getByText("Dieser Prüfungsblock ist abgeschlossen.")).isVisible()
        assertFitsScreen()
    }

    private fun open() {
        page.navigate("${server.url()}$URL/abschliessen")
        assertThat(heading()).hasText(TITLE)
    }

    private fun entered(matrikelnummer: String) =
        BewertungEingetragen(matrikelnummer(matrikelnummer), Bewertung.NOTE_1_3)

    /** Writes the events for the Pruefungsblock, without the browser. */
    private fun store(vararg events: PruefungsblockEvent) {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
        val outcome =
            repository.change(
                ID,
                aenderungsvorgang,
            ) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    /** Only the table may be wider than the screen. It scrolls within its region. */
    private fun assertFitsScreen() {
        page.waitForLoadState()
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
    }

    private fun login(
        javaScript: Boolean = true,
        width: Int = 1280,
    ) {
        val options =
            Browser.NewContextOptions().setJavaScriptEnabled(javaScript).setViewportSize(width, 720)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        page.getByLabel("Kennung").fill("tfischer")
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

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun link(name: String) =
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true))

    private fun region(name: String) =
        page.getByRole(AriaRole.REGION, Page.GetByRoleOptions().setName(name).setExact(true))

    /** The message of the page. The layout has another alert for the end of the Sitzung. */
    private fun alert() = page.locator("main [role=alert]")

    /** The heading of the page. There are others below it. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
