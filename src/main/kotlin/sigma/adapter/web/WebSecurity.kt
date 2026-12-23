package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.csrf.CsrfFilter

/** Only own scripts and resources, no inline scripts, and no other page may embed this one. */
private const val CONTENT_SECURITY_POLICY =
    "default-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; " +
        "frame-ancestors 'none'"

/**
 * Spring Security checks CSRF tokens and sets the security headers. It knows no users: who gets
 * access is decided by the [SitzungFilter] and the use cases.
 */
fun securityFilterChain(
    http: HttpSecurity,
    sitzungFilter: SitzungFilter,
): SecurityFilterChain =
    http
        // Before the check of the token: after the end of a Sitzung, a form leads to the login.
        .addFilterBefore(sitzungFilter, CsrfFilter::class.java)
        .exceptionHandling { it.accessDeniedHandler(::rejectInvalidToken) }
        .headers { headers ->
            headers.contentSecurityPolicy { it.policyDirectives(CONTENT_SECURITY_POLICY) }
            headers.frameOptions { it.deny() }
        }.logout { it.disable() }
        .requestCache { it.disable() }
        .build()

private fun rejectInvalidToken(
    request: HttpServletRequest,
    response: HttpServletResponse,
    @Suppress("UNUSED_PARAMETER") exception: AccessDeniedException,
) {
    if (request.requestURI == "/login") {
        response.sendRedirect(Meldung.VERALTET.url)
    } else {
        response.sendError(HttpServletResponse.SC_FORBIDDEN)
    }
}
