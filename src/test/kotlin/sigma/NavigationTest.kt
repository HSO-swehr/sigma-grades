package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val LISTE = "/pruefungsbloecke"
private const val NOTEN = "/noten"
private const val STUDENTEN = "/studenten"
private const val STUDENTEN_ENTRY = "<a href=\"$STUDENTEN\">Studierende</a>"

/** The navigation and the address `/` depend on the Rolle (user story U33). */
class NavigationTest {
    @ParameterizedTest
    @CsvSource(
        "amueller, /noten, Meine Noten, ''",
        "tfischer, /pruefungsbloecke, Meine Prüfungsblöcke, ''",
        "uhoffmann, /pruefungsbloecke, Prüfungsblöcke, '$STUDENTEN_ENTRY'",
    )
    fun `every Rolle sees exactly its entries, and the address without a path leads there`(
        kennung: String,
        url: String,
        text: String,
        others: String,
    ) {
        val client = TestClient(server.url())

        // After the login, too.
        assertThat(client.login(kennung).location).isEqualTo("/")
        val start = client.get("/")

        assertThat(start.statusCode()).isEqualTo(303)
        assertThat(start.location).isEqualTo(url)
        assertThat(start.body()).isEmpty()
        val page = client.get(url)
        assertThat(page.statusCode()).isEqualTo(200)
        assertThat(page.body()).contains("<h1>$text</h1>")
        val current = "<a href=\"$url\" aria-current=\"page\">$text</a>"
        assertThat(navigation(page.body()))
            .isEqualTo(listOf(current, others).filter { it.isNotEmpty() })
    }

    @Test
    fun `without a login there is no navigation and no way past the login`() {
        val client = TestClient(server.url())

        assertThat(client.get("/").statusCode()).isEqualTo(302)
        assertThat(client.get("/").location).isEqualTo("/login")
        assertThat(client.get("/login").body())
            .contains("<a class=\"zum-inhalt\" href=\"#inhalt\">")
            .doesNotContain("<nav", LISTE, NOTEN, STUDENTEN, "Abmelden")
    }

    @Test
    fun `only the address of an entry highlights it`() {
        val client = loggedIn("uhoffmann")
        val current = "<a href=\"$LISTE\" aria-current=\"page\">Prüfungsblöcke</a>"
        val other = "<a href=\"$LISTE\">Prüfungsblöcke</a>"

        listOf(LISTE, "$LISTE?semester=2026-SS", "$LISTE?semester=x").forEach {
            assertThat(navigation(client.get(it).body())).containsExactly(current, STUDENTEN_ENTRY)
        }
        assertThat(navigation(client.get(STUDENTEN).body())).containsExactly(
            other,
            "<a href=\"$STUDENTEN\" aria-current=\"page\">Studierende</a>",
        )
        listOf(
            "$LISTE/importieren",
            "/pruefungsblock/anlegen",
            "/gibt-es-nicht",
            NOTEN,
            "/error",
            "$STUDENTEN/amueller",
        ).forEach {
            assertThat(navigation(client.get(it).body())).containsExactly(other, STUDENTEN_ENTRY)
        }
    }

    /** Otherwise the answer would say that the page exists (architecture, section 8.5). */
    @ParameterizedTest
    @CsvSource(
        "amueller, $LISTE",
        "amueller, $STUDENTEN",
        "tfischer, $NOTEN",
        "tfischer, $STUDENTEN",
        "uhoffmann, $NOTEN",
    )
    fun `a forbidden page and an unknown address get the same answer`(
        kennung: String,
        forbidden: String,
    ) {
        val client = loggedIn(kennung)
        val token = Regex("name=\"_csrf\" value=\"[^\"]+\"")

        val responses = listOf(forbidden, "/gibt-es-nicht").map(client::get)

        assertThat(responses.map { it.statusCode() }).containsOnly(404)
        assertThat(responses.map { it.body().replace(token, "") }.toSet()).hasSize(1)
    }

    private fun navigation(html: String): List<String> {
        val nav = html.substringAfter("<nav ", "").substringBefore("</nav>")
        return Regex("<a .*?</a>").findAll(nav).map { it.value }.toList()
    }

    private fun loggedIn(kennung: String) =
        TestClient(server.url()).apply { check(login(kennung).statusCode() == 303) }

    private companion object {
        val server = startServer(TestDatabase().withBenutzer(), clock = TestClock())

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
