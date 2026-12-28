package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.Route
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.ColorScheme
import com.microsoft.playwright.options.WaitForSelectorState
import com.microsoft.playwright.options.WaitUntilState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.domain.ActionOutcome
import sigma.domain.Aenderungsvorgang
import sigma.domain.BenutzerRolle
import sigma.domain.PruefungsblockEvent
import sigma.domain.PruefungsblockId
import java.time.Clock

/**
 * Looks at the element with the focus: is it new, and does its outline stand out from what is
 * behind it? WCAG 2.1 asks for a contrast of at least 3 (criterion 1.4.11).
 */
private const val FOCUS =
    """
    () => {
        const e = document.activeElement
        window.reached ??= new Set()
        // A date field is reached several times in a row.
        const isNew = !window.reached.has(e) || window.last === e
        if (!e || e === document.body || !isNew) return null
        window.reached.add(e)
        window.last = e
        const luminance = color => {
            const [r, g, b] = color.match(/[\d.]+/g).map(x => x / 255)
                .map(x => x <= 0.04045 ? x / 12.92 : ((x + 0.055) / 1.055) ** 2.4)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        let behind = e.parentElement
        while (getComputedStyle(behind).backgroundColor === 'rgba(0, 0, 0, 0)') {
            behind = behind.parentElement
        }
        const style = getComputedStyle(e)
        const [dark, light] =
            [style.outlineColor, getComputedStyle(behind).backgroundColor]
                .map(luminance).sort((a, b) => a - b)
        const isVisible = style.outlineStyle === 'solid' && parseFloat(style.outlineWidth) >= 2 &&
            (light + 0.05) / (dark + 0.05) >= 3
        return isVisible ? 'visible' : e.outerHTML
    }
    """

/**
 * What the Tab key should have reached. Of several radio buttons it only reaches one, and never the
 * button that only the Enter key uses.
 */
private const val NOT_REACHED =
    """
    () => [...document.querySelectorAll(
        'a[href], button, input:not([type=hidden]), select, textarea, summary, [tabindex="0"]')]
        .filter(e => e.checkVisibility() && !window.reached.has(e) && e.type !== 'radio')
        .filter(e => !e.closest('[aria-hidden=true]'))
        .map(e => e.outerHTML)
    """

/** The colours of every element, after they have changed completely. Pico lets some fade. */
private const val COLORS =
    """
    () => {
        document.getAnimations().forEach(animation => animation.finish())
        return [...document.querySelectorAll('*')].map(e => {
            const s = getComputedStyle(e)
            return [e.tagName, s.color, s.backgroundColor, s.borderTopColor, s.colorScheme].join()
        })
    }
    """

/** Elements that are wider than the screen. A table may be, because it scrolls in its region. */
private const val TOO_WIDE =
    """
    () => [...document.querySelectorAll('body *')]
        .filter(e => !e.closest('.tabelle table'))
        .filter(e => e.getBoundingClientRect().right > innerWidth)
        .map(e => e.outerHTML)
    """

/** The kinds of the messages, by the colour that the browser shows. */
private const val MESSAGES =
    """
    () => {
        const kinds = ['error', 'warning', 'success']
        const colorOf = kind => {
            const example = document.body.appendChild(document.createElement('p'))
            example.style.color = `var(--${'$'}{kind})`
            const color = getComputedStyle(example).color
            example.remove()
            return color
        }
        const texts = [...document.querySelectorAll('main :is([role=alert], [role=status])')]
        const withoutColor = texts.filter(e => !e.closest('.meldung')).map(e => e.outerHTML)
        return withoutColor.concat([...document.querySelectorAll('.meldung')].map(e => {
            const color = getComputedStyle(e).borderLeftColor
            return kinds.find(kind => colorOf(kind) === color)?.toUpperCase()
        }))
    }
    """

/** The background of the strip that marks the test system, and if it is as wide as the page. */
private const val STRIP =
    """
    e => {
        const strip = e.closest('p')
        const isWide = strip.offsetWidth === document.documentElement.clientWidth
        return [getComputedStyle(strip).backgroundColor, isWide].join(' ')
    }
    """

/** What user story U33 asks of every page. The pages and their states are in [PAGE_STATES]. */
class JedeSeiteUiTest {
    private val blocked = mutableListOf<String>()
    private var page: Page? = null

    @AfterEach
    fun close() {
        page?.close()
    }

    @ParameterizedTest
    @MethodSource("states")
    fun `every page is accessible, light, fits a narrow screen and complies with the CSP`(
        state: PageState,
    ) {
        val page = open(state)

        assertThat(blocked).isEmpty()

        assertThat(AxeBuilder(page).analyze().violations).isEmpty()

        // The test system is easy to recognise.
        val strip = page.getByText("TESTSYSTEM", Page.GetByTextOptions().setExact(true))
        assertThat(strip).isVisible()
        assertThat(strip.evaluate(STRIP)).isEqualTo("rgb(255, 211, 77) true")

        // Red, yellow or green.
        assertThat(page.evaluate(MESSAGES)).isEqualTo(state.messages.map { it.name })

        // A browser that prefers dark pages.
        val light = page.evaluate(COLORS)
        page.emulateMedia(Page.EmulateMediaOptions().setColorScheme(ColorScheme.DARK))
        assertThat(page.evaluate(COLORS)).isEqualTo(light)

        // WCAG 2.1 asks for this at a width of 320 CSS pixels (criterion 1.4.10).
        page.setViewportSize(320, 720)
        assertThat(page.evaluate("document.documentElement.scrollWidth")).isEqualTo(320)
        assertThat(page.evaluate(TOO_WIDE) as List<*>).isEmpty()
    }

