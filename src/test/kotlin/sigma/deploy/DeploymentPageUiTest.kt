package sigma.deploy

import com.deque.html.axecore.playwright.AxeBuilder
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat
import com.microsoft.playwright.options.AriaRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.io.path.copyTo
import kotlin.io.path.readLines
import kotlin.io.path.readText

class DeploymentPageUiTest {
    @Test
    fun `is accessible in every state and shows no settings`() {
        TestInstallation().use { sigma ->
            val running = sigma.directory.resolve("running.html")
            sigma.setUp()
            val success = sigma.page.copyTo(sigma.directory.resolve("success.html"))
            sigma.command("copy-page", "cp '${sigma.page}' '$running'")
            val docker = sigma.directory.parent.resolve("bin/docker")
            sigma.command("docker-original", docker.readText())
            sigma.command(
                "docker",
                "[[ \"\$*\" != *migrate ]] || { copy-page; exit 1; }\nexec docker-original \"\$@\"",
            )
            assertThat(sigma.run("setup")).isNotZero()

            Playwright.create().use { playwright ->
                val page = playwright.chromium().launch().newPage()
                mapOf(
                    success to "Deployment erfolgreich",
                    running to "Deployment läuft",
                    sigma.page to "Deployment fehlgeschlagen",
                ).forEach { (file, heading) ->
                    page.navigate(file.toUri().toString())
                    assertThat(page.getByRole(AriaRole.HEADING)).hasText(heading)
                    assertThat(page.getByRole(AriaRole.MAIN)).containsText(FIRST.take(7))
                    assertThat(AxeBuilder(page).analyze().violations).isEmpty()
                    sigma.settings
                        .readLines()
                        .filter { "=" in it }
                        .forEach {
                            assertThat(file.readText()).doesNotContain(it.substringAfter("="))
                        }
                }
            }
        }
    }
}
