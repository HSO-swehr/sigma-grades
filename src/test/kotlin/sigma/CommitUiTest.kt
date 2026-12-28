package sigma

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class CommitUiTest {
    @Test
    fun `the first page after the login shows the commit and is accessible`() {
        startServer(TestDatabase().withBenutzer()).use { server ->
            Playwright.create().use { playwright ->
                val page = playwright.chromium().launch().newPage()
                page.navigate(server.url())
                page.getByLabel("Kennung").fill("amueller")
                page.getByLabel("Passwort").fill(TEST_PASSWORD)
                page.keyboard().press("Enter")

                assertThat(page.getByRole(AriaRole.HEADING)).hasText("Meine Noten")
                val footer = page.getByRole(AriaRole.CONTENTINFO)
                assertThat(footer).hasText("Version: ${expectedCommit()}")
                assertThat(AxeBuilder(page).analyze().violations).isEmpty()
            }
        }
    }

    /** Determined independently of the build, so that a wrong or outdated commit is noticed. */
    private fun expectedCommit(): String {
        val fromEnvironment = System.getenv("SIGMA_COMMIT")?.trim().orEmpty()
        val commit = fromEnvironment.ifEmpty { git("rev-parse", "HEAD") }
        val dirty =
            if (fromEnvironment.isEmpty()) {
                git("status", "--porcelain").isNotEmpty()
            } else {
                commit.endsWith("-dirty")
            }
        return commit.take(7) + if (dirty) "-dirty" else ""
    }

    private fun git(vararg arguments: String): String {
        val process =
            ProcessBuilder("git", *arguments)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git failed" }
        return output.trim()
    }
}
