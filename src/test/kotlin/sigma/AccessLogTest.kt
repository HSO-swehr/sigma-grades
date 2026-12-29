package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.tomcat.TomcatWebServer
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import java.net.InetAddress
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readLines

/** What the access log contains (user story U34), tested with the complete server. */
class AccessLogTest {
    private val directory = Files.createTempDirectory(Path.of("/tmp"), "sigma-access-log-")
    private val clock = TestClock()
    private val database = TestDatabase().withBenutzer()
    private val server = startServer(database, "sigma.access-log=$directory", clock = clock)

    @AfterEach
    fun stop() {
        server.close()
        directory.toFile().deleteRecursively()
    }

    @Test
    fun `every request of a logged-in Benutzer is one line with all values`() {
        val headers = mapOf("X-Forwarded-For" to "10.1.2.3", "User-Agent" to "a \"b\" c\\d\te")
        val client = TestClient(server.url(), headers)
        val start = Instant.now().truncatedTo(ChronoUnit.MILLIS)

        client.login("amueller")
        val sitzungId = sitzungId(client)
        client.get("/unknown")
        val csrf = client.csrf("/noten")
        client.post("/logout")
        client.post("/logout", csrf)

        val lines = lines(6)
        val end = "\"a \\\"b\\\" c\\\\d\\te\" amueller $sitzungId"
        assertThat(lines.map { it.substringAfter(" ") }).containsExactly(
            "10.1.2.3 \"POST /login HTTP/1.1\" 303 $end",
            "10.1.2.3 \"GET /sitzung HTTP/1.1\" 200 $end",
            "10.1.2.3 \"GET /unknown HTTP/1.1\" 404 $end",
            "10.1.2.3 \"GET /noten HTTP/1.1\" 200 $end",
            "10.1.2.3 \"POST /logout HTTP/1.1\" 403 $end",
            "10.1.2.3 \"POST /logout HTTP/1.1\" 303 $end",
        )
        val times = lines.map { OffsetDateTime.parse(it.substringBefore(" ")).toInstant() }
        assertThat(times).isSorted().allSatisfy { assertThat(it).isBetween(start, Instant.now()) }
    }

    @Test
    fun `without a web server in front, the IP address is the one of the connection`() {
        TestClient(server.url()).login("amueller")

        val address = lines(1).single().split(" ")[1]
        assertThat(InetAddress.getByName(address).isLoopbackAddress).isTrue()
    }

    @Test
    fun `a login belongs to the Sitzung that it starts`() {
        val client = TestClient(server.url())

        client.login("amueller")
        val first = sitzungId(client)
        client.login("tfischer")
        val second = sitzungId(client)

        assertThat(first).isNotEqualTo(second)
        assertThat(lines(4).map { it.split(" ").takeLast(2) }).containsExactly(
            listOf("amueller", first),
            listOf("amueller", first),
            listOf("tfischer", second),
            listOf("tfischer", second),
        )
    }

    @Test
    fun `nothing is recorded without a Sitzung`() {
        val anonymous = TestClient(server.url())
        listOf("/", "/login", "/noten", "/unknown", "/assets/sigma.css").forEach(anonymous::get)
        anonymous.post("/logout")
        anonymous.login("amueller", "wrong")
        anonymous.login("unknown")
        anonymous.login("orollenlos")

        val student = TestClient(server.url()).apply { login("amueller") }
        // The files of the pages are the same for everybody.
        assertThat(student.get("/assets/sigma.css").statusCode()).isEqualTo(200)
        clock.advance(Duration.ofMinutes(30))
        assertThat(student.get("/noten").location).startsWith("/login?meldung=inaktiv")

        val pruefungsamt = TestClient(server.url()).apply { login("uhoffmann") }
        execute(
            database.asMigration(),
            "UPDATE benutzer SET rolle = NULL WHERE kennung = 'uhoffmann'",
        )
        assertThat(pruefungsamt.get("/studenten").location).startsWith("/login?meldung=zugang")

        TestClient(server.url()).login("tfischer")

        assertThat(lines(3).map { "${request(it)} ${kennung(it)}" })
            .containsExactly(
                "POST /login HTTP/1.1 amueller",
                "POST /login HTTP/1.1 uhoffmann",
                "POST /login HTTP/1.1 tfischer",
            )
    }

