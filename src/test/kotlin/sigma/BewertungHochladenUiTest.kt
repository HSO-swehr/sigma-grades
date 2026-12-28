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
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.Bewertung
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAbgeschlossen
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import java.nio.file.Files
import java.time.Clock

private const val TITLE = "Bewertungen hochladen"
private const val NAME = "Algorithmen und Datenstrukturen"
private const val PREVIEW = "Bewertungen prüfen"
private const val CHECK = "Datei prüfen"
private const val SAVE = "Bewertungen speichern"
private const val NAMES_CHECKED =
    "Ich habe die abweichenden Namen geprüft. Die Matrikelnummern stimmen."
private const val DELETION_WANTED = "Die wegfallenden Bewertungen sollen gelöscht werden."
private const val NOTHING_TO_SAVE = "Es gibt nichts zu speichern"
private const val ERRORS = "Fehler in der Datei: 8 Zeilen"
private const val DEVIATIONS = "Abweichende Namen: 1 Zeile"
private const val NOT_XLSX = "Die Datei ist keine lesbare .xlsx-Datei."
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/**
 * The upload of Bewertungen (user stories U8 and U9) in a browser, only operated with the
 * keyboard. The database has the test data, to which the example files refer: the Pruefer sfink2
 * is assigned to the Pruefungsblock "Algorithmen und Datenstrukturen".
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
    fun `a Pruefer uploads the example files with the keyboard`(javaScript: Boolean) {
        login(javaScript = javaScript)
        press(link(NAME))
        assertThat(heading()).hasText(NAME)
        assertAccessible(javaScript)
        press(link(TITLE))

        assertThat(heading()).hasText(TITLE)
        assertThat(path()).isEqualTo(uploadUrl(pruefungsblock()))
        press(page.getByText("Aufbau der Datei"))
        assertThat(page.getByText("Erlaubte Bewertungen: 1,0; 1,3;")).isVisible()
        assertAccessible(javaScript)
        choose(example(UploadExamples.VALID))
        press(button(CHECK))

        // The preview. Without JavaScript, too, the address says nothing about the file.
        assertThat(heading()).hasText(PREVIEW)
        assertThat(path()).isEqualTo(uploadUrl(pruefungsblock()))
        assertThat(page.getByText("10 neu, 0 geändert, 0 unverändert.")).isVisible()
        assertThat(alert()).hasCount(0)
        assertThat(page.getByRole(AriaRole.CHECKBOX)).hasCount(0)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(1)
        assertThat(rows("Alle Bewertungen der Datei: 10")).hasCount(11)
        assertAccessible(javaScript)
        // The link jumps over the table, so that the button is next.
        press(link("Zum Speichern"))
        page.keyboard().press("Tab")
        assertThat(button(SAVE)).isFocused()
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(NAME)
        assertThat(status()).hasText(
            "Die Bewertungen sind gespeichert: 10 neu, 0 geändert, 0 unverändert, 0 gelöscht.",
        )
        assertThat(page.getByText("Bewertungen eingetragen")).isVisible()
        assertThat(rows("Bewertungen: 10")).hasCount(11)
        assertAccessible(javaScript)

        // The second file, with everything that needs a confirmation.
        press(link(TITLE))
        assertThat(page.getByText("sind 10 Bewertungen gespeichert.")).isVisible()
        assertAccessible(javaScript)
        choose(example(UploadExamples.CHANGED))
        press(button(CHECK))
        assertThat(heading()).hasText(PREVIEW)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(4)
        assertThat(page.getByRole(AriaRole.TABLE).getByRole(AriaRole.LINK)).hasCount(0)
        assertAccessible(javaScript)
        // The links lead to the tables.
        press(link("Zu den abweichenden Namen"))
        page.keyboard().press("Tab")
        assertThat(region(DEVIATIONS)).isFocused()
        assertThat(table(DEVIATIONS)).containsText("Lena Fichte")
        press(button(SAVE))

        // Both are missing, and the links lead to the checkboxes.
        assertThat(heading()).hasText(PREVIEW)
        assertThat(alert()).containsText("Diese Bestätigungen fehlen:")
        assertThat(alert().getByRole(AriaRole.LINK)).hasCount(2)
        assertAccessible(javaScript)
        press(alert().getByRole(AriaRole.LINK).nth(1))
        assertThat(field(DELETION_WANTED)).isFocused()
        page.keyboard().press("Space")
        press(button(SAVE))
        assertThat(alert()).containsText("Diese Bestätigung fehlt:")
        assertThat(field(DELETION_WANTED)).isChecked()
        assertThat(field(NAMES_CHECKED)).not().isChecked()
        assertAccessible(javaScript)
        press(alert().getByRole(AriaRole.LINK))
        assertThat(field(NAMES_CHECKED)).isFocused()
        page.keyboard().press("Space")
        press(button(SAVE))

        assertThat(heading()).hasText(NAME)
        assertThat(status()).hasText(
            "Die Bewertungen sind gespeichert: 0 neu, 2 geändert, 6 unverändert, 2 gelöscht.",
        )
        assertThat(rows("Bewertungen: 8")).hasCount(9)
        assertThat(path()).isEqualTo("/pruefungsblock/${pruefungsblock()}")
    }

    @Test
    fun `an outdated preview, a file without changes and the Abschluss are accessible`() {
        open()
        choose(example(UploadExamples.VALID))
        press(button(CHECK))
        assertThat(heading()).hasText(PREVIEW)
        // Another tab of the same Sitzung is faster.
        val first = page
        page = first.context().newPage()
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        choose(example(UploadExamples.VALID))
        press(button(CHECK))
        press(button(SAVE))
        assertThat(heading()).hasText(NAME)

        // The first tab saves nothing, and nothing is left to save.
        page = first
        press(button(SAVE))
        assertThat(heading()).hasText(PREVIEW)
        assertThat(alert()).containsText("weil sich seit der Vorschau etwas geändert hat")
        assertThat(page.getByText(NOTHING_TO_SAVE)).isVisible()
        assertThat(button(SAVE)).hasCount(0)
        assertAccessible()

        // The way back to the choice of a file. The same file again changes nothing.
        press(link("Andere Datei wählen, ohne zu speichern"))
        assertThat(heading()).hasText(TITLE)
        choose(example(UploadExamples.VALID))
        press(button(CHECK))
        assertThat(alert()).hasCount(0)
        assertThat(page.getByText(NOTHING_TO_SAVE)).isVisible()
        assertThat(page.getByRole(AriaRole.CHECKBOX)).hasCount(0)
        assertAccessible()

        // The Abschluss between the preview and saving.
        press(link("Andere Datei wählen, ohne zu speichern"))
        choose(example(UploadExamples.CHANGED))
        press(button(CHECK))
        assertThat(heading()).hasText(PREVIEW)
        store(PruefungsblockAbgeschlossen(10))
        press(button(SAVE))
        assertThat(heading()).hasText(TITLE)
        assertThat(alert()).containsText("weil der Prüfungsblock inzwischen abgeschlossen wurde")
        assertThat(field("Excel-Datei")).hasCount(0)
        assertAccessible()
        press(link("Zurück: $NAME"))
        assertThat(rows("Bewertungen: 10")).hasCount(11)
    }

    @Test
    fun `both tables of a rejected file are reached with the keyboard`() {
        open()
        choose(example(UploadExamples.ERRORS))
        press(button(CHECK))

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
        assertThat(status()).hasCount(0)
        assertAccessible()
        // The form is still there for the corrected file.
        choose(example(UploadExamples.VALID))
        press(button(CHECK))
        assertThat(heading()).hasText(PREVIEW)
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
        press(button(CHECK))
        assertThat(heading()).hasText(TITLE)
        assertThat(alert()).hasText("Bitte wählen Sie eine Datei aus.")
        assertAccessible()

        // The error leads to the field.
        choose(FilePayload("bewertungen.xlsx", XLSX, "Das ist keine Excel-Datei.".toByteArray()))
        press(button(CHECK))
        assertThat(alert()).containsText(NOT_XLSX)
        assertThat(alert()).containsText("Die Datei wurde nicht angenommen.")
        assertAccessible()
        tabTo(alert().getByRole(AriaRole.LINK))
        page.keyboard().press("Enter")
        assertThat(field("Excel-Datei")).isFocused()

        // A missing column names the template.
        choose(xlsx(listOf(UPLOAD_HEADERS - "Bewertung", listOf(100001, "Anna", "Ahorn"))))
        press(button(CHECK))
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
        press(button(CHECK))
        assertThat(heading()).hasText("Datei zu groß")
        assertAccessible()

        // After the Abschluss.
        store(
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
            PruefungsblockAbgeschlossen(1),
        )
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        assertThat(heading()).hasText(TITLE)
        assertThat(page.getByText("Dieser Prüfungsblock ist abgeschlossen.")).isVisible()
        assertThat(field("Excel-Datei")).hasCount(0)
        assertThat(button(CHECK)).hasCount(0)
        assertAccessible()
        press(link("Zurück: $NAME"))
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
        press(button(CHECK))
        assertThat(alert()).containsText(NOT_XLSX)
        assertFitsScreen()

        choose(file)
        press(button(CHECK))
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

        // The preview with all four tables and the alert, with long names on both sides.
        execute(
            database.asMigration(),
            "UPDATE benutzer SET vorname = '$word', nachname = '$word' " +
                "WHERE matrikelnummer IN ('100001', '100002')",
        )
        store(
            BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_0),
            BewertungEingetragen(matrikelnummer("100002"), Bewertung.TAEUSCHUNG),
        )
        page.navigate(server.url() + uploadUrl(pruefungsblock()))
        assertThat(page.getByText("sind 2 Bewertungen gespeichert.")).isVisible()
        assertFitsScreen()
        val other = "Donaudampfschifffahrtsgesellschaftskapitän"
        choose(bewertungen(listOf(100001, other, other, "taeuschung")))
        press(button(CHECK))
        assertThat(heading()).hasText(PREVIEW)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(4)
        assertFitsScreen()
        press(button(SAVE))
        assertThat(alert()).containsText("Diese Bestätigungen fehlen:")
        assertFitsScreen()
        listOf(
            DEVIATIONS,
            "Wegfallende Bewertungen: 1",
            "Geänderte Bewertungen: 1",
            "Alle Bewertungen der Datei: 1",
        ).forEach {
            assertThat(region(it).evaluate("e => e.scrollWidth > e.clientWidth")).isEqualTo(true)
            tabTo(region(it))
            page.keyboard().press("ArrowRight")
            assertThat(scrollsRight(region(it))).isTrue()
        }
        assertAccessible()

        store(PruefungsblockAbgeschlossen(2))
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

    /** Writes the events for the Pruefungsblock, without the browser. */
    private fun store(vararg events: PruefungsblockEvent) {
        val repository = JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
        val aenderungsvorgang = Aenderungsvorgang(kennung("sfink2"), BenutzerRolle.Pruefer, "Test")
        val outcome =
            repository.change(
                pruefungsblock(),
                aenderungsvorgang,
            ) { ActionOutcome.Accepted(events.toList()) }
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
        // A link within the page only moves the focus after the stylesheet has arrived.
        target.waitFor()
        page.waitForLoadState()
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

    /** The rows of the table, including the one with the headers. */
    private fun rows(caption: String) = table(caption).getByRole(AriaRole.ROW)

    private fun status() = page.getByRole(AriaRole.STATUS)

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
