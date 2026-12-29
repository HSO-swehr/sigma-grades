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

private const val UPLOAD_TITLE = "Liste von Prüfungsblöcken importieren"
private const val PREVIEW_TITLE = "Import prüfen"
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** The number of rows that a sheet of Excel can have. */
private const val LAST_ROW = 1_048_576

/** Whether the whole width of a cell is in the visible part of the region that scrolls. */
private const val IS_IN_REGION =
    """
    e => {
        const cell = e.getBoundingClientRect()
        const region = e.closest('[role=region]').getBoundingClientRect()
        return cell.left >= region.left - 1 && cell.right <= region.right + 1
    }
    """

/**
 * The import of a list of Pruefungsbloecke (user story U20) in a browser, only operated with the
 * keyboard. The database has the test data, to which the example lists refer.
 */
class PruefungsblockImportUiTest {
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
    fun `the Pruefungsamt imports the first example list with the keyboard`(javaScript: Boolean) {
        login(javaScript = javaScript)
        tabTo(link("Liste importieren"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(UPLOAD_TITLE)
        assertThat(path()).isEqualTo(IMPORT)
        assertAccessible(javaScript)
        choose(example(ImportExamples.FIRST))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(PREVIEW_TITLE)
        assertThat(page.locator("#zahlen")).hasText(
            "5 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden geändert, " +
                "14 bleiben unverändert. 0 Zeilen aus der Datei werden abgelehnt.",
        )
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(1)
        assertAccessible(javaScript)
        tabTo(button("Import bestätigen"))
        page.keyboard().press("Enter")

        // The list confirms, and its address says nothing about the file.
        assertThat(heading()).hasText("Prüfungsblöcke")
        assertThat(path()).isEqualTo("/pruefungsbloecke")
        assertThat(page.getByRole(AriaRole.STATUS)).containsText(
            "Der Import ist gespeichert: 5 Prüfungsblöcke wurden neu erstellt. 0 bereits " +
                "existierende wurden geändert, 14 bleiben unverändert. 0 Zeilen aus der Datei " +
                "wurden abgelehnt.",
        )
        assertThat(
            table("Wintersemester 2026/27: 15 Prüfungsblöcke"),
        ).containsText("Webtechnologien")
        assertAccessible(javaScript)
    }

    @Test
    fun `the table of the preview and the confirmation are reached with the keyboard`() {
        importByForm(example(ImportExamples.FIRST))
        login()
        page.navigate(server.url() + IMPORT)
        choose(example(ImportExamples.CHANGED))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(PREVIEW_TITLE)
        // All existing Pruefungsbloecke stay without the two that change: 19 - 2.
        assertThat(page.locator("#zahlen")).hasText(
            "1 Prüfungsblock wird neu erstellt. 2 bereits existierende werden geändert, " +
                "17 bleiben unverändert. 2 Zeilen aus der Datei werden abgelehnt.",
        )
        // The one table shows every row, the rejected and the changed ones with their reasons.
        val table = page.locator("#zeilen")
        tabTo(table)
        assertThat(table.getByRole(AriaRole.ROWHEADER))
            .hasText(arrayOf("2", "3", "4", "5", "6", "7"))
        assertThat(table.getByRole(AriaRole.ROW).nth(2).getByRole(AriaRole.CELL)).hasText(
            arrayOf(
                "15.02.2027",
                "14:00",
                "Mathematik 2|Lineare Algebra",
                "mmeise,wzeisig",
                "benotet",
                "AI-B,AKI-B",
                "geändert " +
                    "Bisher: 15.02.2027, 13:00 Uhr Mathematik 2 " +
                    "Änderungen: Beginn: 14:00 Uhr Name: Mathematik 2 Name: Lineare Algebra " +
                    "Prüfer*in kommt hinzu: Walter Zeisig (wzeisig) " +
                    "Prüfer*in fällt weg: Gerd Adler (gadler) " +
                    "Studiengang kommt hinzu: Angewandte Künstliche Intelligenz (AKI-B)",
            ),
        )
        assertThat(table.getByRole(AriaRole.ROW).nth(3)).containsText(
            "abgelehnt Prüfer*innen: Die Kennung „xmuster“ ist nicht bekannt. " +
                "Prüfer*innen: „aahorn“ hat nicht die Rolle Prüfer*in.",
        )
        assertThat(table.getByRole(AriaRole.LINK)).hasCount(0)
        assertAccessible()
        tabTo(button("Import bestätigen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Prüfungsblöcke")
        assertThat(page.getByRole(AriaRole.STATUS))
            .containsText("1 Prüfungsblock wurde neu erstellt.")
        assertThat(table("Wintersemester 2026/27: 16 Prüfungsblöcke")).containsText("Compilerbau")
    }

    /** Next to the bar on the left the table needs 1120 px. Below, the status stays at the edge. */
    @Test
    fun `the status of every row is visible without scrolling`() {
        val word = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
        val rejected = listOf(word, word, word, word, word, word, word)
        // Empty rows are skipped, so a short list can end in the last row of a sheet.
        val longest =
            xlsx(listOf(IMPORT_HEADERS, rejected)) {
                val row = it.getSheetAt(0).createRow(LAST_ROW - 1)
                row.createCell(3).setCellValue(word)
            }
        importByForm(example(ImportExamples.FIRST))
        login()

        val lists = mapOf(example(ImportExamples.CHANGED) to 7, longest to LAST_ROW)
        lists.forEach { (list, lastRow) ->
            page.navigate(server.url() + IMPORT)
            choose(list)
            button("Datei prüfen").press("Enter")
            assertThat(heading()).hasText(PREVIEW_TITLE)
            page.waitForLoadState()

            val region = page.locator("#zeilen")
            val heading = region.getByRole(AriaRole.COLUMNHEADER).last()
            assertThat(heading).hasText("Status")
            val cells = region.locator("tbody tr").all().map { it.getByRole(AriaRole.CELL).last() }
            assertThat(cells).isNotEmpty()
            assertThat(region.getByRole(AriaRole.ROWHEADER).last()).hasText("$lastRow")
            mapOf(1280 to false, 1120 to false, 768 to true).forEach { (width, scrolls) ->
                page.setViewportSize(width, 720)
                assertThat(region.evaluate("e => e.scrollWidth > e.clientWidth"))
                    .describedAs("scrolls at $width px")
                    .isEqualTo(scrolls)
                assertThat(region.evaluate("e => e.scrollLeft")).isEqualTo(0)
                (cells + heading).forEach {
                    assertThat(it.evaluate(IS_IN_REGION))
                        .describedAs("$width px: ${it.innerText()}")
                        .isEqualTo(true)
                }
            }
        }
    }

    @Test
    fun `errors, a preview without a button and one with an alert are accessible`() {
        importByForm(example(ImportExamples.FIRST))
        login()
        page.navigate(server.url() + IMPORT)

        // Without a file.
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(UPLOAD_TITLE)
        assertThat(alert()).containsText("Bitte wählen Sie eine Datei aus.")
        assertThat(alert()).containsText("Es wurde nichts gespeichert.")
        assertAccessible()

        // The error leads to the field.
        choose(FilePayload("liste.xlsx", XLSX, "Das ist keine Excel-Datei.".toByteArray()))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText("Die Datei ist keine lesbare .xlsx-Datei.")
        assertAccessible()
        tabTo(link("Die Datei ist keine lesbare .xlsx-Datei."))
        page.keyboard().press("Enter")
        assertThat(field("Excel-Datei")).isFocused()

        // The same list again: nothing to confirm.
        choose(example(ImportExamples.FIRST))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(PREVIEW_TITLE)
        assertThat(page.getByText("Es gibt nichts zu importieren.")).isVisible()
        assertThat(button("Import bestätigen")).hasCount(0)
        assertThat(alert()).hasCount(0)
        assertAccessible()
        tabTo(link("Andere Datei wählen, ohne zu speichern"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(UPLOAD_TITLE)

        // Somebody else imports the changed list while its preview is open here.
        choose(example(ImportExamples.CHANGED))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(PREVIEW_TITLE)
        importByForm(example(ImportExamples.CHANGED))
        tabTo(button("Import bestätigen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(PREVIEW_TITLE)
        assertThat(alert()).containsText(
            "Es wurde nichts gespeichert, weil sich seit der Vorschau etwas geändert hat.",
        )
        assertThat(page.locator("#zahlen")).hasText(
            "0 Prüfungsblöcke werden neu erstellt. 0 bereits existierende werden geändert, " +
                "20 bleiben unverändert. 2 Zeilen aus der Datei werden abgelehnt.",
        )
        assertThat(button("Import bestätigen")).hasCount(0)
        assertAccessible()
    }

    @Test
    fun `a file of 12 MB shows the page for a file that is too large`() {
        login()
        page.navigate(server.url() + IMPORT)
        choose(FilePayload("liste.xlsx", XLSX, ByteArray(12 * 1024 * 1024) { (it % 251).toByte() }))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Datei zu groß")
        assertThat(page.getByText("Die Datei ist größer als 5 MB.")).isVisible()
        assertAccessible()
        // The Sitzung goes on.
        tabTo(link("Prüfungsblöcke"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Prüfungsblöcke")
    }

    @Test
    fun `on a narrow screen no page of the import scrolls sideways`() {
        // German has long words, and a cell can contain anything.
        val word = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
        val long = "$word-".repeat(3) + "Grundlagen"
        val stored = "7d2b5c1e-0002-4a6f-9c3d-5e8a1b2c3d02"
        val list =
            importList(
                listOf(
                    stored,
                    "15.02.2027",
                    "13:00",
                    "$long|$word 2",
                    "mmeise,wzeisig,sfink",
                    "benotet",
                    "AI-B,AKI-B,WIN-B",
                ),
                listOf("$long$long", long, long, "$long|$word", long, long, long),
                listOf(
                    null,
                    "18.02.2027",
                    "08:00",
                    "Projektmanagement",
                    "bbussard",
                    "unbenotet",
                    "WIN-B",
                ),
            )
        importByForm(example(ImportExamples.FIRST))

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        login(width = 320)
        page.navigate(server.url() + IMPORT)
        assertFitsScreen()
        choose(FilePayload("liste.xlsx", XLSX, zip(mapOf("text.txt" to ByteArray(1)))))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText("Die Datei ist keine lesbare .xlsx-Datei.")
        assertFitsScreen()

        choose(FilePayload("liste.xlsx", XLSX, list))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(PREVIEW_TITLE)
        assertThat(page.locator("#zahlen")).hasText(
            "0 Prüfungsblöcke werden neu erstellt. 1 bereits existierender wird geändert, " +
                "18 bleiben unverändert. 2 Zeilen aus der Datei werden abgelehnt.",
        )
        assertFitsScreen()
        // The table is wider than the screen and scrolls in its region, with the keyboard.
        val rows = page.locator("#zeilen")
        assertThat(rows.evaluate("e => e.scrollWidth > e.clientWidth")).isEqualTo(true)
        tabTo(rows)
        page.keyboard().press("ArrowRight")
        assertThat(scrollsRight(rows)).isTrue()
        // The status, the only long text, can be read without scrolling back for every line.
        val status = "[...e.querySelectorAll('.status-zelle')]"
        assertThat(rows.evaluate("e => $status.length")).isEqualTo(4)
        assertThat(rows.evaluate("e => $status.every(c => c.offsetWidth <= e.clientWidth)"))
            .isEqualTo(true)
        assertFitsScreen()
        assertAccessible()

        // After a confirmation that finds something else.
        importByForm(list)
        tabTo(button("Import bestätigen"))
        page.keyboard().press("Enter")
        assertThat(alert()).containsText("Es wurde nichts gespeichert, weil")
        assertFitsScreen()

        page.navigate(server.url() + IMPORT)
        choose(FilePayload("liste.xlsx", XLSX, ByteArray(6 * 1024 * 1024)))
        tabTo(button("Datei prüfen"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Datei zu groß")
        assertFitsScreen()
    }

    /** Preview and confirmation as the Pruefungsamt, without the browser. */
    private fun importByForm(file: ByteArray) {
        val client = TestClient(server.url()).apply { login("bbutterblume") }
        check(client.confirmImport(client.uploadList(file)).statusCode() == 303)
    }

    private fun example(name: String): ByteArray = ImportExamples.file(name)

    /**
     * Reaches the field with the keyboard. The dialog of the browser for choosing a file cannot
     * be operated here, so the test hands the file over.
     */
    private fun choose(file: ByteArray) = choose(FilePayload("liste.xlsx", XLSX, file))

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
        field("Kennung").fill("bbutterblume")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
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
