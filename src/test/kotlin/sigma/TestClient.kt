package sigma

import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers

/**
 * A browser without JavaScript that keeps the cookie of the session but follows no redirects.
 * Unlike a browser, it only sends the [headers] that a test names, for example `Origin`.
 */
class TestClient(
    private val url: String,
    private val headers: Map<String, String> = emptyMap(),
) {
    /** `NAME=value` */
    var cookie: String? = null

    fun get(
        path: String,
        accept: String = "text/html",
    ): HttpResponse<String> = send(request(path).header("Accept", accept).GET())

    /** Sends the form without a CSRF token unless [fields] contains it. */
    fun post(
        path: String,
        vararg fields: Pair<String, String>,
    ): HttpResponse<String> {
        val body = fields.joinToString("&") { (name, value) -> "$name=${encode(value)}" }
        return send(
            request(path)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(BodyPublishers.ofString(body)),
        )
    }

    /** The login form has no CSRF token. [target] is its hidden field `ziel`. */
    fun login(
        kennung: String,
        password: String = TEST_PASSWORD,
        target: String? = null,
    ): HttpResponse<String> {
        val fields = listOfNotNull("kennung" to kennung, "passwort" to password)
        return post(
            "/login",
            *(fields + listOfNotNull(target?.let { "ziel" to it })).toTypedArray(),
        )
    }

    /** The token of the page as a form field. */
    fun csrf(path: String): Pair<String, String> {
        val html = get(path).body()
        val match = checkNotNull(Regex("name=\"_csrf\" value=\"([^\"]+)\"").find(html)) { html }
        return "_csrf" to match.groupValues[1]
    }

    private fun request(path: String) =
        HttpRequest.newBuilder(URI(url + path)).apply {
            cookie?.let { header("Cookie", it) }
            headers.forEach { (name, value) -> header(name, value) }
        }

    private fun send(request: HttpRequest.Builder): HttpResponse<String> =
        client.send(request.build(), BodyHandlers.ofString()).also { response ->
            response.headers().firstValue("Set-Cookie").ifPresent {
                cookie = it.substringBefore(";")
            }
        }

    private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8)

    private companion object {
        val client: HttpClient = HttpClient.newHttpClient()
    }
}

val HttpResponse<*>.location: String? get() = headers().firstValue("Location").orElse(null)
