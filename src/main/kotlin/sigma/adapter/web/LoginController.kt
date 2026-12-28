package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import sigma.adapter.web.templates.Templates
import sigma.application.AccessResult
import sigma.application.DenialReason
import sigma.application.LoginResult
import sigma.application.Zugang
import java.time.Clock

/**
 * The same text for an unknown Kennung and for a wrong password, so that nobody learns which
 * Benutzer exist.
 */
private const val LOGIN_FAILED = "Kennung unbekannt oder Passwort falsch."

@RestController
class LoginController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val zugang: Zugang,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @GetMapping("/login", produces = [HTML])
    fun page(
        @RequestParam meldung: String?,
        @RequestParam(ZIEL) target: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        if (request.benutzer != null) return redirect("/")
        return loginPage(request, Meldung.of(meldung)?.message, target)
    }

    @PostMapping("/login", produces = [HTML])
    fun login(
        @RequestParam(defaultValue = "") kennung: String,
        @RequestParam(defaultValue = "") passwort: String,
        @RequestParam(ZIEL) target: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        // Before anything is done with the input.
        if (!isFromOwnPage(request)) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        val message =
            when (val result = zugang.login(kennung, passwort)) {
                is AccessResult.Granted -> return start(result, target, request)
                is AccessResult.Denied -> {
                    // The password was right, so this is really a Kennung.
                    log.warn("Login of {} rejected: {}", result.kennung.value, result.reason)
                    message(result.reason)
                }
                LoginResult.Failed -> LOGIN_FAILED
                LoginResult.Unavailable ->
                    "Anmeldung zurzeit nicht möglich. Bitte versuchen Sie es später noch einmal."
            }
        return loginPage(request, Message(message, MessageKind.ERROR), target, kennung)
    }

    @PostMapping("/logout")
    fun logout(request: HttpServletRequest): ResponseEntity<String> {
        request.getSession(false)?.invalidate()
        return redirect(loginUrl(Meldung.ABGEMELDET))
    }

    private fun isFromOwnPage(request: HttpServletRequest) =
        isFromOwnPage(
            request.getHeader("Sec-Fetch-Site"),
            request.getHeader(HttpHeaders.ORIGIN),
            request.getHeader(HttpHeaders.HOST),
        )

    private fun start(
        result: AccessResult.Granted,
        target: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = result.benutzer
        val sitzung = Sitzung(benutzer.kennung, benutzer.matrikelnummer, clock.instant())
        startSitzung(request, sitzung)
        return redirect(validTarget(target) ?: "/")
    }

    private fun message(reason: DenialReason): String =
        when (reason) {
            DenialReason.UNKNOWN -> LOGIN_FAILED
            DenialReason.NO_ROLLE ->
                "Kein Zugang: Ihrer Kennung ist in sigma keine Rolle zugeordnet."
            DenialReason.DIFFERENT_MATRIKELNUMMER ->
                "Kein Zugang: Die Matrikelnummer Ihres Hochschulkontos stimmt nicht mit der in " +
                    "sigma überein."
        }

    /** The page must not contain a CSRF token: rendering one would create a session. */
    private fun loginPage(
        request: HttpServletRequest,
        message: Message?,
        target: String?,
        kennung: String = "",
    ): ResponseEntity<String> {
        val page = pages.page(request)
        return ResponseEntity.ok(
            templates.login(page, message, validTarget(target), kennung).render(),
        )
    }

    private fun redirect(url: String): ResponseEntity<String> =
        ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, url).build()
}