    @ParameterizedTest
    @MethodSource("states")
    fun `the Tab key reaches everything, and the focus is clearly visible`(state: PageState) {
        val page = open(state)
        // The Tab key would continue where an address like "#pruefer" leads.
        page.evaluate(
            "() => { const b = document.body; b.tabIndex = -1; b.focus(); " +
                "b.removeAttribute('tabindex') }",
        )

        val stops =
            generateSequence {
                page.keyboard().press("Tab")
                page.evaluate(FOCUS) as String?
            }.take(300).toList()

        assertThat(stops.distinct()).containsExactly("visible")
        assertThat(page.evaluate(NOT_REACHED) as List<*>).isEmpty()
    }

    @Test
    fun `no page is missing here`() {
        // From the server, so a new page needs an entry in PAGE_STATES.
        val mapping =
            server.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping::class.java)
        val mapped = mapping.handlerMethods.keys.flatMap { it.patternValues }

        assertThat(PAGE_STATES.map { it.path }.toSet())
            .isEqualTo(mapped.toSet() - WITHOUT_PAGE)
    }

    /**
     * The browser can compute the look of a page before all stylesheets have arrived, for example
     * to scroll to "#pruefer". Pico without sigma.css would ask for its own icons.
     */
    @ParameterizedTest
    @ValueSource(strings = ["pico.min.css", "sigma.css"])
    fun `the page never asks for the icons of Pico, whichever stylesheet is late`(late: String) {
        val page = newPage("uhoffmann")
        val waiting = mutableListOf<Route>()
        page.route("**/assets/$late") { waiting += it }

        val options = Page.NavigateOptions().setWaitUntil(WaitUntilState.COMMIT)
        page.navigate(server.url() + "/pruefungsblock/anlegen", options)
        val footer = page.locator("footer")
        footer.waitFor(Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED))
        page.waitForCondition { waiting.isNotEmpty() }
        repeat(10) {
            page.evaluate(COLORS)
            page.waitForTimeout(50.0)
        }
        waiting.forEach { it.resume() }
        page.waitForLoadState()

        assertThat(blocked).isEmpty()
        val icon = page.getByLabel("Datum").evaluate("e => getComputedStyle(e).backgroundImage")
        assertThat(icon).isEqualTo("url(\"${server.url()}/assets/kalender.svg\")")
    }

    /** Proves that the checks above can fail. */
    @Test
    fun `a blocked icon and dark colours would be noticed`() {
        val page = open(PAGE_STATES.first())
        val light = page.evaluate(COLORS)

        page.emulateMedia(Page.EmulateMediaOptions().setColorScheme(ColorScheme.DARK))
        page.evaluate("() => document.documentElement.removeAttribute('data-theme')")
        page.evaluate(
            "() => { document.body.style.backgroundImage = 'url(\"data:image/svg+xml,<svg/>\")' }",
        )

        assertThat(page.evaluate(COLORS)).isNotEqualTo(light)
        page.waitForCondition { blocked.isNotEmpty() }
        assertThat(blocked.single()).contains("data:image/svg+xml")
    }

    /** Collects what the Content Security Policy blocks. */
    private fun newPage(kennung: String?): Page {
        val page = context(kennung).newPage()
        this.page = page
        page.onConsoleMessage { if ("Content Security Policy" in it.text()) blocked += it.text() }
        return page
    }

    private fun open(state: PageState): Page {
        val page = newPage(state.kennung)
        state.open(Visit(page, server.url(), ::write))
        assertThat(page.locator("main")).containsText(state.text)
        page.waitForLoadState()
        return page
    }

    companion object {
        /** Addresses that only redirect or that only the script asks. */
        private val WITHOUT_PAGE = setOf("/", "/logout", "/sitzung", "/sitzung/verlaengern")

        private val database = TestDatabase().withBenutzer()
        private val server = startServer(database)
        private val playwright = Playwright.create()
        private val browser = playwright.chromium().launch()
        private val contexts = mutableMapOf<String?, BrowserContext>()
        private val repository =
            JooqPruefungsblockRepository(database.asApplication(), Clock.systemUTC())

        init {
            execute(
                database.asMigration(),
                "ALTER TABLE benutzer DROP CONSTRAINT benutzer_rolle_check; " +
                    "UPDATE benutzer SET rolle = 'unknown' WHERE kennung = '$BROKEN_KENNUNG'",
            )
        }

        @JvmStatic
        fun states() = PAGE_STATES

        @JvmStatic
        @AfterAll
        fun stop() {
            playwright.close()
            server.close()
        }

        /** Everybody logs in only once. */
        private fun context(kennung: String?): BrowserContext =
            contexts.getOrPut(kennung) {
                val options = Browser.NewContextOptions().setViewportSize(1280, 720)
                browser.newContext(options).also { if (kennung != null) login(it, kennung) }
            }

        private fun login(
            context: BrowserContext,
            kennung: String,
        ) {
            val page = context.newPage()
            page.navigate(server.url())
            page.getByLabel("Kennung").fill(kennung)
            page.getByLabel("Passwort").fill(TEST_PASSWORD)
            page.keyboard().press("Enter")
            assertThat(page.locator("nav")).isVisible()
            page.close()
        }

        private fun write(
            id: PruefungsblockId,
            events: List<PruefungsblockEvent>,
        ) {
            val aenderungsvorgang =
                Aenderungsvorgang(kennung("mklein"), BenutzerRolle.Pruefungsamt, "Test")
            val outcome =
                repository.change(
                    id,
                    aenderungsvorgang,
                ) { ActionOutcome.Accepted(events) }
            check(outcome is ActionOutcome.Accepted)
        }
    }
}
