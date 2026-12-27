package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.FilePayload
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockId
import sigma.domain.Vorgang
import java.nio.file.Files
import java.time.Clock

private const val TITLE = "Bewertungen hochladen"
private const val NAME = "Algorithmen und Datenstrukturen"
private const val ACCEPTED =
    "Die Datei enthält keine Fehler: 10 Bewertungen. Es wurde nichts gespeichert."
private const val ERRORS = "Fehler in der Datei: 8 Zeilen"
private const val DEVIATIONS = "Abweichende Namen: 1 Zeile"
private const val NOT_XLSX = "Die Datei ist keine lesbare .xlsx-Datei."
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/**
 * The upload of Bewertungen (user story U8) in a browser, only operated with the keyboard. The
 * database has the test data, to which the example files refer: the Pruefer sfink2 is assigned to
 * the Pruefungsblock "Algorithmen und Datenstrukturen".
 */
class BewertungHochladenUiTest {
    private val database = TestDatabase().withTestdaten()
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
    fun `a Pruefer checks the valid example file with the keyboard`(javaScript: Boolean) {
        login(javaScript = javaScript)
        tabTo(link("Meine Prüfungsblöcke"))
        page.keyboard().press("Enter")
        tabTo(link(NAME))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(NAME)
        assertAccessible(javaScript)
        tabTo(link(TITLE))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(TITLE)
        assertThat(path()).isEqualTo(uploadUrl(pruefungsblock()))
        assertThat(page.getByText("Erlaubte Bewertungen: 1,0; 1,3;")).isVisible()
        assertAccessible(javaScript)
        choose(example(UploadExamples.VALID))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(TITLE)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(ACCEPTED)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        assertThat(alert()).hasCount(0)
        // The address says nothing about the file.
        assertThat(path()).isEqualTo(uploadUrl(pruefungsblock()))
        assertAccessible(javaScript)
        // The way back.
        tabTo(link("Zurück zum Prüfungsblock"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(NAME)
        assertThat(page.getByText("ohne Bewertungen")).isVisible()
    }

    @Test
    fun `both tables of a rejected file are reached with the keyboard`() {
        open()
        choose(example(UploadExamples.ERRORS))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(TITLE)
        assertThat(alert()).containsText("Die Datei wurde nicht angenommen: 8 Zeilen enthalten")
        assertThat(alert()).containsText("Unbekannte Matrikelnummern: Bitte lassen Sie diese")
        tabTo(region(ERRORS))
        assertThat(table(ERRORS)).containsText("Matrikelnummer: „999999“ ist nicht bekannt.")
        assertThat(table(ERRORS)).containsText("Matrikelnummer: Sie steht schon in Zeile 2.")
        assertThat(table(ERRORS)).containsText("Die Zelle ist als Datum formatiert.")
        tabTo(region(DEVIATIONS))
        assertThat(table(DEVIATIONS)).containsText("Lena Kiefer")
        assertThat(table(DEVIATIONS)).containsText("Paul Fichte")
        assertThat(page.getByRole(AriaRole.TABLE).getByRole(AriaRole.LINK)).hasCount(0)
        assertThat(page.getByRole(AriaRole.STATUS)).hasCount(0)
        assertAccessible()
        // The form is still there for the corrected file.
        choose(example(UploadExamples.VALID))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(ACCEPTED)
    }

    @Test
    fun `the link to the template starts a download`() {
        open()
        tabTo(link("Leere Vorlage herunterladen (.xlsx)"))

        val download = page.waitForDownload { page.keyboard().press("Enter") }

        assertThat(download.suggestedFilename()).isEqualTo("bewertungen-vorlage.xlsx")
        assertThat(Files.readAllBytes(download.path()))
            .isEqualTo(Files.readAllBytes(UploadExamples.templateFile))
        // The page stays where it is.
        assertThat(heading()).hasText(TITLE)
    }

    @Test
    fun `errors of a file, a file that is too large and the page without a form are accessible`() {
        open()

        // Without a file.
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(TITLE)
        assertThat(alert()).hasText("Bitte wählen Sie eine Datei aus.")
        assertAccessible()

        // The error leads to the field.
        choose(FilePayload("bewertungen.xlsx", XLSX, "Das ist keine Excel-Datei.".toByteArray()))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText(NOT_XLSX)
        assertThat(alert()).containsText("Die Datei wurde nicht angenommen.")
        assertAccessible()
        tabTo(alert().getByRole(AriaRole.LINK))
        page.keyboard().press("Enter")
        assertThat(field("Excel-Datei")).isFocused()

        // A missing column names the template.
        choose(xlsx(listOf(UPLOAD_HEADERS - "Bewertung", listOf(100001, "Anna", "Ahorn"))))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText("In der ersten Zeile fehlt die Spalte Bewertung.")
        assertThat(alert().getByRole(AriaRole.LINK)).hasText(
            arrayOf("In der ersten Zeile fehlt die Spalte Bewertung.", "Vorlage"),
        )
        assertAccessible()

        // Too large.
        choose(
            FilePayload(
                "bewertungen.xlsx",
                XLSX,
                ByteArray(6 * 1024 * 1024) { (it % 251).toByte() },
            ),
        )
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Datei zu groß")
        assertAccessible()

        // After the Abschluss.
        abschliessen()
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        assertThat(heading()).hasText(TITLE)
        assertThat(page.getByText("Dieser Prüfungsblock ist abgeschlossen.")).isVisible()
        assertThat(field("Excel-Datei")).hasCount(0)
        assertThat(button("Datei prüfen")).hasCount(0)
        assertAccessible()
        tabTo(link("Zurück zum Prüfungsblock"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(NAME)
        assertThat(link(TITLE)).hasCount(0)
    }

    @Test
    fun `on a narrow screen no page of the upload scrolls sideways`() {
        // German has long words, and a cell can contain anything.
        val word = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
        val long = "$word-".repeat(3) + "Grundlagen"
        val file =
            bewertungen(
                listOf(long, long, long, long),
                // A name that is not too long, so that it is compared.
                listOf(100001, word, word, "1,34"),
                listOf(999999, "Erika", "Muster", "1,0"),
            )

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        open(width = 320)
        assertFitsScreen()
        choose(FilePayload("bewertungen.xlsx", XLSX, zip(mapOf("text.txt" to ByteArray(1)))))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText(NOT_XLSX)
        assertFitsScreen()

        choose(file)
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText("3 Zeilen enthalten Fehler")
        assertFitsScreen()
        // The tables are wider than the screen and scroll in their regions, with the keyboard.
        val errors = region("Fehler in der Datei: 3 Zeilen")
        assertThat(errors.evaluate("e => e.scrollWidth > e.clientWidth")).isEqualTo(true)
        tabTo(errors)
        page.keyboard().press("ArrowRight")
        assertThat(scrollsRight(errors)).isTrue()
        tabTo(region(DEVIATIONS))
        assertFitsScreen()
        assertAccessible()

        choose(example(UploadExamples.VALID))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText(ACCEPTED)
        assertFitsScreen()

        abschliessen()
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        assertThat(page.getByText("Dieser Prüfungsblock ist abgeschlossen.")).isVisible()
        assertFitsScreen()
    }

    /** Logs in as the assigned Pruefer and opens the page for the upload. */
    private fun open(width: Int = 1280) {
        login(width = width)
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        assertThat(heading()).hasText(TITLE)
    }

    private fun pruefungsblock(): PruefungsblockId =
        database.asApplication().connection.use { connection ->
            val query = "SELECT id::text FROM pruefungsblock WHERE namen = ARRAY['$NAME']"
            connection.createStatement().executeQuery(query).use {
                check(it.next())
                PruefungsblockId.of(it.getString(1))!!
            }
        }

    /** Enters a Bewertung and closes the Pruefungsblock, without the browser. */
    private fun abschliessen() {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val vorgang = Vorgang(kennung("sfink2"), BenutzerRolle.Pruefer, "Test")
        val events =
            listOf(
                BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
                PruefungsblockAbgeschlossen(1),
            )
        val outcome =
            repository.change(
                pruefungsblock(),
                vorgang,
            ) { ActionOutcome.Accepted(events) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun example(name: String): ByteArray = UploadExamples.file(name)

    /**
     * Reaches the field with the keyboard. The dialog of the browser for choosing a file cannot
     * be operated here, so the test hands the file over.
     */
    private fun choose(file: ByteArray) = choose(FilePayload("bewertungen.xlsx", XLSX, file))

    private fun choose(file: FilePayload) {
        tabTo(field("Excel-Datei"))
        field("Excel-Datei").setInputFiles(file)
    }

    /** The page itself is not wider than the screen. Only the tables may be, in their regions. */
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
        field("Kennung").fill("sfink2")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Startseite")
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

    /**
     * The browser scrolls after the key was handled. The Content Security Policy forbids
     * `waitForFunction`, which evaluates a string inside the page.
     */
    private fun scrollsRight(region: Locator): Boolean {
        repeat(50) {
            if ((region.evaluate("e => e.scrollLeft") as Number).toDouble() > 0) return true
            page.waitForTimeout(100.0)
        }
        return false
    }

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) =
        page.getByRole(AriaRole.BUTTON, Page.GetByRoleOptions().setName(name))

    private fun link(name: String) =
        page.getByRole(AriaRole.LINK, Page.GetByRoleOptions().setName(name).setExact(true))

    /** The caption is the name of the table and of the region in which it scrolls. */
    private fun table(caption: String) =
        page.getByRole(AriaRole.TABLE, Page.GetByRoleOptions().setName(caption).setExact(true))

    private fun region(caption: String) =
        page.getByRole(AriaRole.REGION, Page.GetByRoleOptions().setName(caption).setExact(true))

    /** The message of the page. The layout has another alert for the end of the Sitzung. */
    private fun alert() = page.locator("main [role=alert]")

    private fun heading() = page.getByRole(AriaRole.HEADING)

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
