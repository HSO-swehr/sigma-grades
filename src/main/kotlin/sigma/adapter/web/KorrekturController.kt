package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.KorrekturAnsicht
import sigma.application.KorrekturResult
import sigma.application.Korrekturen
import sigma.domain.EventNr
import sigma.domain.PruefungsblockId

private const val AENDERN = "/pruefungsblock/{id}/bewertung/{nr}/aendern"
private const val LOESCHEN = "/pruefungsblock/{id}/bewertung/{nr}/loeschen"

/**
 * The pages that change and delete a single Bewertung after the Abschluss (user story U15). The
 * address names the Bewertung by the number of its last event, because a Matrikelnummer must not
 * be part of it (architecture, section 8.7). This number is also the state that the page has shown
 * (ADR 7).
 *
 * A missing permission, an invalid ID or number and a missing or removed Pruefungsblock get the
 * answer of an unknown address (architecture, section 8.5).
 */
@RestController
class KorrekturController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val korrekturen: Korrekturen,
) {
    @GetMapping(AENDERN, produces = [HTML])
    fun changeForm(
        @PathVariable id: String,
        @PathVariable nr: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showChange(request, KorrekturView(find(id, nr, request)))

    @PostMapping(AENDERN, produces = [HTML])
    fun change(
        @PathVariable id: String,
        @PathVariable nr: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblockId = pruefungsblockId(id)
        val form = KorrekturForm(parameters)
        val result =
            korrekturen.change(
                checkNotNull(request.benutzer),
                pruefungsblockId,
                form.storedMatrikelnummer,
                eventNr(nr),
                form.chosenBewertung,
                form.begruendung,
            )
        return when (result) {
            is KorrekturResult.Saved ->
                redirect(request, pruefungsblockId, Notice.BEWERTUNG_CHANGED)
            is KorrekturResult.NotSaved ->
                showChange(request, KorrekturView(result.current, form, result))
            KorrekturResult.NotFound -> throw notFound()
        }
    }

    @GetMapping(LOESCHEN, produces = [HTML])
    fun confirmDeletion(
        @PathVariable id: String,
        @PathVariable nr: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showDeletion(request, KorrekturView(find(id, nr, request)))

    @PostMapping(LOESCHEN, produces = [HTML])
    fun delete(
        @PathVariable id: String,
        @PathVariable nr: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblockId = pruefungsblockId(id)
        val form = KorrekturForm(parameters)
        val result =
            korrekturen.delete(
                checkNotNull(request.benutzer),
                pruefungsblockId,
                form.storedMatrikelnummer,
                eventNr(nr),
                form.endsAbschluss,
                form.begruendung,
            )
        return when (result) {
            is KorrekturResult.Saved -> {
                val notice =
                    if (result.abschlussAufgehoben) {
                        Notice.LAST_BEWERTUNG_DELETED
                    } else {
                        Notice.BEWERTUNG_DELETED
                    }
                redirect(request, pruefungsblockId, notice)
            }
            is KorrekturResult.NotSaved ->
                showDeletion(request, KorrekturView(result.current, form, result))
            KorrekturResult.NotFound -> throw notFound()
        }
    }

    private fun find(
        id: String,
        nr: String,
        request: HttpServletRequest,
    ): KorrekturAnsicht {
        val benutzer = checkNotNull(request.benutzer)
        return korrekturen.find(benutzer, pruefungsblockId(id), eventNr(nr)) ?: throw notFound()
    }

    private fun pruefungsblockId(text: String): PruefungsblockId =
        PruefungsblockId.of(text) ?: throw notFound()

    private fun eventNr(text: String): EventNr = parseEventNr(text) ?: throw notFound()

    private fun showChange(
        request: HttpServletRequest,
        view: KorrekturView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungAendern(pages.page(request), view).render())

    private fun showDeletion(
        request: HttpServletRequest,
        view: KorrekturView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungLoeschen(pages.page(request), view).render())

    /** The page of the Pruefungsblock says once what has happened. */
    private fun redirect(
        request: HttpServletRequest,
        id: PruefungsblockId,
        notice: Notice,
    ): ResponseEntity<String> {
        request.session.setNotice(id.url, notice)
        return ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .header(HttpHeaders.LOCATION, id.url)
            .build()
    }
}
