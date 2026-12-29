package sigma.adapter.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern
import org.springframework.web.filter.OncePerRequestFilter
import sigma.application.AccessResult
import sigma.application.AngemeldeterBenutzer
import sigma.application.Zugang
import java.time.Clock

private const val BENUTZER = "sigma.benutzer"

/** `null` only on pages that are visible without login. */
val HttpServletRequest.benutzer: AngemeldeterBenutzer?
    get() = getAttribute(BENUTZER) as AngemeldeterBenutzer?

/**
 * Lets only logged-in Benutzer pass, except for the login page. Reads the Benutzer again for every
 * request, so that a lost Rolle takes effect immediately (ADR 10). Never creates a session.
 */
class SitzungFilter(
    private val zugang: Zugang,
    private val clock: Clock,
) : OncePerRequestFilter() {
    private val assets = pathPattern(HttpMethod.GET, "/assets/**")

    /**
     * The page of the login and its form, nothing else: Spring checks the CSRF token of every
     * other writing request, and that check creates a session.
     */
    private val login =
        listOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.POST).map { pathPattern(it, "/login") }
    private val status = pathPattern(HttpMethod.GET, "/sitzung")

    override fun shouldNotFilter(request: HttpServletRequest) = assets.matches(request)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val ended = checkSitzung(request)
        if (request.benutzer != null || login.any { it.matches(request) }) {
            chain.doFilter(request, response)
        } else {
            response.sendRedirect(loginUrl(ended, requestedPage(request)))
        }
    }

    /** Sets the Benutzer of the request, or returns why the Sitzung has ended, if there was one. */
    private fun checkSitzung(request: HttpServletRequest): Meldung? {
        val session = request.getSession(false) ?: return null
        val sitzung = unlessInvalid { session.sitzung } ?: return null
        val now = clock.instant()
        val ended = sitzung.ended(now) ?: checkBenutzer(request, sitzung)
        if (ended != null) {
            unlessInvalid { session.invalidate() }
            return ended
        }
        // The script asks for the status on its own, so that is not an activity.
        val valid =
            status.matches(request) ||
                unlessInvalid { session.sitzung = sitzung.active(now) } != null
        if (valid) request.recordAccess(sitzung) else request.removeAttribute(BENUTZER)
        return null
    }

    /** Returns `null` if another request has ended the session in the meantime. */
    private fun <T> unlessInvalid(access: () -> T): T? =
        try {
            access()
        } catch (_: IllegalStateException) {
            null
        }

    private fun checkBenutzer(
        request: HttpServletRequest,
        sitzung: Sitzung,
    ): Meldung? =
        when (val result = zugang.check(sitzung.kennung, sitzung.matrikelnummer)) {
            is AccessResult.Granted -> {
                request.setAttribute(BENUTZER, result.benutzer)
                null
            }
            is AccessResult.Denied -> Meldung.of(result.reason)
        }

    /**
     * Path and query of the page that opens after the login. Only pages, not the requests that the
     * browser or a script sends on its own.
     */
    private fun requestedPage(request: HttpServletRequest): String? {
        val accept = request.getHeader(HttpHeaders.ACCEPT).orEmpty()
        if (request.method != HttpMethod.GET.name() || MediaType.TEXT_HTML_VALUE !in accept) {
            return null
        }
        return request.requestURI + request.queryString?.let { "?$it" }.orEmpty()
    }
}
