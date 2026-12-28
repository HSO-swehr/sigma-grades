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
import sigma.application.AbschlussResult
import sigma.domain.PruefungsblockId

private const val ABSCHLIESSEN = "/pruefungsblock/{id}/abschliessen"

/**
 * The page that closes a Pruefungsblock (user story U10). It shows all Bewertungen and sends the
 * version that it has shown, so that nobody closes a state that he has not seen (ADR 7).
 *
 * A missing permission, an invalid ID and a missing or removed Pruefungsblock get the answer of an
 * unknown address (architecture, section 8.5).
 */
@RestController
class PruefungsblockAbschliessenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val abschluss: Abschluss,
) {
    @GetMapping(ABSCHLIESSEN, produces = [HTML])
    fun confirm(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = show(id, request)

    @PostMapping(ABSCHLIESSEN, produces = [HTML])
    fun close(
        @PathVariable id: String,
        @RequestParam(required = false) version: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblockId = PruefungsblockId.of(id) ?: throw notFound()
        return when (abschluss.close(benutzer, pruefungsblockId, parseEventNummer(version))) {
            AbschlussResult.Closed -> {
                val url = pruefungsblockId.url
                request.session.setNotice(url, Notice.CLOSED)
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, url)
                    .build()
            }
            // The page says why.
            AbschlussResult.NotClosable -> show(id, request)
            AbschlussResult.Outdated -> show(id, request, outdated = true)
            AbschlussResult.NotFound -> throw notFound()
        }
    }

    /** Shows the current state. [outdated] says that the button was pressed for an older one. */
    private fun show(
        id: String,
        request: HttpServletRequest,
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val details =
            PruefungsblockId
                .of(id)
                ?.let { abschluss.find(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        return ResponseEntity.ok(
            templates
                .pruefungsblockAbschliessen(pages.page(request), details, outdated)
                .render(),
        )
    }
}
