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
import sigma.domain.BewertungEingetragen
import sigma.domain.PruefungsblockAngelegt
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.PruefungsblockStammdatenGeaendert
import java.time.Clock
import java.time.LocalTime

private const val NAMEN = "Einführung in die Informatik, Informatik 1"
private const val LOCKED =
    "Datum, Beginn, Namen und Art der Bewertung lassen sich nicht ändern, solange Bewertungen " +
        "vorhanden sind."
private val EINGETRAGEN = BewertungEingetragen(matrikelnummer("100001"), Bewertung.NOTE_1_3)

/** With a Pruefer and a Studiengang that exist. */
private val STORED =
    STAMMDATEN.copy(
        pruefer = setOf(kennung("tfischer")),
        studiengaenge = studiengangIds("AI-B"),
    )

/** Changing and removing a Pruefungsblock, only operated with the keyboard. */
class PruefungsblockAendernUiTest {
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database)
    private val repository =
        JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private lateinit var page: Page
    private var created = 0

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt changes a Pruefungsblock with the keyboard`(javaScript: Boolean) {
        val id = create(STORED)
        login(javaScript)
        openFromList(NAMEN)
        tabTo(link("Prüfungsblock ändern"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Prüfungsblock ändern")
        assertThat(path()).isEqualTo("/pruefungsblock/$id/aendern")
        assertThat(field("Datum")).hasValue("2027-02-01")
        assertThat(field("Beginn")).hasValue("08:00")
        assertThat(field("Namen")).hasValue("Einführung in die Informatik\nInformatik 1")
        assertThat(field("benotet")).isChecked()
        assertThat(field("Thomas Fischer (tfischer)")).isChecked()
        assertThat(field("Angewandte Informatik (AI-B)")).isChecked()
        assertThat(field("Wirtschaftsinformatik (WIN-B)")).hasCount(0)
        assertAccessible(javaScript)

        // The order of the parts of a time depends on the language of the browser.
        tabTo(field("Beginn"))
        field("Beginn").fill("10:30")
        tabTo(field("Namen"))
        page.keyboard().press("Control+End")
        // In this field the Enter key begins the next name.
        page.keyboard().press("Enter")
        page.keyboard().type("<b>Informatik</b> 2")
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("dupont")
        page.keyboard().press("Enter")

        // The search has saved nothing and kept the input. The page continues at the results.
        assertThat(repository.find(id)?.stammdaten).isEqualTo(STORED)
        assertThat(field("Beginn")).hasValue("10:30")
        assertThat(path()).isEqualTo("/pruefungsblock/$id/aendern#pruefer")
        tabTo(field("Chloé Dupont-Lang (cdupont)"), maxTabs = 6)
        page.keyboard().press("Space")
        assertAccessible(javaScript)
        tabTo(button("Änderungen speichern"))
        page.keyboard().press("Enter")

        // HTML in a name is shown as text.
        assertThat(heading()).hasText("$NAMEN, <b>Informatik</b> 2")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde geändert.")
        listOf("10:30 Uhr", "Thomas Fischer (tfischer)", "Chloé Dupont-Lang (cdupont)").forEach {
            assertThat(page.getByText(it, Page.GetByTextOptions().setExact(true))).isVisible()
        }
        assertThat(path()).isEqualTo("/pruefungsblock/$id")
        assertAccessible(javaScript)
        assertThat(repository.find(id)?.stammdaten).isEqualTo(
            STORED.copy(
                beginn = LocalTime.of(10, 30),
                namen = STORED.namen + "<b>Informatik</b> 2",
                pruefer = setOf(kennung("tfischer"), kennung("cdupont")),
            ),
        )
    }

    @Test
    fun `errors lead to their fields, and the Enter key saves nothing`() {
        val id = create(STORED)
        login()
        open("/pruefungsblock/$id/aendern")
        tabTo(field("Namen"))
        page.keyboard().press("Control+A")
        page.keyboard().press("Delete")
        tabTo(field("Name oder Kennung"))
        page.keyboard().press("Enter")
        assertThat(page.getByText("Die Änderungen sind noch nicht gespeichert.")).isVisible()
        assertThat(field("Namen")).hasValue("")
        assertThat(repository.find(id)?.stammdaten).isEqualTo(STORED)

        button("Änderungen speichern").press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("korrigieren"))
        assertThat(alert).containsText("Der Prüfungsblock wurde nicht geändert.")
        assertThat(alert.getByRole(AriaRole.LISTITEM)).hasCount(1)
        assertAccessible()
        alert.getByRole(AriaRole.LINK).press("Enter")
        assertThat(field("Namen")).isFocused()
        assertThat(field("Namen")).hasAccessibleDescription(
            "Jede Zeile ist ein Name. Ein Prüfungsblock hat einen oder mehrere Namen. " +
                "Fehler: Namen: Bitte geben Sie mindestens einen und höchstens 20 Namen ein, " +
                "einen pro Zeile. Ein Name hat höchstens 200 Zeichen und keine unsichtbaren " +
                "Zeichen.",
        )
        assertThat(repository.find(id)?.stammdaten).isEqualTo(STORED)
    }

    @Test
    fun `the Enter key searches in the section of its field`() {
        val id = create(STORED.copy(pruefer = emptySet()))
        login()
        open("/pruefungsblock/$id/aendern")

        assertEnterSearchesInItsSection(page)

        assertThat(repository.find(id)?.stammdaten)
            .isEqualTo(STORED.copy(pruefer = emptySet()))
    }

    @Test
    fun `after a change by somebody else the form shows the new state and saves the input`() {
        val id = create(STORED)
        login()
        open("/pruefungsblock/$id/aendern")
        val newer = STORED.copy(beginn = LocalTime.of(9, 0))
        write(id, PruefungsblockStammdatenGeaendert(STORED, newer))
        searchStudiengang("Wirtschaftsinformatik")
        tabTo(field("Wirtschaftsinformatik (WIN-B)"))
        page.keyboard().press("Space")
        tabTo(button("Änderungen speichern"))
        page.keyboard().press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("inzwischen"))
        assertThat(alert).hasText(
            "Der Prüfungsblock wurde nicht geändert, weil er sich inzwischen geändert hat. " +
                "Unten steht der aktuelle Stand. Ihre Eingaben stehen noch im Formular. Bitte " +
                "prüfen Sie sie und speichern Sie noch einmal.",
        )
        assertThat(page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(2)))
            .hasText(
                arrayOf(
                    "Aktueller Stand",
                    "Ihre Eingaben",
                    "Prüfung",
                    "Prüfer*innen",
                    "Studiengänge",
                ),
            )
        assertThat(page.getByText("09:00 Uhr")).isVisible()
        assertThat(field("Beginn")).hasValue("08:00")
        assertThat(field("Wirtschaftsinformatik (WIN-B)")).isChecked()
        assertThat(repository.find(id)?.stammdaten).isEqualTo(newer)
        assertAccessible()

        tabTo(button("Änderungen speichern"))
        page.keyboard().press("Enter")

        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde geändert.")
        assertThat(repository.find(id)?.stammdaten)
            .isEqualTo(STORED.copy(studiengaenge = studiengangIds("AI-B", "WIN-B")))
    }

    /** The form sends the two names in one hidden field, which only a browser can prove. */
    @Test
    fun `with Bewertungen the form shows the locked values as text and saves the other ones`() {
        val id = create(STORED, EINGETRAGEN)
        login()
        open("/pruefungsblock/$id/aendern")

        val locked = page.getByRole(AriaRole.GROUP, named("Nicht änderbare Angaben"))
        listOf("01.02.2027", "08:00 Uhr", "Einführung in die Informatik", "Informatik 1", "benotet")
            .forEach {
                val text = locked.getByText(it, Locator.GetByTextOptions().setExact(true))
                assertThat(text).isVisible()
            }
        listOf("Datum", "Beginn", "Namen", "benotet").forEach { assertThat(field(it)).hasCount(0) }
        assertAccessible()

        tabTo(field("Thomas Fischer (tfischer)"))
        page.keyboard().press("Space")
        searchStudiengang("Wirtschaftsinformatik")
        tabTo(field("Wirtschaftsinformatik (WIN-B)"))
        page.keyboard().press("Space")
        tabTo(button("Änderungen speichern"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText(NAMEN)
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde geändert.")
        assertThat(repository.find(id)?.stammdaten).isEqualTo(
            STORED.copy(pruefer = emptySet(), studiengaenge = studiengangIds("AI-B", "WIN-B")),
        )
    }

    /** Only a request that the form does not send gets this error. */
    @Test
    fun `the error about locked values leads to the block that shows them`() {
        val id = create(STORED, EINGETRAGEN)
        login()
        open("/pruefungsblock/$id/aendern")
        page.locator("input[name=datum]").evaluate("e => { e.value = '2027-02-02' }")

        button("Änderungen speichern").press("Enter")

        val alert =
            page.getByRole(AriaRole.ALERT).filter(Locator.FilterOptions().setHasText("korrigieren"))
        assertThat(alert.getByRole(AriaRole.LISTITEM)).hasText(arrayOf(LOCKED))
        assertAccessible()
        alert.getByRole(AriaRole.LINK).press("Enter")
        val locked = page.getByRole(AriaRole.GROUP, named("Nicht änderbare Angaben"))
        assertThat(locked).isFocused()
        assertThat(locked).hasAccessibleDescription("Fehler: $LOCKED")
        assertThat(locked.getByText("01.02.2027")).isVisible()
        assertThat(repository.find(id)?.stammdaten).isEqualTo(STORED)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt removes a Pruefungsblock with the keyboard`(javaScript: Boolean) {
        val id = create(STORED)
        create(STORED.copy(namen = listOf("Algebra")))
        login(javaScript)
        openFromList(NAMEN)
        tabTo(link("Prüfungsblock entfernen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Prüfungsblock entfernen")
        assertThat(path()).isEqualTo("/pruefungsblock/$id/entfernen")
        listOf("Informatik 1", "01.02.2027", "08:00 Uhr", "Thomas Fischer (tfischer)").forEach {
            assertThat(page.getByText(it, Page.GetByTextOptions().setExact(true))).isVisible()
        }
        assertThat(page.getByText("Ein entfernter Prüfungsblock bleibt entfernt.")).isVisible()
        assertAccessible(javaScript)
        assertThat(repository.find(id)).isNotNull()

        tabTo(button("Endgültig entfernen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Prüfungsblöcke")
        assertThat(page.getByRole(AriaRole.STATUS)).hasText("Der Prüfungsblock wurde entfernt.")
        assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(arrayOf("Algebra"))
        // The address contains nothing but the Semester.
        assertThat(path()).isEqualTo("/pruefungsbloecke?semester=2026-WS")
        assertAccessible(javaScript)
        assertThat(repository.find(id)).isNull()
    }

    @Test
    fun `the page for removing says why a Pruefungsblock with Bewertungen stays`() {
        val id = create(STORED, EINGETRAGEN)
        login()
        open("/pruefungsblock/$id")
        tabTo(link("Prüfungsblock entfernen"))
        page.keyboard().press("Enter")

        assertThat(heading()).hasText("Prüfungsblock entfernen")
        assertThat(
            page.getByText(
                "Dieser Prüfungsblock kann nicht entfernt werden, weil für ihn schon " +
                    "Bewertungen eingetragen wurden.",
            ),
        ).isVisible()
        assertThat(button("Endgültig entfernen")).hasCount(0)
        assertAccessible()

        tabTo(link("Zurück: $NAMEN"))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(NAMEN)
        assertThat(repository.find(id)).isNotNull()
    }

    @Test
    fun `a narrow screen needs no horizontal scrolling`() {
        // German has long words, and the locked values are text that cannot wrap in a field.
        val longWord = "Wirtschaftsingenieurwesen/Elektrotechnik"
        val stammdaten =
            STORED.copy(
                namen = listOf(longWord, "Rechnungswesen und Controlling"),
                pruefer = setOf(kennung("tfischer"), kennung("cdupont")),
            )
        val id = create(stammdaten)
        val locked = create(stammdaten.copy(beginn = LocalTime.of(9, 0)), EINGETRAGEN)

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        login(width = 320)
        listOf(id, locked).forEach {
            open("/pruefungsblock/$it/aendern")
            assertThat(heading()).hasText("Prüfungsblock ändern")
            assertFitsScreen(320)
            open("/pruefungsblock/$it/entfernen")
            assertThat(heading()).hasText("Prüfungsblock entfernen")
            assertFitsScreen(320)
        }

        // The form with an error and with the state that somebody else has saved.
        open("/pruefungsblock/$id/aendern")
        val newer = stammdaten.copy(pruefer = emptySet())
        write(id, PruefungsblockStammdatenGeaendert(stammdaten, newer))
        button("Änderungen speichern").press("Enter")
        assertThat(page.getByText("Aktueller Stand")).isVisible()
        assertFitsScreen(320)
        field("Beginn").fill("")
        button("Änderungen speichern").press("Enter")
        assertThat(page.getByText("Bitte korrigieren Sie diese Angaben:")).isVisible()
        assertFitsScreen(320)
    }

    private fun assertFitsScreen(width: Int) {
        // A heading is there before the stylesheet.
        page.waitForLoadState()
        val tooWide =
            page.evaluate(
                """
                [...document.querySelectorAll('body *')]
                    .filter(e => e.getBoundingClientRect().right > innerWidth)
                    .map(e => e.id || e.tagName)
                """,
            )
        assertThat(tooWide as List<*>).isEmpty()
        // Text that sticks out of its element.
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(width)
    }

    /** Writes the events like the application, which no page can do yet for Bewertungen. */
    private fun create(
        stammdaten: PruefungsblockStammdaten,
        vararg events: PruefungsblockEvent,
    ): PruefungsblockId {
        val id = pruefungsblockId(++created)
        write(id, PruefungsblockAngelegt(stammdaten), *events)
        return id
    }

    private fun write(
        id: PruefungsblockId,
        vararg events: PruefungsblockEvent,
    ) {
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("irichter"), BenutzerRolle.Pruefungsamt, "Test")
        val outcome =
            repository.change(
                id,
                aenderungsvorgang,
            ) { ActionOutcome.Accepted(events.toList()) }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun login(
        javaScript: Boolean = true,
        width: Int = 1280,
    ) {
        val options =
            Browser.NewContextOptions().setJavaScriptEnabled(javaScript).setViewportSize(width, 720)
        page = browser.newContext(options).newPage()
        page.navigate(server.url())
        field("Kennung").fill("uhoffmann")
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
    }

    private fun open(path: String) {
        page.navigate(server.url() + path)
    }

    /** From the list, which opens after the login, to the Pruefungsblock with these names. */
    private fun openFromList(namen: String) {
        assertThat(heading()).hasText("Prüfungsblöcke")
        tabTo(link(namen))
        page.keyboard().press("Enter")
        assertThat(heading()).hasText(namen)
    }

    /** The search for Studiengaenge in the form, the hits are offered as checkboxes. */
    private fun searchStudiengang(search: String) {
        tabTo(field("Name oder ID"))
        page.keyboard().type(search)
        page.keyboard().press("Enter")
    }

    /** The list of the Studiengaenge is long. */
    private fun tabTo(
        target: Locator,
        maxTabs: Int = 90,
    ) {
        // A page continues where an address like "#pruefer" leads, but only with its stylesheet.
        target.waitFor()
        page.waitForLoadState()
        repeat(maxTabs) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    /** Exact, because "unbenotet" contains "benotet". */
    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) = page.getByRole(AriaRole.BUTTON, named(name))

    private fun link(name: String) = page.getByRole(AriaRole.LINK, named(name))

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    /** The form after a change by somebody else has more headings below this one. */
    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }
}
