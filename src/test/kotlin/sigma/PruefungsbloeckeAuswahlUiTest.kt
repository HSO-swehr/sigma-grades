package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.Route
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import com.microsoft.playwright.options.LoadState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.PruefungsblockAngelegt
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

private const val LISTE = "/pruefungsbloecke"
private const val NO_MATCH = "Kein Prüfungsblock passt zu dieser Auswahl."
private const val NOTHING_SEARCHED = "Es wurde nichts gesucht, weil der Suchbegriff fehlt."

/**
 * How the Pruefungsamt selects, filters and searches the list (user story U14) in a browser, only
 * operated with the keyboard.
 */
class PruefungsbloeckeAuswahlUiTest {
    private val clock = TestClock()
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database, clock = clock)
    private val playwright = Playwright.create()
    private val browser: Browser = playwright.chromium().launch()
    private lateinit var page: Page

    /** What the Content Security Policy blocks. */
    private val blocked = mutableListOf<String>()

    /** The fields of every request that selects something. */
    private val sent = mutableListOf<String>()
    private var created = 0

    @AfterEach
    fun close() {
        playwright.close()
        server.close()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Pruefungsamt finds a Pruefungsblock, assigns a Pruefer and gets back to the selection`(
        javaScript: Boolean,
    ) {
        create("Algebra")
        create("Datenbanksysteme 1|Datenbanken", OLD)
        create("Datenbanksysteme 2", OLD, "WIN-B")
        create("Datenbanksysteme 3", OLD, "AI-B", "tfischer")
        create("Rechnernetze", OLD)
        login("uhoffmann", javaScript)
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        assertFields("2026-WS", "", "", false)
        assertAccessible(javaScript)

        // The last option, and the one that begins with this text.
        tabTo(field("Semester"))
        page.keyboard().press("End")
        tabTo(field("Studiengang suchen: Name oder ID"))
        page.keyboard().type("Angewandte Inf")
        press(button("Studiengänge suchen"))
        chooseStudiengang("Angewandte Informatik (AI-B)")
        tabTo(field("Suche in den Namen"))
        page.keyboard().type("daten")
        tabTo(field("Nur ohne Prüfer*innen"))
        page.keyboard().press("Space")
        press(button("Anzeigen"))

        fun assertSelection() {
            assertThat(table("Alle Semester, gefiltert: 1 Prüfungsblock")).isVisible()
            assertThat(page.getByRole(AriaRole.ROWHEADER)).hasText(NAMEN)
            assertFields("alle", "AI-B", "daten", true)
            assertThat(path()).isEqualTo(LISTE)
        }
        assertSelection()
        assertAccessible(javaScript)
        page.reload()
        assertSelection()

        press(link(NAMEN))
        assertThat(heading()).hasText(NAMEN)
        page.goBack()
        assertSelection()

        press(link(NAMEN))
        press(link("Prüfungsblock ändern"))
        tabTo(field("Name oder Kennung"))
        page.keyboard().type("Dupont")
        page.keyboard().press("Enter")
        tabTo(field("Chloé Dupont-Lang (cdupont)"))
        page.keyboard().press("Space")
        press(button("Änderungen speichern"))
        assertThat(page.getByText("Der Prüfungsblock wurde geändert.")).isVisible()
        press(link("Zurück: Prüfungsblöcke"))

        // The same selection, to which the Pruefungsblock does not belong any more.
        assertThat(page.getByText(NO_MATCH)).isVisible()
        assertFields("alle", "AI-B", "daten", true)
        assertAccessible(javaScript)

        press(button("Auswahl zurücksetzen"))
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        assertFields("2026-WS", "", "", false)
        assertThat(path()).isEqualTo(LISTE)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Enter key in the search shows the list`(javaScript: Boolean) {
        create("Algebra")
        create("Analysis")
        login("uhoffmann", javaScript)

        tabTo(field("Suche in den Namen"))
        page.keyboard().type("alg")
        page.keyboard().press("Enter")

        assertThat(table("$CURRENT, gefiltert: 1 Prüfungsblock")).isVisible()
        assertThat(link("Algebra")).isVisible()
        assertFields("2026-WS", "", "alg", false)
        // Nobody has searched for a Studiengang.
        assertThat(page.getByText(NOTHING_SEARCHED)).hasCount(0)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the Enter key in the search for Studiengaenge shows the hits`(javaScript: Boolean) {
        login("uhoffmann", javaScript)

        tabTo(field("Studiengang suchen: Name oder ID"))
        page.keyboard().type("wirtschaftsinf")
        page.keyboard().press("Enter")

        assertThat(field("Wirtschaftsinformatik (WIN-B)")).isVisible()
        assertThat(page.getByText(NOTHING_SEARCHED)).hasCount(0)
    }

    // ---------- With JavaScript the list changes on its own (ADR 3) ----------

    @Test
    fun `the list changes while typing and with every choice, and the focus stays`() {
        create("Algebra")
        create("Analysis")
        create("Algebra alt", OLD, "WIN-B", "tfischer")
        create("Algebra $LONG_WORD", OLD)
        login("uhoffmann")
        page.evaluate("window.notReloaded = true")
        // A screen reader reads what appears here, but nothing when the page opens.
        assertThat(spoken()).isEmpty()
        assertThat(spoken()).isAttached()

        fun assertChanged(
            field: Locator,
            caption: String,
        ) {
            assertThat(table(caption)).isVisible()
            assertThat(spoken()).hasText(caption)
            assertThat(field).isFocused()
            assertThat(path()).isEqualTo(LISTE)
        }
        val suche = field("Suche in den Namen")
        tabTo(suche)
        page.keyboard().type("algebra")
        assertChanged(suche, "$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(suche).hasValue("algebra")
        // Not one for every letter.
        assertThat(sent).hasSize(1)
        // The place in the text stays, too.
        page.keyboard().press("Backspace")
        assertThat(suche).hasValue("algebr")

        val semester = field("Semester")
        semester.focus()
        page.keyboard().press("End")
        assertChanged(semester, "Alle Semester, gefiltert: 3 Prüfungsblöcke")
        val ohnePruefer = field("Nur ohne Prüfer*innen")
        tabTo(ohnePruefer)
        page.keyboard().press("Space")
        assertChanged(ohnePruefer, "Alle Semester, gefiltert: 2 Prüfungsblöcke")
        val search = field("Studiengang suchen: Name oder ID")
        search.focus()
        page.keyboard().type("Wirtschaftsinformatik")
        press(button("Studiengänge suchen"))
        val winB = field("Wirtschaftsinformatik (WIN-B)")
        // "Algebra alt" is the only one of WIN-B, and it has a Pruefer: nothing matches now.
        chooseStudiengang("Wirtschaftsinformatik (WIN-B)")
        assertThat(winB).isFocused()
        assertThat(spoken()).hasText(NO_MATCH)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)

        assertThat(page.evaluate("window.notReloaded")).isEqualTo(true)
        // Before axe, which itself tries to use styles.
        assertThat(blocked).isEmpty()
        assertAccessible()
        // Also after an update, only the table scrolls on a narrow screen.
        page.setViewportSize(320, 720)
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        // Back to all Studiengaenge: the checked radio button, then the one above it.
        winB.focus()
        page.keyboard().press("ArrowUp")
        assertChanged(field("Alle Studiengänge"), "Alle Semester, gefiltert: 2 Prüfungsblöcke")

        // The browser stores nothing of it.
        val stored = page.evaluate("JSON.stringify([localStorage, sessionStorage])") as String
        assertThat(stored.lowercase()).doesNotContain("algebr")

        page.reload()
        assertThat(table("Alle Semester, gefiltert: 2 Prüfungsblöcke")).isVisible()
        assertFields("alle", "", "algebr", true)
    }

    @Test
    fun `the arrow keys go on through the hits after every choice`() {
        create("Algebra")
        login("uhoffmann")
        val search = field("Studiengang suchen: Name oder ID")
        search.focus()
        page.keyboard().type("informatik")
        tabTo(button("Studiengänge suchen"))
        page.waitForResponse({ it.url().endsWith(LISTE) }) { page.keyboard().press("Enter") }
        // The answer is in the page only after htmx has swapped it in.
        assertThat(page.locator("#studiengang-AI-B")).isAttached()
        tabTo(field("Alle Studiengänge"))

        // Each choice replaces the hits. The next arrow key goes to the next hit in the list.
        chooseNext("AI-B")
        chooseNext("IW-BS-M")
        chooseNext("INF-M")
    }

    /**
     * Moves on with the arrow key and waits until the Studiengaenge have been replaced for the
     * choice. The radio button that was chosen is checked before that, so the swap is awaited.
     */
    private fun chooseNext(id: String) {
        val replaced = page.locator("#studiengang-auswahl").elementHandle()
        page.waitForResponse({ it.url().endsWith(LISTE) }) { page.keyboard().press("ArrowDown") }
        page.waitForFunction("element => !element.isConnected", replaced)
        assertThat(sent.last()).contains("studiengang=$id")
        val radio = page.locator("#studiengang-$id")
        assertThat(radio).isChecked()
        assertThat(radio).isFocused()
    }

    @Test
    fun `leaving the search for Studiengaenge sends nothing, a choice does`() {
        create("Algebra")
        login("uhoffmann")
        val search = field("Studiengang suchen: Name oder ID")
        search.focus()
        page.keyboard().type("informatik")
        // Leaving the field only changes the text. It is not a choice.
        page.keyboard().press("Tab")
        assertThat(button("Studiengänge suchen")).isFocused()
        assertThat(sent).isEmpty()

        page.keyboard().press("Enter")
        assertThat(spoken()).hasText("6 Treffer zum Auswählen:")
        assertThat(sent).hasSize(1)

        chooseStudiengang("Angewandte Informatik (AI-B)")
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(sent).hasSize(2)
        assertThat(sent.last()).contains("studiengang=AI-B")
    }

    @Test
    fun `a screen reader reads the result of the search for Studiengaenge`() {
        create("Algebra")
        login("uhoffmann")
        val group = page.getByRole(AriaRole.GROUP, named("Studiengang"))
        val search = field("Studiengang suchen: Name oder ID")

        fun assertRead(
            word: String,
            text: String,
        ) {
            search.fill(word)
            // The Enter key works like the button next to the field.
            search.press("Enter")
            assertThat(spoken()).hasText(text)
            assertThat(group.getByText(text)).isVisible()
            assertThat(search).isFocused()
        }
        assertRead("wirtschaft", "14 Treffer zum Auswählen:")
        // Without "Alle Studiengänge".
        assertThat(group.getByRole(AriaRole.RADIO)).hasCount(15)
        assertRead("zzz", "Keine weiteren Treffer.")
        assertRead(
            "-B",
            "Die ersten 20 Treffer, es gibt noch mehr. Bitte geben Sie weitere Suchbegriffe ein:",
        )
        assertRead("", NOTHING_SEARCHED)

        // Every other change is about the list again, and the note is gone.
        field("Suche in den Namen").pressSequentially("alg")
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(page.getByText(NOTHING_SEARCHED)).hasCount(0)
        assertThat(sent.last()).doesNotContain("aktion")
        search.fill("win-b")
        press(button("Studiengänge suchen"))
        assertThat(spoken()).hasText("1 Treffer zum Auswählen:")
        chooseStudiengang("Wirtschaftsinformatik (WIN-B)")
        assertThat(spoken()).hasText("Im $CURRENT passt kein Prüfungsblock zu dieser Auswahl.")

        // Without an answer, the text about the search before is not repeated.
        press(button("Studiengänge suchen"))
        assertThat(spoken()).hasText("1 Treffer zum Auswählen:")
        page.route("**$LISTE") { it.abort() }
        press(button("Studiengänge suchen"))
        assertThat(spoken()).containsText("Die Liste konnte nicht geladen werden.")

        // Before axe, which itself tries to use styles.
        assertThat(blocked).isEmpty()
        page.unroute("**$LISTE")
        assertRead("", NOTHING_SEARCHED)
        assertAccessible()
    }

    /** The answer comes after somebody has moved on from the search to the list below it. */
    @Test
    fun `an update keeps the focus on the same Pruefungsblock and on the table`() {
        create("Algebra")
        create("Analysis")
        login("uhoffmann")

        typeWithLateAnswer("an") { tabTo(link("Analysis")) }
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(link("Analysis")).isFocused()

        typeWithLateAnswer("a") { tabTo(region("$CURRENT, gefiltert: 1 Prüfungsblock")) }
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 2 Prüfungsblöcke")
        assertThat(region("$CURRENT, gefiltert: 2 Prüfungsblöcke")).isFocused()

        // The focus is on the new link and not only looks like it.
        typeWithLateAnswer("alg") { tabTo(link("Algebra")) }
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(link("Algebra")).isFocused()
        page.keyboard().press("Enter")
        assertThat(heading()).hasText("Algebra")
    }

    @Test
    fun `an update moves the focus to the result if the Pruefungsblock is gone`() {
        create("Algebra")
        create("Analysis")
        login("uhoffmann")
        val focused = page.locator(":focus")

        typeWithLateAnswer("an") { tabTo(link("Algebra")) }
        assertThat(spoken()).hasText("$CURRENT, gefiltert: 1 Prüfungsblock")
        assertThat(focused).containsText("Analysis")
        page.keyboard().press("Tab")
        assertThat(region("$CURRENT, gefiltert: 1 Prüfungsblock")).isFocused()

        typeWithLateAnswer("x") { tabTo(link("Analysis")) }
        assertThat(focused).hasText("Im $CURRENT passt kein Prüfungsblock zu dieser Auswahl.")

        typeWithLateAnswer("a") { }
        assertThat(field("Suche in den Namen")).isFocused()
        assertThat(link("Analysis")).isVisible()
        typeWithLateAnswer("an", { it.abort() }) { tabTo(link("Analysis")) }
        assertThat(focused).containsText("Die Liste konnte nicht geladen werden.")
    }

    @Test
    fun `after a change the address leads to the selection and not to the Semester before`() {
        create("Algebra")
        create("Analysis")
        login("uhoffmann")
        page.navigate("${server.url()}$LISTE?semester=2026-WS")
        assertThat(table("$CURRENT: 2 Prüfungsblöcke")).isVisible()

        field("Suche in den Namen").pressSequentially("alg")
        assertThat(table("$CURRENT, gefiltert: 1 Prüfungsblock")).isVisible()

        assertThat(path()).isEqualTo(LISTE)
        press(link("Algebra"))
        assertThat(heading()).hasText("Algebra")
        page.goBack()
        assertThat(table("$CURRENT, gefiltert: 1 Prüfungsblock")).isVisible()
        assertFields("2026-WS", "", "alg", false)
    }

    @Test
    fun `a change after the end of the Sitzung leads to the login, which says why`() {
        login("uhoffmann")
        // The script asks for the status once. After the end, its request would lead to the login.
        page.waitForLoadState(LoadState.NETWORKIDLE)
        clock.advance(Duration.ofMinutes(31))

        field("Suche in den Namen").pressSequentially("alg")

        assertThat(heading()).hasText("Anmeldung")
        assertThat(page.getByText("weil Sie 30 Minuten nicht aktiv waren")).isVisible()
        assertThat(page.url()).doesNotContain("alg")
    }

    @Test
    fun `a change with an invalid token or without the Rolle shows the whole error page`() {
        login("uhoffmann")
        page.evaluate("document.querySelector('#auswahl [name=_csrf]').value = 'invalid'")
        field("Suche in den Namen").pressSequentially("alg")
        assertThat(heading()).hasText("Formular veraltet")
        assertThat(page.getByRole(AriaRole.HEADING)).hasCount(1)

        page.navigate(server.url() + LISTE)
        execute(
            database.asMigration(),
            "UPDATE benutzer SET rolle = 'pruefer' WHERE kennung = 'uhoffmann'",
        )
        field("Suche in den Namen").pressSequentially("alg")
        assertThat(heading()).hasText("Seite nicht gefunden")
        assertThat(link("Meine Prüfungsblöcke")).isVisible()
    }

    @Test
    fun `without an answer the page says so and shows no old list`() {
        create("Algebra")
        login("uhoffmann")
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        page.route("**$LISTE") { it.abort() }

        field("Suche in den Namen").pressSequentially("alg")

        val text =
            "Die Liste konnte nicht geladen werden. " +
                "Bitte versuchen Sie es mit „Anzeigen“ noch einmal."
        assertThat(spoken()).hasText(text)
        assertThat(page.getByText(text)).hasCount(2)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        assertThat(field("Suche in den Namen")).isFocused()
        assertAccessible()

        page.unroute("**$LISTE")
        press(button("Anzeigen"))
        assertThat(table("$CURRENT, gefiltert: 1 Prüfungsblock")).isVisible()
        assertThat(page.getByText(text)).hasCount(0)
    }

    @Test
    fun `what was typed just before the reset does not come back`() {
        create("Algebra")
        login("uhoffmann")
        // A slow answer, so that the letters would be sent in the meantime.
        page.route("**$LISTE") {
            if ("zuruecksetzen" in it.request().postData().orEmpty()) page.waitForTimeout(600.0)
            it.resume()
        }

        field("Suche in den Namen").pressSequentially("x")
        button("Auswahl zurücksetzen").press("Enter")

        assertThat(field("Suche in den Namen")).hasValue("")
        assertThat(table("$CURRENT: 1 Prüfungsblock")).isVisible()
        assertThat(sent.last()).contains("zuruecksetzen")
        page.reload()
        assertFields("2026-WS", "", "", false)
        // The next change works again.
        field("Suche in den Namen").pressSequentially("x")
        assertThat(spoken()).hasText("Im $CURRENT passt kein Prüfungsblock zu dieser Auswahl.")
    }

    // ---------- Helpers ----------

    /** Replaces the text of the search. The [answer] waits until somebody has done [meanwhile]. */
    private fun typeWithLateAnswer(
        text: String,
        answer: (Route) -> Unit = { it.resume() },
        meanwhile: () -> Unit,
    ) {
        val waiting = mutableListOf<Route>()
        page.route("**$LISTE") { waiting += it }
        field("Suche in den Namen").press("ControlOrMeta+a")
        page.keyboard().type(text)
        page.waitForCondition { waiting.isNotEmpty() }
        meanwhile()
        answer(waiting.single())
        page.unroute("**$LISTE")
    }

    private fun create(
        namen: String,
        datum: String = "2027-02-01",
        studiengang: String = "AI-B",
        vararg pruefer: String,
    ) {
        val stammdaten =
            STAMMDATEN.copy(
                datum = LocalDate.parse(datum),
                namen = namen.split("|"),
                pruefer = pruefer.map(::kennung).toSet(),
                studiengaenge = studiengangIds(studiengang),
            )
        val aenderungsvorgang =
            Aenderungsvorgang(kennung("uhoffmann"), BenutzerRolle.Pruefungsamt, "Test")
        val outcome =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())
                .change(pruefungsblockId(++created), aenderungsvorgang) {
                    ActionOutcome.Accepted(listOf(PruefungsblockAngelegt(stammdaten)))
                }
        check(outcome is ActionOutcome.Accepted)
    }

    private fun assertFields(
        semester: String,
        studiengang: String,
        suche: String,
        ohnePruefer: Boolean,
    ) {
        assertThat(field("Semester")).hasValue(semester)
        val radio =
            if (studiengang.isEmpty()) {
                field("Alle Studiengänge")
            } else {
                page.locator("input[name=studiengang][value=\"$studiengang\"]")
            }
        assertThat(radio).isChecked()
        assertThat(field("Suche in den Namen")).hasValue(suche)
        assertThat(field("Nur ohne Prüfer*innen").isChecked).isEqualTo(ohnePruefer)
    }

    private fun login(
        kennung: String,
        javaScript: Boolean = true,
    ) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.onConsoleMessage { if ("Content Security Policy" in it.text()) blocked += it.text() }
        page.onRequest { if (it.url().endsWith(LISTE)) it.postData()?.let(sent::add) }
        page.navigate(server.url())
        field("Kennung").fill(kennung)
        field("Passwort").fill(TEST_PASSWORD)
        page.keyboard().press("Enter")
        assertThat(page.getByRole(AriaRole.NAVIGATION)).isVisible()
        // The navigation is there before the scripts, and without them the list does not change.
        page.waitForLoadState()
    }

    private fun press(target: Locator) {
        tabTo(target)
        page.keyboard().press("Enter")
    }

    /**
     * The radio buttons of a group are one stop for Tab, the arrow keys choose the others. Each
     * choice replaces them at any time after the key. So one query has to find the button and its
     * focus: "evaluate" could ask a button that has just been replaced, and go past the target.
     */
    private fun chooseStudiengang(label: String) {
        val target = field(label)
        // The arrow keys do nothing before the hits are in the page.
        assertThat(target).isAttached()
        tabTo(field("Alle Studiengänge"))
        val focusedTarget = target.and(page.locator(":focus"))
        repeat(10) {
            if (focusedTarget.count() == 1) {
                page.keyboard().press("Space")
                return
            }
            page.keyboard().press("ArrowDown")
        }
        assertThat(target).isFocused()
    }

    private fun tabTo(target: Locator) {
        repeat(100) {
            if (target.evaluate("e => e === document.activeElement") == true) return
            page.keyboard().press("Tab")
        }
        assertThat(target).isFocused()
    }

    private fun field(label: String) =
        page.getByLabel(label, Page.GetByLabelOptions().setExact(true))

    private fun button(name: String) = page.getByRole(AriaRole.BUTTON, named(name))

    private fun link(name: String) = page.getByRole(AriaRole.LINK, named(name))

    /** The caption is the name of the table. */
    private fun table(caption: String) = page.getByRole(AriaRole.TABLE, named(caption))

    /** The part of the page in which the table scrolls. It has the same name. */
    private fun region(caption: String) = page.getByRole(AriaRole.REGION, named(caption))

    private fun named(name: String) = Page.GetByRoleOptions().setName(name).setExact(true)

    /** What a screen reader reads after a change. */
    private fun spoken() = page.locator("[aria-live=polite]")

    private fun heading() = page.getByRole(AriaRole.HEADING, Page.GetByRoleOptions().setLevel(1))

    /** The address without the server. */
    private fun path() = page.url().removePrefix(server.url())

    /** axe itself needs JavaScript. The page is the same without it. */
    private fun assertAccessible(javaScript: Boolean = true) {
        if (javaScript) assertThat(AxeBuilder(page).analyze().violations).isEmpty()
    }

    private companion object {
        const val CURRENT = "Wintersemester 2026/27"
        const val NAMEN = "Datenbanksysteme 1, Datenbanken"

        /** In no Semester that the list offers. */
        const val OLD = "2019-01-15"

        const val LONG_WORD = "Wirtschaftsingenieurwesen/Elektrotechnik-Informationstechnik"
    }
}
