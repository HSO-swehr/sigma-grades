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
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerRepository
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import java.time.Duration

private const val STUDENTEN = "/studenten"
private const val SEARCH = "Name oder Matrikelnummer"
private const val NOTHING = "Bitte geben Sie einen Namen oder eine Matrikelnummer ein."
private const val NOBODY = "Zu dieser Suche wurde niemand gefunden."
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

    /** What the Content Security Policy blocks. */
    private val blocked = mutableListOf<String>()

    /** The fields of every request that searches. */
    private val sent = mutableListOf<String>()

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

    /**
     * The browser and the server treat some characters of an address in a special way: the browser
     * resolves "..", and the server rejects an encoded slash. A Kennung can contain all of them.
     */
    @Test
    fun `the link of a hit leads to the student, whatever the Kennung contains`() {
        val special = ('!'..'~').filterNot { it.isLetterOrDigit() }.map { "a${it}b" }
        val kennungen = special + listOf(".", "..", "...", "~", "a/../b", "max.muster-1", "jörg")
        // The search shows at most 20 students.
        kennungen.chunked(20).forEachIndexed { group, members -> addStudents(group, members) }
        login()

        kennungen.chunked(20).forEachIndexed { group, members ->
            page.navigate(server.url() + STUDENTEN)
            field(SEARCH).fill("Gruppe$group")
            page.keyboard().press("Enter")
            assertThat(table("Treffer: ${members.size}")).isVisible()
            members.indices.forEach { index ->
                link("Gruppe$group, Vera ${'A' + index}").press("Enter")
                assertThat(heading()).hasText("Vera ${'A' + index} Gruppe$group")
                page.goBack()
            }
        }
    }

    // ---------- With JavaScript the hits appear while typing (ADR 3) ----------

    @Test
    fun `the hits change while typing, and the focus stays`() {
        openSearch()
        page.evaluate("window.notReloaded = true")
        // A screen reader reads what appears here, but nothing when the page opens.
        assertThat(spoken()).isEmpty()
        assertThat(spoken()).isAttached()
        val suche = field(SEARCH)
        tabTo(suche)

        fun assertChanged(text: String) {
            assertThat(spoken()).hasText(text)
            assertThat(suche).isFocused()
            assertThat(path()).isEqualTo(STUDENTEN)
        }
        page.keyboard().type("emma")
        assertChanged("Treffer: 2")
        assertThat(table("Treffer: 2")).isVisible()
        // Not one for every letter.
        assertThat(sent).hasSize(1)
        page.keyboard().type(" meier")
        assertChanged("Treffer: 1")
        assertThat(link("Meier, Emma")).isVisible()
        page.keyboard().type("x")
        assertChanged(NOBODY)
        assertThat(page.getByText(NOBODY)).hasCount(2)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        // The place in the text stays, too.
        page.keyboard().press("Backspace")
        assertChanged("Treffer: 1")
        assertThat(suche).hasValue("emma meier")

        assertThat(page.evaluate("window.notReloaded")).isEqualTo(true)
        // Before axe, which itself tries to use styles.
        assertThat(blocked).isEmpty()
        assertAccessible()
        // The browser stores nothing of it.
        val stored = page.evaluate("JSON.stringify([localStorage, sessionStorage])") as String
        assertThat(stored).doesNotContain("emma", "meier")

        page.reload()
        assertThat(table("Treffer: 1")).isVisible()
        assertThat(suche).hasValue("emma meier")
        page.waitForLoadState()
        suche.fill("")
        assertThat(spoken()).hasText(NOTHING)
    }

    /** The answer comes after somebody has moved on from the search to the hits below it. */
    @Test
    fun `an update keeps the focus on the same student, or moves it to the result`() {
        openSearch()
        val focused = page.locator(":focus")
        field(SEARCH).pressSequentially("emma")
        assertThat(table("Treffer: 2")).isVisible()

        typeWithLateAnswer("meier") { tabTo(link("Meier, Emma")) }
        assertThat(spoken()).hasText("Treffer: 1")
        assertThat(link("Meier, Emma")).isFocused()

        typeWithLateAnswer("maier") { tabTo(link("Meier, Emma")) }
        assertThat(spoken()).hasText("Treffer: 1")
        assertThat(focused).containsText("Maier, Emma")
        assertThat(link("Maier, Emma")).not().isFocused()
        // The next one is the table, and after it the link.
        page.keyboard().press("Tab")
        assertThat(region("Treffer: 1")).isFocused()
        press(link("Maier, Emma"))
        assertThat(heading()).hasText("Emma Maier")
    }

    @Test
    fun `typing after the end of the Sitzung leads to the login, which says why`() {
        openSearch()
        // The script asks for the status once. After the end, its request would lead to the login.
        page.waitForLoadState(LoadState.NETWORKIDLE)
        server.clock.advance(Duration.ofMinutes(31))

        field(SEARCH).pressSequentially("emma")

        assertThat(heading()).hasText("Anmeldung")
        assertThat(page.getByText("weil Sie 30 Minuten nicht aktiv waren")).isVisible()
        assertThat(page.url()).doesNotContain("emma")
    }

    @Test
    fun `without an answer the page names the button and shows no old hits`() {
        openSearch()
        field(SEARCH).pressSequentially("emma")
        assertThat(table("Treffer: 2")).isVisible()
        page.route("**$STUDENTEN") { it.abort() }

        field(SEARCH).pressSequentially(" meier")

        val text =
            "Die Liste konnte nicht geladen werden. " +
                "Bitte versuchen Sie es mit „Suchen“ noch einmal."
        assertThat(spoken()).hasText(text)
        assertThat(page.getByText(text)).hasCount(2)
        assertThat(page.getByRole(AriaRole.TABLE)).hasCount(0)
        assertThat(field(SEARCH)).isFocused()
        assertAccessible()

        page.unroute("**$STUDENTEN")
        press(button("Suchen"))
        assertThat(table("Treffer: 1")).isVisible()
        assertThat(page.getByText(text)).hasCount(0)
    }

    // ---------- Helpers ----------

    /** They are called Vera A, Vera B and so on, in the order of the [kennungen]. */
    private fun addStudents(
        group: Int,
        kennungen: List<String>,
    ) {
        val students =
            kennungen.mapIndexed { index, kennung ->
                val nummer = matrikelnummer("${200000 + 100 * group + index}")
                Benutzer(
                    kennung(kennung),
                    "Vera ${'A' + index}",
                    "Gruppe$group",
                    BenutzerRolle.Student(nummer, null),
                )
            }
        JooqBenutzerRepository(server.database.asMigration()).addOrUpdate(students)
    }

    private fun openSearch() {
        login()
        page.navigate(server.url() + STUDENTEN)
    }

    /** Replaces the text of the search. The answer waits until somebody has done [meanwhile]. */
    private fun typeWithLateAnswer(
        text: String,
        meanwhile: () -> Unit,
    ) {
        val waiting = mutableListOf<Route>()
        page.route("**$STUDENTEN") { waiting += it }
        field(SEARCH).press("ControlOrMeta+a")
        page.keyboard().type(text)
        page.waitForCondition { waiting.isNotEmpty() }
        meanwhile()
        waiting.single().resume()
        page.unroute("**$STUDENTEN")
    }

    private fun login(javaScript: Boolean = true) {
        val options = Browser.NewContextOptions().setJavaScriptEnabled(javaScript)
        page = browser.newContext(options).newPage()
        page.onConsoleMessage { if ("Content Security Policy" in it.text()) blocked += it.text() }
        page.onRequest { if (it.url().endsWith(STUDENTEN)) it.postData()?.let(sent::add) }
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

    /** What a screen reader reads after a change. */
    private fun spoken() = page.locator("[aria-live=polite]")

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
