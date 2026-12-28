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
import sigma.KorrekturServer.Companion.GROSS
import sigma.KorrekturServer.Companion.GROSS_NUMMER
import sigma.KorrekturServer.Companion.KLAUSUR_URL
import sigma.KorrekturServer.Companion.LEFEVRE
import sigma.KorrekturServer.Companion.LEFEVRE_NUMMER
import sigma.KorrekturServer.Companion.MUELLER_NUMMER
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.BewertungGeloescht

private const val ADD = "Bewertung hinzufügen"
private const val CHANGE = "Bewertung ändern"
private const val DELETE = "Bewertung löschen"
private const val SAVE_BUTTON = "Änderung speichern"
private const val DELETE_BUTTON = "Endgültig löschen"
private const val NAMEN = "Analysis, Mathematik 1"

/** The Korrektur of single Bewertungen (user story U15) in a browser, only with the keyboard. */
class KorrekturUiTest {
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
    fun `the Pruefungsamt adds a Bewertung with the keyboard`(javaScript: Boolean) {
        login(javaScript)
        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        press(link(ADD))

        assertThat(heading()).hasText(ADD)
        assertThat(path()).isEqualTo("$KLAUSUR_URL/bewertung-hinzufuegen")
        assertThat(alert()).hasCount(0)
        assertAccessible(javaScript)
        tabTo(field("Matrikelnummer"))
        page.keyboard().type("100003")
        tabTo(field("Bewertung"))
        page.keyboard().type("2,7")
        tabTo(field("Begründung"))
        page.keyboard().type("Nachgereichte Klausur")
        press(button("Weiter"))

        // The name shows that the Matrikelnummer was wrong. The Enter key in a field saves nothing.
        assertThat(heading()).hasText("Bewertung prüfen")
        assertThat(page.getByText("Karl-Heinz Schmidt-Schulz", exactly)).isVisible()
        assertThat(page.getByText("Nachgereichte Klausur", exactly)).isVisible()
        assertAccessible(javaScript)
        press(button("Eingaben ändern"))
        assertThat(heading()).hasText(ADD)
        assertThat(field("Bewertung")).hasValue("2,7")
        assertThat(field("Begründung")).hasValue("Nachgereichte Klausur")
        tabTo(field("Matrikelnummer"))
        assertThat(field("Matrikelnummer")).hasValue("100003")
        page.keyboard().press("Control+A")
        page.keyboard().type("100004")
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Bewertung prüfen")
        assertThat(page.getByText("Maria Luisa Weber", exactly)).isVisible()
        assertThat(server.newEvents()).isEmpty()
        press(button(ADD))

        assertThat(heading()).hasText(NAMEN)
        assertThat(path()).isEqualTo(KLAUSUR_URL)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Die Bewertung wurde hinzugefügt.")
        assertAccessible(javaScript)
        assertThat(server.newEvents())
            .containsExactly(BewertungEingetragen(matrikelnummer("100004"), Bewertung.NOTE_2_7))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt changes a Bewertung with the keyboard`(javaScript: Boolean) {
        login(javaScript)
        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        assertAccessible(javaScript)
        // The links of the rows differ for screen readers.
        press(link("Ändern (René Lefèvre 100002)"))

        assertThat(heading()).hasText(CHANGE)
        assertThat(path()).isEqualTo("$KLAUSUR_URL/bewertung/$LEFEVRE_NUMMER/aendern")
        assertThat(alert()).hasCount(0)
        assertAccessible(javaScript)
        // Whoever sends the empty form sees both errors, each at its field.
        press(button(SAVE_BUTTON))
        assertThat(alert()).containsText("Bitte korrigieren Sie diese Angaben:")
        assertThat(alert().getByRole(AriaRole.LISTITEM)).hasCount(2)
        assertThat(field("Neue Bewertung")).hasAccessibleDescription(
            "Fehler: Neue Bewertung: Bitte wählen Sie eine Bewertung.",
        )
        assertAccessible(javaScript)
        press(alert().getByRole(AriaRole.LINK).first())
        assertThat(field("Neue Bewertung")).isFocused()
        page.keyboard().type("2,3")
        assertThat(field("Neue Bewertung")).hasValue("2,3")
        tabTo(field("Begründung"))
        page.keyboard().type("Punkte falsch")
        // In this field the Enter key begins a new line. It becomes a space.
        page.keyboard().press("Enter")
        page.keyboard().type("addiert")
        press(button(SAVE_BUTTON))

        assertThat(heading()).hasText(NAMEN)
        assertThat(path()).isEqualTo(KLAUSUR_URL)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Die Bewertung wurde geändert.")
        assertAccessible(javaScript)
        assertThat(server.valid()).containsExactly("100001 1,3", "100002 2,3", "100005 krank")
        assertThat(server.korrekturen().single()).endsWith("|Punkte falsch addiert")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt deletes the last Bewertung with the keyboard`(javaScript: Boolean) {
        server.write(
            BewertungGeloescht(LEFEVRE.matrikelnummer, LEFEVRE.bewertung),
            BewertungGeloescht(GROSS.matrikelnummer, GROSS.bewertung),
        )
        login(javaScript)
        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        press(link("Ändern (Anna Müller 100001)"))
        press(link(DELETE))

        assertThat(heading()).hasText(DELETE)
        assertThat(path()).isEqualTo("$KLAUSUR_URL/bewertung/$MUELLER_NUMMER/loeschen")
        assertThat(page.getByText("Das ist die letzte Bewertung")).isVisible()
        assertAccessible(javaScript)
        // The way back deletes nothing.
        press(link("Abbrechen"))
        assertThat(heading()).hasText(NAMEN)
        press(link("Ändern (Anna Müller 100001)"))
        press(link(DELETE))
        tabTo(field("Begründung"))
        page.keyboard().type("Falsche Person")
        press(button(DELETE_BUTTON))

        assertThat(heading()).hasText(NAMEN)
        assertThat(page.getByRole(AriaRole.STATUS))
            .hasText("Die letzte Bewertung wurde gelöscht und der Abschluss aufgehoben.")
        assertThat(page.getByText("ohne Bewertungen", exactly)).isVisible()
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        assertAccessible(javaScript)
        assertThat(server.valid()).isEmpty()
    }

    @Test
    fun `whoever was too late sees the current state and confirms again`() {
        login()
        open("$KLAUSUR_URL/bewertung/$GROSS_NUMMER/loeschen")
        tabTo(field("Begründung"))
        page.keyboard().type("Falsche Person")
        // Another tab of the same Sitzung is faster.
        val first = page
        page = first.context().newPage()
        listOf(MUELLER_NUMMER, LEFEVRE_NUMMER).forEach {
            open("$KLAUSUR_URL/bewertung/$it/loeschen")
            assertThat(page.getByText("Das ist die letzte Bewertung")).hasCount(0)
            tabTo(field("Begründung"))
            page.keyboard().type("Doppelt")
            press(button(DELETE_BUTTON))
            assertThat(heading()).hasText(NAMEN)
        }
        page = first

        press(button(DELETE_BUTTON))

        assertThat(alert()).containsText("weil sie inzwischen die letzte dieses Prüfungsblocks ist")
        assertThat(page.getByText("Das ist die letzte Bewertung")).isVisible()
        assertThat(field("Begründung")).hasValue("Falsche Person")
        assertAccessible()
        press(button(DELETE_BUTTON))
        assertThat(heading()).hasText(NAMEN)
        assertThat(server.valid()).isEmpty()
        assertThat(server.klausur().abgeschlossen).isFalse()
    }

    private fun login(javaScript: Boolean = true) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        page.getByLabel("Kennung").fill("uhoffmann")
        page.getByLabel("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    private fun open(path: String) {
        page.navigate(server.url() + path)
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

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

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
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
