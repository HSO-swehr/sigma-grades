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
import sigma.domain.ZustandPruefungsblock

/** Shows a single Pruefungsblock with its Bewertungen. */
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
        val details =
            PruefungsblockId
                .of(id)
                ?.let { pruefungsbloecke.find(benutzer, it) }
                ?: throw notFound()
        val pruefungsblock = details.pruefungsblock
        val notice = request.session.takeNotice(pruefungsblock.id.url)
        // Whoever may edit the Katalog gets the links for changing and removing.
        val editsKatalog = Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)
        // The link to the upload is there for whoever may upload, until the Abschluss.
        val pruefer = pruefungsblock.stammdaten.pruefer
        val zustand = pruefungsblock.zustand
        val mayUploadAndClose = Rechte.darf(benutzer, Aktion.HOCHLADEN_UND_ABSCHLIESSEN, pruefer)
        val uploads = mayUploadAndClose && zustand != ZustandPruefungsblock.ABGESCHLOSSEN
        // The links for the Abschluss and for deleting need Bewertungen that are still open.
        val hasOpenBewertungen = zustand == ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN
        val closes = mayUploadAndClose && hasOpenBewertungen
        val deletes =
            Rechte.darf(benutzer, Aktion.ALLE_BEWERTUNGEN_LOESCHEN, pruefer) && hasOpenBewertungen
        val page = pages.page(request)
        return templates
            .pruefungsblock(page, details, notice, editsKatalog, uploads, closes, deletes)
            .render()
    }
}

/** The same answer for missing pages and missing permissions (architecture, section 8.5). */
fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND)
