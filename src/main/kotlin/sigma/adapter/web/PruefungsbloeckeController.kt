package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.PruefungsblockSelection
import sigma.application.Pruefungsbloecke
import sigma.application.Rechte
import sigma.domain.Semester

/** The list of the Pruefungsbloecke of a Semester. Its address contains nothing but the Semester. */
@RestController
class PruefungsbloeckeController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val pruefungsbloecke: Pruefungsbloecke,
) {
    /** A value that is no Semester counts like a missing one and is never shown. */
    @GetMapping(LISTE, produces = [HTML])
    fun page(
        @RequestParam(required = false) semester: String?,
        request: HttpServletRequest,
    ): String {
        val benutzer = checkNotNull(request.benutzer)
        val selection = PruefungsblockSelection(semester?.let(Semester::of))
        val liste = pruefungsbloecke.list(benutzer, selection) ?: throw notFound()
        // After a Pruefungsblock has been removed and after an import, the list says so once.
        val notice = request.session.takeNotice(LISTE)
        val page = pages.page(request)
        return templates.pruefungsbloecke(page, liste, notice, actions(benutzer)).render()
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
