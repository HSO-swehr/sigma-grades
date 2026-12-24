package sigma.adapter.web

import java.net.URLEncoder

/** The parameter of the login page with the page that opens after the login. */
const val ZIEL = "ziel"

private const val MAX_LENGTH = 500

/** What the path and the query of a URL may contain. This excludes `\`, spaces and line breaks. */
private val PATH_AND_QUERY = Regex("[A-Za-z0-9\\-._~!$&'()*+,;=:@%/?]*")

private val OWN_FETCH_SITES = setOf("same-origin", "none")
private val ORIGIN = Regex("https?://([^/]+)")

/**
 * Returns the [target] if the login may lead to it, otherwise `null`. Anybody can put a value into
 * the address of the login page, so it must be a path of sigma: browsers read `//host` and
 * `/\host` as another server. The length is limited because the value travels in addresses.
 */
fun validTarget(target: String?): String? =
    target?.takeIf {
        it.length <= MAX_LENGTH &&
            it.startsWith("/") &&
            it.getOrNull(1) != '/' &&
            it.getOrNull(1) != '\\' &&
            PATH_AND_QUERY.matches(it)
    }

/** The address of the login page. The Startseite is the target anyway and is left out. */
fun loginUrl(
    meldung: Meldung? = null,
    target: String? = null,
): String {
    val parameters =
        listOfNotNull(
            meldung?.let { "meldung=${it.name.lowercase()}" },
            validTarget(target)
                ?.takeIf { it != "/" }
                ?.let { "$ZIEL=${URLEncoder.encode(it, Charsets.UTF_8)}" },
        )
    return if (parameters.isEmpty()) "/login" else "/login?" + parameters.joinToString("&")
}

/**
 * Whether a page of sigma itself has sent the form, judged by the headers `Sec-Fetch-Site`,
 * `Origin` and `Host`. This protects the login form, which has no CSRF token: a token would need a
 * session before anybody has logged in. Browsers send at least one of the two headers with a form
 * and no page can change them. A request without them comes from a tool and passes.
 */
fun isFromOwnPage(
    secFetchSite: String?,
    origin: String?,
    host: String?,
): Boolean {
    if (secFetchSite != null && secFetchSite !in OWN_FETCH_SITES) return false
    if (origin == null) return true
    val authority = ORIGIN.matchEntire(origin)?.groupValues?.get(1)
    return authority != null && authority.equals(host, ignoreCase = true)
}
