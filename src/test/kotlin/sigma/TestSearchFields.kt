package sigma

import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import java.util.regex.Pattern

private const val NOTHING_SEARCHED = "Es wurde nichts gesucht, weil der Suchbegriff fehlt."

/** The values of the buttons with the name `aktion`. The Enter key uses the first one of a form. */
fun buttons(html: String): List<String> =
    Regex("name=\"aktion\" value=\"([^\"]+)").findAll(html).map { it.groupValues[1] }.toList()

/**
 * The Enter key in one of the two search fields of the open form searches in the section of that
 * field, and the page continues there. This needs JavaScript (ADR 3).
 */
fun assertEnterSearchesInItsSection(page: Page) {
    val pruefer = section(page, "Prüfer*innen")
    val studiengaenge = section(page, "Studiengänge")

    pressEnter(studiengaenge, "Name oder ID", "")
    assertThat(studiengaenge.getByText(NOTHING_SEARCHED)).isVisible()
    assertThat(pruefer.getByText(NOTHING_SEARCHED)).hasCount(0)
    assertThat(page).hasURL(Pattern.compile("#studiengaenge$"))

    pressEnter(studiengaenge, "Name oder ID", "wirtschaft")
    assertThat(studiengaenge.getByLabel("Wirtschaftsinformatik (WIN-B)")).isVisible()
    assertThat(page.getByText(NOTHING_SEARCHED)).hasCount(0)
    assertThat(page).hasURL(Pattern.compile("#studiengaenge$"))

    pressEnter(pruefer, "Name oder Kennung", "fischer")
    assertThat(pruefer.getByLabel("Sabine Fischer (sfischer)")).isVisible()
    assertThat(page.getByText(NOTHING_SEARCHED)).hasCount(0)
    assertThat(page).hasURL(Pattern.compile("#pruefer$"))

    // The other field still has its word.
    pressEnter(pruefer, "Name oder Kennung", "")
    assertThat(pruefer.getByText(NOTHING_SEARCHED)).isVisible()
    assertThat(studiengaenge.getByText(NOTHING_SEARCHED)).hasCount(0)
    assertThat(page).hasURL(Pattern.compile("#pruefer$"))
}

private fun section(
    page: Page,
    name: String,
): Locator = page.getByRole(AriaRole.GROUP, Page.GetByRoleOptions().setName(name).setExact(true))

private fun pressEnter(
    section: Locator,
    label: String,
    search: String,
) {
    val field = section.getByLabel(label, Locator.GetByLabelOptions().setExact(true))
    field.fill(search)
    field.press("Enter")
}
