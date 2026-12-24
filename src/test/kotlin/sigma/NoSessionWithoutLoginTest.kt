package sigma

import org.apache.catalina.Context
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.boot.tomcat.TomcatWebServer
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers

/**
 * A session uses memory of the server for an hour. So only a successful login may create one,
 * otherwise anybody in the network could fill the memory without knowing a password
 * (architecture, section 8.4).
 */
class NoSessionWithoutLoginTest {
    private val server = startServer(TestDatabase().withBenutzer())
    private val http: HttpClient = HttpClient.newHttpClient()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun `no request without a login creates a session`() {
        // The paths really come from the server, so new pages are covered without a change here.
        // Each gets every method, also those it does not answer: the check of a CSRF token comes
        // before the search for a page, and it creates a session.
        val mapped = mappedPaths().flatMap { path -> METHODS.map { "$it $path" } }
        assertThat(mapped)
            .contains("GET /", "GET /login", "POST /login", "PUT /login", "PATCH /login")
            .contains("POST /logout", "GET /sitzung", "DELETE /error")
        val others =
            listOf(
                "GET /assets/sitzung.js",
                "POST /assets/sitzung.js",
                "GET /assets/unknown",
                "GET /unknown",
                "POST /unknown",
                "GET /login?meldung=inaktiv&ziel=%2Funknown",
                "GET /login?ziel=%2F%2Fexample.org",
                "PUT /login?ziel=%2Funknown",
                "DELETE /login/",
                "PATCH /unknown",
                "GET /" + "a".repeat(7000),
                "GET /?a=" + "a".repeat(7000),
            )

        for (request in mapped + others) {
            for (accept in listOf("text/html", "*/*", null)) {
                val response = send(request, accept)
                assertThat(response.headers().allValues("Set-Cookie"))
                    .describedAs("%s with Accept: %s", request.take(80), accept)
                    .isEmpty()
            }
        }
        val rejected =
            listOf(
                TestClient(server.url()).apply { login("amueller", "wrong") },
                TestClient(server.url()).apply { login("unknown") },
                TestClient(server.url()).apply { login("orollenlos") },
                TestClient(server.url(), mapOf("Origin" to "https://example.org"))
                    .apply { login("amueller") },
                // An ID that the server does not know.
                TestClient(server.url()).apply {
                    cookie = "JSESSIONID=0123456789ABCDEF0123456789ABCDEF"
                    get("/")
                    get("/login")
                },
            )
        assertThat(rejected.map { it.cookie }.dropLast(1)).containsOnlyNulls()

        assertThat(sessions()).isZero()
    }

    @Test
    fun `a login creates one session and the logout removes it`() {
        val client = TestClient(server.url())

        client.login("amueller")
        client.login("amueller")
        client.get("/")
        assertThat(sessions()).isEqualTo(1)

        client.post("/logout", client.csrf("/"))
        assertThat(sessions()).isZero()
    }

    private fun mappedPaths(): List<String> {
        val mapping =
            server.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping::class.java)
        return mapping.handlerMethods.keys
            .flatMap { it.patternValues }
            .map { it.replace(Regex("\\{[^}]*}"), SAMPLE_ID) }
            .distinct()
    }

    private fun send(
        request: String,
        accept: String?,
    ): HttpResponse<String> {
        val (method, path) = request.split(" ")
        val builder = HttpRequest.newBuilder(URI(server.url() + path))
        accept?.let { builder.header("Accept", it) }
        val hasBody = method !in WITHOUT_BODY
        val body = if (hasBody) BodyPublishers.ofString("a=1") else BodyPublishers.noBody()
        if (hasBody) builder.header("Content-Type", "application/x-www-form-urlencoded")
        return http.send(builder.method(method, body).build(), BodyHandlers.ofString())
    }

    private fun sessions(): Int {
        val webServer = (server as ServletWebServerApplicationContext).webServer as TomcatWebServer
        return webServer.tomcat.host.findChildren().sumOf {
            (it as Context).manager.activeSessions
        }
    }

    private companion object {
        val WITHOUT_BODY = listOf("GET", "HEAD", "OPTIONS", "TRACE")
        val METHODS = WITHOUT_BODY + listOf("POST", "PUT", "PATCH", "DELETE")

        /** Stands for the variable part of a path. */
        const val SAMPLE_ID = "0b0b0b0b-0b0b-4b0b-8b0b-0b0b0b0b0b0b"
    }
}
