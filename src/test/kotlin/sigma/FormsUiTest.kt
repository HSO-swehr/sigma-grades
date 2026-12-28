package sigma

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import java.time.Clock

/** What several forms share (user story U33): "Abbrechen" and the help about the Excel file. */
class FormsUiTest {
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

    @Test
    fun `Abbrechen leads back and saves nothing`() {
        create()
        create(CLOSED_ID, ENTERED, PruefungsblockAbgeschlossen(1))
        val before = events()
        val pages =
            mapOf(
                "/pruefungsblock/anlegen" to LIST,
                "$PRUEFUNGSBLOCK/aendern" to PRUEFUNGSBLOCK,
                "$PRUEFUNGSBLOCK/entfernen" to PRUEFUNGSBLOCK,
                "$PRUEFUNGSBLOCK/hochladen" to PRUEFUNGSBLOCK,
                "$LIST/importieren" to LIST,
                "$CLOSED/abschluss-aufheben" to CLOSED,
                "$CLOSED/bewertung-hinzufuegen" to CLOSED,
                "$CLOSED/bewertung/2/aendern" to CLOSED,
                "$CLOSED/bewertung/2/loeschen" to CLOSED,
            )
        login()

        pages.forEach { (path, back) ->
            open(path)
            val namen = page.getByLabel("Namen", Page.GetByLabelOptions().setExact(true))
            if (namen.count() > 0) namen.fill("Something else")

            page.getByRole(AriaRole.LINK, named("Abbrechen")).press("Enter")

            page.waitForURL(server.url() + back)
        }

        assertThat(events()).isEqualTo(before)
    }

    @ParameterizedTest
    @CsvSource(
        "$PRUEFUNGSBLOCK/hochladen, Erlaubte Bewertungen, true",
        "$PRUEFUNGSBLOCK/hochladen, Erlaubte Bewertungen, false",
        "$LIST/importieren, Eine Zeile ohne ID, true",
        "$LIST/importieren, Eine Zeile ohne ID, false",
    )
    fun `the help shows the details without moving a button`(
        path: String,
        text: String,
        javaScript: Boolean,
    ) {
        create()
        login(javaScript)
        open(path)
        val help = page.getByText("Aufbau der Datei")
        val details = page.getByText(text)
        val button = page.getByRole(AriaRole.BUTTON, named("Datei prüfen"))
        val top = { checkNotNull(button.boundingBox()).y }
        val place = top()

        assertThat(page.getByLabel("Excel-Datei")).hasAccessibleDescription(
            checkNotNull(page.locator("#datei-hinweis").textContent()),
        )
        assertThat(details).isHidden()

        // It stays while the mouse is on the help.
        help.hover()
        assertThat(details).isVisible()
        assertThat(top()).isEqualTo(place)
        details.hover()
        assertThat(details).isVisible()
        page.mouse().move(0.0, 0.0)
        assertThat(details).isHidden()

        // After a click it stays without the mouse. The Enter key closes and opens it.
        help.click()
        page.mouse().move(0.0, 0.0)
        assertThat(details).isVisible()
        assertThat(top()).isEqualTo(place)
        page.keyboard().press("Enter")
        assertThat(details).isHidden()
        page.keyboard().press("Enter")
        assertThat(details).isVisible()
    }

    private fun create(
        id: PruefungsblockId = PRUEFUNGSBLOCK_ID,
        vararg events: PruefungsblockEvent,
    ) {
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
            .change(id, aenderungsvorgang) {
                ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(STAMMDATEN)) + events)
            }
    }

    private fun events(): Int =
        database.asMigration().connection.use { connection ->
            connection
                .createStatement()
                .executeQuery(
                    "SELECT count(*) FROM pruefungsblock_events",
                ).use {
                    it.next()
                    it.getInt(1)
                }
        }

    private fun login(javaScript: Boolean = true) {
        // So high that the browser does not scroll between the help and its text.
        val options =
            Browser
                .NewContextOptions()
                .setJavaScriptEnabled(javaScript)
                .setViewportSize(1280, 1200)
        page = browser.newContext(options).newPage()
        open("/")
        page.getByLabel("Kennung").fill("uhoffmann")
        page.getByLabel("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    private fun open(path: String) {
        page.navigate(server.url() + path)
        page.waitForLoadState()
    }

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    private companion object {
        const val PRUEFUNGSBLOCK = "/pruefungsblock/00000000-0000-0000-0000-000000000001"
        const val LIST = "/pruefungsbloecke"

        val CLOSED_ID = pruefungsblockId(2)
        val CLOSED = "/pruefungsblock/$CLOSED_ID"
        val ENTERED = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)
    }
}
