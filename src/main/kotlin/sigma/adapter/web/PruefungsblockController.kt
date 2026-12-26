package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.Pruefungsbloecke
import sigma.application.Rechte
import sigma.domain.PruefungsblockId

/** Shows a single Pruefungsblock. */
@RestController
class PruefungsblockController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val pruefungsbloecke: Pruefungsbloecke,
) {
    /** An invalid ID gets the same answer as an unknown one. */
    @GetMapping("/pruefungsblock/{id}", produces = [HTML])
    fun page(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): String {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblock =
            PruefungsblockId
                .of(id)
                ?.let { pruefungsbloecke.find(benutzer, it) }
                ?: throw notFound()
        val notice = request.session.takeNotice(pruefungsblock.id.url)
        // Whoever may edit the Katalog gets the links for changing and removing.
        val editsKatalog = Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)
        return templates
            .pruefungsblock(pages.page(request), pruefungsblock, notice?.text, editsKatalog)
            .render()
    }
}

/** The same answer for missing pages and missing permissions (architecture, section 8.5). */
fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND)