    /** Architecture, section 8.11. Whoever knows the cookie can take over the Sitzung. */
    @Test
    fun `the log contains no secrets, names, Matrikelnummern and search terms`() {
        val client = TestClient(server.url()).apply { login("uhoffmann") }
        val csrf = client.csrf("/studenten")
        listOf("Müller", "100001").forEach {
            client.post("/studenten", csrf, "suche" to it)
            assertThat(client.get("/studenten").body()).contains("Müller, Anna")
        }
        assertThat(client.get("/studenten/amueller").body()).contains("Anna", "100001")

        val lines = lines(7)

        assertThat(lines.map(::kennung)).containsOnly("uhoffmann")
        assertThat(lines.joinToString("\n"))
            .contains("\"POST /studenten HTTP/1.1\"", "\"GET /studenten/amueller HTTP/1.1\"")
            .doesNotContain(client.cookie!!.substringAfter("="), csrf.second, TEST_PASSWORD)
            .doesNotContain("Müller", "M%C3%BCller", "100001", "Anna", "Hoffmann", "Ute")
    }

    /** The two that sigma puts into addresses, except the target of the login. */
    @Test
    fun `the log contains the valid parameters of an address`() {
        val client = TestClient(server.url()).apply { login("tfischer") }

        client.get("/pruefungsbloecke?semester=2026-WS")
        client.get("/pruefungsbloecke?semester=2026-SS")
        client.get("/login?meldung=inaktiv")

        assertThat(requests(4).drop(1)).containsExactly(
            "GET /pruefungsbloecke?semester=2026-WS HTTP/1.1",
            "GET /pruefungsbloecke?semester=2026-SS HTTP/1.1",
            "GET /login?meldung=inaktiv HTTP/1.1",
        )
    }

    /** sigma never creates such addresses, but it also accepts the fields of its forms there. */
    @Test
    fun `the log contains no other parameters and values of an address`() {
        val client = TestClient(server.url())
        val password = URLEncoder.encode(TEST_PASSWORD, Charsets.UTF_8)

        val login = client.post("/login?kennung=uhoffmann&passwort=$password")
        assertThat(login.location).isEqualTo("/")
        client.post("/studenten?suche=100001", client.csrf("/studenten"))
        assertThat(client.get("/studenten").body()).contains("Müller, Anna")
        client.get("/login?ziel=%2Fstudenten%3Fsuche%3D100001")
        client.get("/pruefungsbloecke?semester=100001&semester=&semester&meldung=anna&&=")
        client.get("/studenten?100001&semester=2026-WS&suche=anna&meldung=dauer")

        assertThat(requests(7)).containsExactly(
            "POST /login HTTP/1.1",
            "GET /studenten HTTP/1.1",
            "POST /studenten HTTP/1.1",
            "GET /studenten HTTP/1.1",
            "GET /login HTTP/1.1",
            "GET /pruefungsbloecke HTTP/1.1",
            "GET /studenten?semester=2026-WS&meldung=dauer HTTP/1.1",
        )
    }

    @Test
    fun `the server starts a new file at midnight without a request`() {
        val webServer = (server as ServletWebServerApplicationContext).webServer as TomcatWebServer
        val engine = webServer.tomcat.engine
        assertThat(engine.backgroundProcessorDelay).isBetween(1, 60)
        assertThat(files()).containsExactly("access.2026-12-23.1.log")

        clock.advance(Duration.ofDays(1))
        // Tomcat calls it after the delay above.
        engine.backgroundProcess()

        assertThat(files()).containsExactly("access.2026-12-23.1.log", "access.2026-12-24.1.log")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `requests succeed although the log cannot be written`(output: CapturedOutput) {
        directory.toFile().deleteRecursively()
        val client = TestClient(server.url())

        assertThat(client.login("amueller").location).isEqualTo("/")
        assertThat(client.get("/noten").statusCode()).isEqualTo(200)

        await { "The access log is incomplete" in output.all }
        assertThat(client.get("/noten").statusCode()).isEqualTo(200)
    }

    /** Waits for the last line, because the server writes it after the response. */
    private fun lines(count: Int): List<String> {
        fun lines() = directory.listDirectoryEntries().sorted().flatMap { it.readLines() }
        await { lines().size >= count }
        return lines()
    }

    private fun requests(count: Int) = lines(count).map(::request)

    private fun request(line: String) = line.substringAfter('"').substringBefore('"')

    private fun files() = directory.listDirectoryEntries().map { it.name }.sorted()

    private fun kennung(line: String) = line.split(" ").takeLast(2).first()

    private fun sitzungId(client: TestClient): String {
        val status = client.get("/sitzung", accept = "*/*").body()
        return checkNotNull(Regex("\"id\":\"([0-9a-f-]{36})\"").find(status)).groupValues[1]
    }
}
