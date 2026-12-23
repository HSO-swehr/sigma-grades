package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.main.commit

class StartseiteUiTest {
    @Test
    fun `shows the commit and is accessible`() {
        startServer(TestDatabase().migrated()).use { server ->
            Playwright.create().use { playwright ->
                val page = playwright.chromium().launch().newPage()
                page.navigate(server.url())

                assertThat(page.getByRole(AriaRole.HEADING)).hasText("Startseite")
                assertThat(page.getByRole(AriaRole.CONTENTINFO)).hasText("Version: ${commit()}")
                assertThat(commit()).matches("[0-9a-f]{7}(-dirty)?")
                assertThat(AxeBuilder(page).analyze().violations).isEmpty()
            }
        }
    }
}
