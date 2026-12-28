package sigma

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.util.UUID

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

    /**
     * Sends the form as `multipart/form-data`, like a form with a file. A [ByteArray] or a
     * [FormFile] is a file, every other value a field.
     */
    fun postMultipart(
        path: String,
        vararg parts: Pair<String, Any>,
    ): HttpResponse<String> {
        val boundary = "sigma-test-${UUID.randomUUID()}"
        val body = ByteArrayOutputStream()
        parts.forEach { (name, value) ->
            val file = if (value is ByteArray) FormFile(value) else value as? FormFile
            val header =
                if (file == null) {
                    "Content-Disposition: form-data; name=\"$name\"\r\n\r\n"
                } else {
                    "Content-Disposition: form-data; name=\"$name\"; " +
                        "filename=\"${file.name}\"\r\nContent-Type: ${file.type}\r\n\r\n"
                }
            body.write("--$boundary\r\n$header".toByteArray())
            body.write(file?.content ?: "$value".toByteArray())
            body.write("\r\n".toByteArray())
        }
        body.write("--$boundary--\r\n".toByteArray())
        return send(
            request(path)
                .header("Content-Type", "multipart/form-data; boundary=$boundary")
                .POST(BodyPublishers.ofByteArray(body.toByteArray())),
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

    /** The first page of the Rolle, to which `/` leads. */
    fun firstPage(): HttpResponse<String> = get(checkNotNull(get("/").location))

    /** The token of the page as a form field. */
    fun csrf(path: String): Pair<String, String> {
        val html = (if (path == "/") firstPage() else get(path)).body()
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

/** A file of a form, with the name and the type that a browser claims for it. */
class FormFile(
    val content: ByteArray,
    val name: String = "liste.xlsx",
    val type: String = "application/octet-stream",
)

val HttpResponse<*>.location: String? get() = headers().firstValue("Location").orElse(null)
