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
import sigma.adapter.web.templates.Templates
import sigma.application.AccessResult
import sigma.application.DenialReason
import sigma.application.LoginResult
import sigma.application.Zugang
import java.time.Clock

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
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        if (request.benutzer != null) return redirect("/")
        return loginPage(request, Meldung.of(meldung)?.text)
    }

    @PostMapping("/login", produces = [HTML])
    fun login(
        @RequestParam(defaultValue = "") kennung: String,
        @RequestParam(defaultValue = "") passwort: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val message =
            when (val result = zugang.login(kennung, passwort)) {
                is AccessResult.Granted -> return start(result, request)
                is AccessResult.Denied -> {
                    // The password was right, so this is really a Kennung.
                    log.warn("Login of {} rejected: {}", result.kennung.value, result.reason)
                    message(result.reason)
                }
                LoginResult.Failed -> "Kennung oder Passwort falsch."
                LoginResult.Unavailable ->
                    "Anmeldung zurzeit nicht möglich. Bitte versuchen Sie es später noch einmal."
            }
        return loginPage(request, message, kennung)
    }

    @PostMapping("/logout")
    fun logout(request: HttpServletRequest): ResponseEntity<String> {
        request.getSession(false)?.invalidate()
        return redirect(Meldung.ABGEMELDET.url)
    }

    private fun start(
        result: AccessResult.Granted,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = result.benutzer
        val requestedPage = request.getSession(false)?.requestedPage
        val sitzung = Sitzung(benutzer.kennung, benutzer.matrikelnummer, clock.instant())
        startSitzung(request, sitzung)
        return redirect(requestedPage ?: "/")
    }

    private fun message(reason: DenialReason): String =
        when (reason) {
            DenialReason.UNKNOWN ->
                "Kein Zugang: Ihre Kennung ist in sigma noch nicht bekannt. Die Personendaten " +
                    "werden regelmäßig aktualisiert."
            DenialReason.NO_ROLLE ->
                "Kein Zugang: Ihrer Kennung ist in sigma keine Rolle zugeordnet."
            DenialReason.DIFFERENT_MATRIKELNUMMER ->
                "Kein Zugang: Die Matrikelnummer Ihres Hochschulkontos stimmt nicht mit der in " +
                    "sigma überein."
        }

    private fun loginPage(
        request: HttpServletRequest,
        message: String?,
        kennung: String = "",
    ) = ResponseEntity.ok(templates.login(pages.page(request), message, kennung).render())

    private fun redirect(url: String): ResponseEntity<String> =
        ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, url).build()
}
