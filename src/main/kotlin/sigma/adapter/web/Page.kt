package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.MediaType
import org.springframework.security.web.csrf.CsrfToken
import sigma.application.AngemeldeterBenutzer
import sigma.domain.BenutzerRolle

const val HTML = "${MediaType.TEXT_HTML_VALUE};charset=UTF-8"

/** What the layout of every page needs. */
class Page(
    val commit: String,
    val testsystem: Boolean,
    val benutzer: AngemeldeterBenutzer?,
    /** See [Sitzung.id]. */
    val sitzungId: String?,
    /** The address of the request, to highlight its entry in the [navigation]. */
    val path: String,
    private val token: CsrfToken?,
) {
    val navigation: List<NavigationEntry> = benutzer?.let(::navigation).orEmpty()

    /** Every form contains it. */
    val csrf: CsrfToken get() = checkNotNull(token) { "There is no CSRF token" }

    val rolle: String
        get() =
            when (benutzer?.rolle) {
                is BenutzerRolle.Student -> "Student*in"
                BenutzerRolle.Pruefer -> "Prüfer*in"
                BenutzerRolle.Pruefungsamt -> "Prüfungsamt"
                null -> ""
            }
}

class PageFactory(
    private val commit: String,
    private val testsystem: Boolean,
) {
    fun page(request: HttpServletRequest): Page {
        val token = request.getAttribute(CsrfToken::class.java.name) as CsrfToken?
        // Without a token, an error has occurred before the page could know the Benutzer.
        val benutzer = request.benutzer.takeIf { token != null }
        val sitzungId = request.getSession(false)?.sitzung?.id
        // For an error page this is always the same address and not the requested one.
        return Page(commit, testsystem, benutzer, sitzungId, request.requestURI, token)
    }
}
