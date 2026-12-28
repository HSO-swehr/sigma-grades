package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Abschluss
import sigma.application.BegruendungError
import sigma.application.BewertungenSummary
import sigma.application.RevocationResult
import sigma.domain.PruefungsblockId

private const val AUFHEBEN = "/pruefungsblock/{id}/abschluss-aufheben"

/**
 * The page that revokes the Abschluss of a Pruefungsblock (user story U16). It sends the version
 * that it has shown, so that nobody revokes a later Abschluss that he has not seen (ADR 7).
 *
 * A missing permission, an invalid ID and a missing or removed Pruefungsblock get the answer of an
 * unknown address (architecture, section 8.5).
 */
@RestController
class AbschlussAufhebenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val abschluss: Abschluss,
) {
    @GetMapping(AUFHEBEN, produces = [HTML])
    fun form(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = show(id, request)

    @PostMapping(AUFHEBEN, produces = [HTML])
    fun revoke(
        @PathVariable id: String,
        @RequestParam(required = false) version: String?,
        @RequestParam(defaultValue = "") begruendung: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblockId = PruefungsblockId.of(id) ?: throw notFound()
        val result =
            abschluss.revoke(benutzer, pruefungsblockId, parseEventNummer(version), begruendung)
        return when (result) {
            RevocationResult.Revoked -> {
                val url = pruefungsblockId.url
                request.session.setNotice(url, Notice.ABSCHLUSS_REVOKED)
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, url)
                    .build()
            }
            // The page says why.
            RevocationResult.NotRevocable -> show(id, request)
            is RevocationResult.InvalidBegruendung ->
                render(request, result.checked, begruendung, error = result.error)
            RevocationResult.Outdated -> show(id, request, begruendung, outdated = true)
            RevocationResult.NotFound -> throw notFound()
        }
    }

    /**
     * Shows the current state and keeps the entered [begruendung]. [outdated] says that the button
     * was pressed for an older state.
     */
    private fun show(
        id: String,
        request: HttpServletRequest,
        begruendung: String = "",
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val summary =
            PruefungsblockId
                .of(id)
                ?.let { abschluss.findToRevoke(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        return render(request, summary, begruendung, outdated = outdated)
    }

    private fun render(
        request: HttpServletRequest,
        summary: BewertungenSummary,
        begruendung: String,
        error: BegruendungError? = null,
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val errors = listOfNotNull(error?.let(::BegruendungFieldError))
        return ResponseEntity.ok(
            templates
                .abschlussAufheben(pages.page(request), summary, begruendung, errors, outdated)
                .render(),
        )
    }
}
