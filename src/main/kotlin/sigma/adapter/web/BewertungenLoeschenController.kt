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
import sigma.application.Bewertungen
import sigma.application.BewertungenSummary
import sigma.application.DeletionResult
import sigma.domain.PruefungsblockId

private const val LOESCHEN = "/pruefungsblock/{id}/bewertungen-loeschen"

/**
 * The page that deletes all Bewertungen of a Pruefungsblock (user story U32). It sends the version
 * that it has shown, so that nobody deletes what somebody else has uploaded in the meantime
 * (ADR 7).
 *
 * A missing permission, an invalid ID and a missing or removed Pruefungsblock get the answer of an
 * unknown address (architecture, section 8.5).
 */
@RestController
class BewertungenLoeschenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val bewertungen: Bewertungen,
) {
    @GetMapping(LOESCHEN, produces = [HTML])
    fun confirm(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = show(id, request)

    @PostMapping(LOESCHEN, produces = [HTML])
    fun delete(
        @PathVariable id: String,
        @RequestParam(required = false) version: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblockId = PruefungsblockId.of(id) ?: throw notFound()
        val result = bewertungen.deleteAll(benutzer, pruefungsblockId, parseEventNummer(version))
        return when (result) {
            is DeletionResult.Deleted -> {
                val url = pruefungsblockId.url
                request.session.setNotice(url, result.deletedText)
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, url)
                    .build()
            }
            // The page says why.
            DeletionResult.NotDeletable -> show(id, request)
            DeletionResult.Outdated -> show(id, request, outdated = true)
            DeletionResult.NotFound -> throw notFound()
        }
    }

    /** Shows the current state. [outdated] says that nothing was deleted because it is newer. */
    private fun show(
        id: String,
        request: HttpServletRequest,
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val summary: BewertungenSummary =
            PruefungsblockId
                .of(id)
                ?.let { bewertungen.find(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        return ResponseEntity.ok(
            templates.bewertungenLoeschen(pages.page(request), summary, outdated).render(),
        )
    }
}

/** What the page of the Pruefungsblock says after the deletion. */
private val DeletionResult.Deleted.deletedText: String
    get() = "${bewertungenText(anzahl)} ${if (anzahl == 1) "wurde" else "wurden"} gelöscht."
