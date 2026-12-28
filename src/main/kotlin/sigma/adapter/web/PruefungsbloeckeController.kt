package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.PruefungsblockSelection
import sigma.application.Pruefungsbloecke
import sigma.application.Rechte
import sigma.domain.Semester

/**
 * The list of the Pruefungsbloecke. Its address contains nothing but a Semester. What the
 * Pruefungsamt selects beyond that is sent by POST and remembered in the session.
 */
@RestController
class PruefungsbloeckeController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val pruefungsbloecke: Pruefungsbloecke,
) {
    /**
     * Shows the Semester of the address without filters, or without one the remembered selection.
     * A value that is no Semester selects the current one and is never shown.
     */
    @GetMapping(LISTE, produces = [HTML])
    fun page(
        @RequestParam(required = false) semester: String?,
        request: HttpServletRequest,
    ): String {
        val benutzer = checkNotNull(request.benutzer)
        val selection =
            if (semester == null) {
                request.session.selection(benutzer) ?: PruefungsblockSelection()
            } else {
                PruefungsblockSelection(Semester.of(semester))
            }
        val liste = pruefungsbloecke.list(benutzer, selection) ?: throw notFound()
        // After a Pruefungsblock has been removed and after an import, the list says so once.
        val notice = request.session.takeNotice(LISTE)
        // An address with a Semester shows no search.
        val searched = request.session.takeStudiengaengeSearched() && semester == null
        val page = pages.page(request)
        return templates
            .pruefungsbloecke(page, liste, notice, actions(benutzer), searched)
            .render()
    }

    /** Whoever may not filter gets the answer of an unknown address, and nothing is remembered. */
    @PostMapping(LISTE, produces = [HTML])
    fun select(
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        if (!Rechte.mayFilter(checkNotNull(request.benutzer))) throw notFound()
        val form = PruefungsblockSelectionForm(parameters)
        request.session.setSelection(form.selection)
        request.session.setStudiengaengeSearched(form.searchesStudiengaenge)
        return ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .header(HttpHeaders.LOCATION, LISTE)
            .build()
    }

    private fun actions(benutzer: AngemeldeterBenutzer): List<ActionLink> =
        if (Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)) {
            listOf(
                ActionLink("Prüfungsblock anlegen", ANLEGEN, ActionKind.NEXT_STEP),
                ActionLink("Liste importieren", IMPORT),
            )
        } else {
            emptyList()
        }
}
