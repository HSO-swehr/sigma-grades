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
import java.net.URLEncoder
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
        "amueller, Anna Müller, Student*in",
        "tfischer, Thomas Fischer, Prüfer*in",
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
        assertThat(client.firstPage().body()).contains("$name <small>Rolle: $rolle</small>")
    }

    @ParameterizedTest
    @CsvSource(
        "amueller,    wrong,             Kennung unbekannt oder Passwort falsch.",
        "unknown,     wrong,             Kennung unbekannt oder Passwort falsch.",
        "unknown,     $TEST_PASSWORD,    Kennung unbekannt oder Passwort falsch.",
        "amueller,    '',                Kennung unbekannt oder Passwort falsch.",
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

    /** Nobody learns which Benutzer exist from the message (user story U4). */
    @Test
    fun `an unknown Kennung gets the message of a wrong password`() {
        val unknown = client.login("unknown", TEST_PASSWORD).body()
        val wrong = client.login("amueller", "wrong").body()

        assertThat(unknown).contains("Kennung unbekannt oder Passwort falsch.")
        assertThat(unknown).doesNotContain("noch nicht bekannt")
        assertThat(unknown.replace("unknown", "amueller")).isEqualTo(wrong)
    }

    /** Red, yellow and green, see `sigma.css`. */
    @Test
    fun `the colour of a message says whether it is an error, a warning or a success`() {
        fun box(html: String) = Regex("class=\"meldung ([a-z]+)\"").findAll(html).single()

        val rejected = client.login("amueller", "wrong").body()

        assertThat(box(rejected).groupValues[1]).isEqualTo("fehler")
        listOf("inaktiv", "dauer", "zugang", "matrikelnummer").forEach {
            val html = client.get("/login?meldung=$it").body()
            assertThat(box(html).groupValues[1]).isEqualTo("warnung")
        }
        val loggedOut = client.get("/login?meldung=abgemeldet").body()
        assertThat(box(loggedOut).groupValues[1]).isEqualTo("erfolg")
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
        val login = client.get("/somewhere?a=1&b=%C3%A4").location!!
        assertThat(login).isEqualTo("/login?ziel=%2Fsomewhere%3Fa%3D1%26b%3D%25C3%25A4")
        // Requests that the browser sends on its own do not count.
        assertThat(client.get("/favicon.ico", accept = "image/png").location).isEqualTo("/login")
        assertThat(client.post("/somewhere").location).isEqualTo("/login")
        val target = hiddenTarget(client.get(login).body())
        assertThat(target).isEqualTo("/somewhere?a=1&b=%C3%A4")

        // The page keeps the target after a failed attempt.
        val failed = client.login("amueller", "wrong", target).body()
        assertThat(failed).contains("Kennung unbekannt oder Passwort falsch.")

        val response = client.login("amueller", target = hiddenTarget(failed))
        assertThat(response.location).isEqualTo("/somewhere?a=1&b=%C3%A4")
    }

    @Test
    fun `the requested page survives the end of a Sitzung`() {
        client.login("amueller")
        clock.advance(Duration.ofMinutes(30))

        val login = client.get("/somewhere").location!!

        assertThat(login).isEqualTo("/login?meldung=inaktiv&ziel=%2Fsomewhere")
        val html = client.get(login).body()
        assertThat(html).contains("weil Sie 30 Minuten nicht aktiv waren")
        assertThat(hiddenTarget(html)).isEqualTo("/somewhere")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "//example.org",
            "/\\example.org",
            "https://example.org",
            "example.org",
            "/a b",
            "/a\tb",
            "",
        ],
    )
    fun `a target that is no path of sigma leads to the first page`(target: String) {
        val html = client.get("/login?ziel=" + URLEncoder.encode(target, Charsets.UTF_8)).body()
        assertThat(html).contains("Anmeldung").doesNotContain("name=\"ziel\"", "example.org")

        assertThat(client.login("amueller", target = target).location).isEqualTo("/")
    }

    @Test
    fun `a target that is too long leads to the first page`() {
        val long = "/" + "a".repeat(500)
        assertThat(client.get(long).location).isEqualTo("/login")
        assertThat(client.get("/login?ziel=$long").body()).doesNotContain("name=\"ziel\"")

        assertThat(client.login("amueller", target = long).location).isEqualTo("/")
    }

    @ParameterizedTest
    @CsvSource(
        "/,        /login",
        "/unknown, /login?ziel=%2Funknown",
        "/error,   /login?ziel=%2Ferror",
        "/sitzung, /login?ziel=%2Fsitzung",
        "/login/x, /login?ziel=%2Flogin%2Fx",
    )
    fun `nothing except the login page is visible without login`(
        path: String,
        login: String,
    ) {
        val response = client.get(path)

        assertThat(response.statusCode()).isEqualTo(302)
        assertThat(response.location).isEqualTo(login)
        assertThat(response.body()).isEmpty()
    }

    @Test
    fun `the login page leads to the first page if somebody is logged in`() {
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
        assertThat(client.firstPage().statusCode()).isEqualTo(200)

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

        val html = client.firstPage().body()
        assertThat(html).contains("Ute Hoffmann <small>Rolle: Prüfer*in</small>")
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
        assertThat(client.firstPage().statusCode()).isEqualTo(200)
        clock.advance(Duration.ofMinutes(29))
        assertThat(client.firstPage().statusCode()).isEqualTo(200)

        clock.advance(Duration.ofMinutes(30))

        assertThat(client.get("/").location).isEqualTo("/login?meldung=inaktiv")
        assertThat(client.get("/").location).isEqualTo("/login")
    }

    @Test
    fun `the Sitzung ends after 8 hours in spite of activity`() {
        client.login("amueller")
        repeat(23) {
            clock.advance(Duration.ofMinutes(20))
            assertThat(client.firstPage().statusCode()).isEqualTo(200)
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
        val other = TestClient(server.url()).apply { login("tfischer") }
        val foreign = other.csrf("/")
        assertThat(foreign).isNotEqualTo(client.csrf("/"))

        listOf(client.post(path), client.post(path, foreign)).forEach {
            assertThat(it.statusCode()).isEqualTo(403)
            assertThat(it.body()).contains("Ihre Eingabe wurde nicht übernommen", "Version: ")
        }

        assertThat(client.firstPage().statusCode()).isEqualTo(200)
    }

    @ParameterizedTest
    @CsvSource(
        "Sec-Fetch-Site, cross-site",
        "Sec-Fetch-Site, same-site",
        "Origin,         https://example.org",
        "Origin,         null",
        "Origin,         http://localhost:1",
    )
    fun `the login refuses a form that another website has sent`(
        header: String,
        value: String,
    ) {
        val foreign = TestClient(server.url(), mapOf(header to value))

        val response = foreign.login("amueller")

        assertThat(response.statusCode()).isEqualTo(403)
        assertThat(response.body()).contains("Ihre Eingabe wurde nicht übernommen")
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty()
        assertThat(foreign.cookie).isNull()
    }

    @Test
    fun `the login accepts the form of its own page as browsers send it`() {
        val origin = server.url().replace("localhost", "LOCALHOST")
        listOf(
            mapOf("Origin" to origin, "Sec-Fetch-Site" to "same-origin"),
            mapOf("Origin" to origin),
            mapOf("Sec-Fetch-Site" to "same-origin"),
        ).forEach { headers ->
            val browser = TestClient(server.url(), headers)
            assertThat(browser.login("amueller").location).isEqualTo("/")
            assertThat(browser.firstPage().statusCode()).isEqualTo(200)
        }
    }

    @Test
    fun `the login page contains no CSRF token, because that would need a session`() {
        val html = client.get("/login").body()

        assertThat(html).contains("action=\"/login\"").doesNotContain("_csrf")
        assertThat(client.cookie).isNull()
    }

    @Test
    fun `the cookie is protected and has a new value after every login`() {
        // An ID that somebody else has chosen is not taken over.
        client.cookie = "JSESSIONID=0123456789ABCDEF0123456789ABCDEF"
        val prepared = client.cookie

        val first =
            client
                .login("amueller")
                .headers()
                .firstValue("Set-Cookie")
                .get()

        assertThat(first.split("; ")).contains("Path=/", "Secure", "HttpOnly", "SameSite=Lax")
        val afterFirst = client.cookie
        assertThat(afterFirst).isNotEqualTo(prepared).startsWith("JSESSIONID=")

        val second =
            client
                .login("amueller")
                .headers()
                .firstValue("Set-Cookie")
                .get()

        assertThat(second.split("; ")).contains("Secure", "HttpOnly", "SameSite=Lax")
        assertThat(client.cookie).isNotEqualTo(afterFirst)
        listOf(prepared, afterFirst).forEach {
            client.cookie = it
            assertThat(client.get("/").location).isEqualTo("/login")
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["/", "/noten", "/login", "/unknown", "/assets/sitzung.js"])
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
        assertThat(client.firstPage().body())
            .contains("Anna &lt;script&gt;x&lt;/script&gt;")
            .doesNotContain("<script>x")

        val other = TestClient(server.url())
        assertThat(other.login("\"><b>x</b>", "wrong").body()).doesNotContain("\"><b>")
    }

    @Test
    fun `every page shows the commit and that this is a test system`() {
        client.login("amueller")
        val pages = listOf(client.firstPage(), client.get("/unknown"))
        val login = TestClient(server.url()).get("/login")

        assertThat(pages[1].statusCode()).isEqualTo(404)
        assertThat(pages[1].body()).contains("Diese Seite gibt es nicht.")
        (pages + login).forEach { assertThat(it.body()).contains("TESTSYSTEM", "Version: ") }
    }

    /** Changes the Benutzerdatenbank, which the application itself must not do. */
    private fun sql(sql: String) = execute(database.asMigration(), sql)

    /** The value of the hidden field of the login form. */
    private fun hiddenTarget(html: String): String? =
        Regex("name=\"ziel\" value=\"([^\"]*)\"")
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.replace("&amp;", "&")

    private companion object {
        val database = TestDatabase().ready()
        val clock = TestClock()
        val server = startServer(database, clock = clock)

        @JvmStatic
        @AfterAll
        fun stop() = server.close()
    }
}
