package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.domain.Authentication
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import java.time.Duration

/** Login, Sitzungen and their protection, tested with the complete server. */
class LoginTest {
    private val client = TestClient(server.url())

    @BeforeEach
    fun restoreBenutzer() {
        sql("DELETE FROM benutzer")
        database.withBenutzer()
    }

    // ---------- Login ----------

    @ParameterizedTest
    @CsvSource(
        "amueller, Anna Müller, Studierende",
        "tfischer, Thomas Fischer, Prüfer*innen",
        "uhoffmann, Ute Hoffmann, Prüfungsamt",
        "' UHoffmann ', Ute Hoffmann, Prüfungsamt",
    )
    fun `every Rolle can log in`(
        kennung: String,
        name: String,
        rolle: String,
    ) {
        val response = client.login(kennung)

        assertThat(response.statusCode()).isEqualTo(303)
        assertThat(response.location).isEqualTo("/")
        assertThat(client.get("/").body()).contains("Angemeldet: $name, Rolle: $rolle")
    }

    @ParameterizedTest
    @CsvSource(
        "amueller,    wrong,             Kennung oder Passwort falsch.",
        "unknown,     wrong,             Kennung oder Passwort falsch.",
        "amueller,    '',                Kennung oder Passwort falsch.",
        "unknown,     $TEST_PASSWORD,    Ihre Kennung ist in sigma noch nicht bekannt",
        "orollenlos,  $TEST_PASSWORD,    Ihrer Kennung ist in sigma keine Rolle zugeordnet",
    )
    fun `the message says why somebody gets no access`(
        kennung: String,
        password: String,
        message: String,
    ) {
        val response = client.login(kennung, password)

        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).contains(message, "value=\"$kennung\"")
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the log contains the Kennung only if the password was right`(output: CapturedOutput) {
        client.login("secret-typed-as-kennung", "wrong")
        client.login("orollenlos")

        assertThat(output.all)
            .contains("Login of orollenlos rejected: NO_ROLLE")
            .doesNotContain("secret-typed-as-kennung", TEST_PASSWORD)
    }

    @Test
    fun `a student with a different Matrikelnummer gets no access`() {
        val kennung = Benutzerkennung.of("amueller")!!
        val other = Authentication.Successful(kennung, Matrikelnummer.of("999999"))
        startServer(database, authenticator = { _, _ -> other }).use {
            val client = TestClient(it.url())

            assertThat(client.login("amueller").body())
                .contains("Die Matrikelnummer Ihres Hochschulkontos stimmt nicht")
                .doesNotContain("999999", "100001")
            assertThat(client.get("/").location).isEqualTo("/login")
        }
    }

    @Test
    fun `opens the requested page after the login`() {
        assertThat(client.get("/somewhere?a=1&b=2").location).isEqualTo("/login")
        // Requests that the browser sends on its own do not count.
        client.get("/favicon.ico", accept = "image/png")

        assertThat(client.login("amueller").location).isEqualTo("/somewhere?a=1&b=2")
    }

    @ParameterizedTest
    @ValueSource(strings = ["/", "/unknown", "/error", "/sitzung", "/login/x"])
    fun `nothing except the login page is visible without login`(path: String) {
        val response = client.get(path)

        assertThat(response.statusCode()).isEqualTo(302)
        assertThat(response.location).isEqualTo("/login")
        assertThat(response.body()).isEmpty()
    }

    @Test
    fun `the login page leads to the Startseite if somebody is logged in`() {
        client.login("amueller")
        assertThat(client.get("/login").location).isEqualTo("/")
    }

    @Test
    fun `the logout ends the Sitzung`() {
        client.login("amueller")
        val cookie = client.cookie

        val response = client.post("/logout", client.csrf("/"))

        assertThat(response.location).isEqualTo("/login?meldung=abgemeldet")
        client.cookie = cookie
        assertThat(client.get("/").location).isEqualTo("/login")
        assertThat(client.get("/login?meldung=abgemeldet").body()).contains("Sie sind abgemeldet.")
    }

    @Test
    fun `an unknown message is ignored`() {
        val response = client.get("/login?meldung=%3Cb%3E")
        assertThat(response.statusCode()).isEqualTo(200)
        assertThat(response.body()).doesNotContain("role=\"alert\"", "<b>")
    }

    // ---------- Changes in the Benutzerdatenbank (ADR 10) ----------

    @ParameterizedTest
    @ValueSource(
        strings = [
            "UPDATE benutzer SET rolle = NULL WHERE kennung = 'uhoffmann'",
            "DELETE FROM benutzer WHERE kennung = 'uhoffmann'",
        ],
    )
    fun `the Sitzung ends with the next request after losing the Rolle`(change: String) {
        client.login("uhoffmann")
        assertThat(client.get("/").statusCode()).isEqualTo(200)

        sql(change)

        val response = client.get("/")
        assertThat(response.location).isEqualTo("/login?meldung=zugang")
        assertThat(response.body()).isEmpty()
        assertThat(client.get("/login?meldung=zugang").body()).contains("keinen Zugang mehr")
        // Also if the Rolle comes back.
        sql("DELETE FROM benutzer")
        database.withBenutzer()
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    fun `a new Rolle applies immediately and the Benutzer stays logged in`() {
        client.login("uhoffmann")
        val cookie = client.cookie

        sql("UPDATE benutzer SET rolle = 'pruefer' WHERE kennung = 'uhoffmann'")

        val html = client.get("/").body()
        assertThat(html).contains("Ute Hoffmann, Rolle: Prüfer*innen")
        assertThat(html).doesNotContain("Prüfungsamt")
        assertThat(client.cookie).isEqualTo(cookie)
    }

    @Test
    fun `the Sitzung ends if the Matrikelnummer changes`() {
        client.login("amueller")
        sql("UPDATE benutzer SET matrikelnummer = '999999' WHERE kennung = 'amueller'")

        assertThat(client.get("/").location).isEqualTo("/login?meldung=matrikelnummer")
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    fun `invalid data is an error and not just the end of the Sitzung`() {
        val database = TestDatabase().withBenutzer()
        startServer(database).use {
            val client = TestClient(it.url())
            client.login("uhoffmann")
            execute(
                database.asMigration(),
                "ALTER TABLE benutzer DROP CONSTRAINT benutzer_rolle_check; " +
                    "UPDATE benutzer SET rolle = 'unknown' WHERE kennung = 'uhoffmann'",
            )

            val response = client.get("/")

            assertThat(response.statusCode()).isEqualTo(500)
            assertThat(response.body()).contains("Technischer Fehler", "Version: ")
        }
    }

    // ---------- Duration ----------

    @Test
    fun `the Sitzung ends after 30 minutes without activity`() {
        client.login("amueller")
        clock.advance(Duration.ofMinutes(29))
        assertThat(client.get("/").statusCode()).isEqualTo(200)
        clock.advance(Duration.ofMinutes(29))
        assertThat(client.get("/").statusCode()).isEqualTo(200)

        clock.advance(Duration.ofMinutes(30))

        assertThat(client.get("/").location).isEqualTo("/login?meldung=inaktiv")
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    fun `the Sitzung ends after 8 hours in spite of activity`() {
        client.login("amueller")
        repeat(23) {
            clock.advance(Duration.ofMinutes(20))
            assertThat(client.get("/").statusCode()).isEqualTo(200)
        }

        clock.advance(Duration.ofMinutes(20))

        assertThat(client.get("/").location).isEqualTo("/login?meldung=dauer")
    }

    @Test
    fun `asking for the status does not extend the Sitzung, but the button does`() {
        client.login("amueller")
        val csrf = client.csrf("/")
        clock.advance(Duration.ofMinutes(26))
        assertThat(
            client.get("/sitzung", accept = "*/*").body(),
        ).contains("nicht aktiv", "\"canExtend\":true")

        assertThat(client.post("/sitzung/verlaengern", csrf).body())
            .contains("\"hint\":\"\"", "\"canExtend\":false")
        clock.advance(Duration.ofMinutes(29))
        assertThat(client.get("/sitzung", accept = "*/*").statusCode()).isEqualTo(200)
        clock.advance(Duration.ofMinutes(1))

        assertThat(
            client.get("/sitzung", accept = "*/*").location,
        ).isEqualTo("/login?meldung=inaktiv")
    }

    @Test
    fun `a form leads to the login after the end of the Sitzung`() {
        client.login("amueller")
        val csrf = client.csrf("/")
        clock.advance(Duration.ofMinutes(30))

        assertThat(client.post("/logout", csrf).location).isEqualTo("/login?meldung=inaktiv")
    }

    // ---------- Protection ----------

    @ParameterizedTest
    @ValueSource(strings = ["/logout", "/sitzung/verlaengern"])
    fun `rejects forms without a valid CSRF token`(path: String) {
        client.login("amueller")
        val foreign = TestClient(server.url()).csrf("/login")

        listOf(client.post(path), client.post(path, foreign)).forEach {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Ihre Eingabe wurde nicht übernommen", "Version: ")
        }

        assertThat(client.get("/").statusCode()).isEqualTo(200)
    }

    @Test
    fun `the login needs a CSRF token, too`() {
        val response =
            client.post("/login", "kennung" to "amueller", "passwort" to TEST_PASSWORD)

        assertThat(response.location).isEqualTo("/login?meldung=veraltet")
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    fun `the cookie is protected and has a new value after the login`() {
        val header =
            client
                .get("/login")
                .headers()
                .firstValue("Set-Cookie")
                .get()
        assertThat(header.split("; "))
            .contains("Path=/", "Secure", "HttpOnly", "SameSite=Lax")
        val before = client.cookie

        val afterLogin =
            client
                .login("amueller")
                .headers()
                .firstValue("Set-Cookie")
                .get()

        assertThat(afterLogin.split("; ")).contains("Secure", "HttpOnly", "SameSite=Lax")
        assertThat(client.cookie).isNotEqualTo(before)
        client.cookie = before
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @ParameterizedTest
    @ValueSource(strings = ["/", "/login", "/unknown", "/assets/sitzung.js"])
    fun `all responses have a strict Content Security Policy`(path: String) {
        client.login("amueller")

        val headers = client.get(path).headers()

        assertThat(headers.firstValue("Content-Security-Policy").get().split("; "))
            .contains("default-src 'self'", "frame-ancestors 'none'")
            .noneMatch { "unsafe" in it || "script-src" in it }
        assertThat(headers.firstValue("Cache-Control").get()).contains("no-store")
    }

    @Test
    fun `names and input with HTML appear as text`() {
        sql("UPDATE benutzer SET nachname = '<script>x</script>' WHERE kennung = 'amueller'")
        client.login("amueller")
        assertThat(client.get("/").body())
            .contains("Anna &lt;script&gt;x&lt;/script&gt;")
            .doesNotContain("<script>x")

        val other = TestClient(server.url())
        assertThat(other.login("\"><b>x</b>", "wrong").body()).doesNotContain("\"><b>")
    }

    @Test
    fun `every page shows the commit and that this is a test system`() {
        client.login("amueller")
        val pages = listOf(client.get("/"), client.get("/unknown"))
        val login = TestClient(server.url()).get("/login")

        assertThat(pages[1].statusCode()).isEqualTo(404)
        assertThat(pages[1].body()).contains("Diese Seite gibt es nicht.")
        (pages + login).forEach { assertThat(it.body()).contains("TESTSYSTEM", "Version: ") }
    }

    /** Changes the Benutzerdatenbank, which the application itself must not do. */
    private fun sql(sql: String) = execute(database.asMigration(), sql)

    private companion object {
        val database = TestDatabase().ready()
        val clock = TestClock()
        val server = startServer(database, clock = clock)

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
