package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.AngemeldeterBenutzer
import sigma.application.PruefungsblockAnsicht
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
        val liste = request.session.listUrl(benutzer, pruefungsblock.semester)
        val back = backToList(benutzer, liste)
        val actions = actions(benutzer, pruefungsblock, details.korrigierbar.isNotEmpty())
        return templates
            .pruefungsblock(pages.page(request), details, back, notice, actions)
            .render()
    }

    /**
     * The next step first, and what deletes or removes something last (requirements 4.2). There is
     * no next step after the Abschluss. Whoever [corrects] single Bewertungen can also add one.
     */
    private fun actions(
        benutzer: AngemeldeterBenutzer,
        pruefungsblock: PruefungsblockAnsicht,
        corrects: Boolean,
    ): List<ActionLink> {
        val id = pruefungsblock.id
        val pruefer = pruefungsblock.stammdaten.pruefer
        val editsKatalog = Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)
        val uploadsAndCloses = Rechte.darf(benutzer, Aktion.HOCHLADEN_UND_ABSCHLIESSEN, pruefer)
        val deletes = Rechte.darf(benutzer, Aktion.ALLE_BEWERTUNGEN_LOESCHEN, pruefer)
        val revokes = Rechte.darf(benutzer, Aktion.ABSCHLUSS_AUFHEBEN, pruefer)
        val isEmpty = pruefungsblock.zustand == ZustandPruefungsblock.OHNE_BEWERTUNGEN
        // For the Abschluss and for deleting there must be Bewertungen that are still open.
        val isOpen = pruefungsblock.zustand == ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN
        val isClosed = pruefungsblock.zustand == ZustandPruefungsblock.ABGESCHLOSSEN
        return buildList {
            if (uploadsAndCloses && isEmpty) {
                add(ActionLink("Bewertungen hochladen", id.uploadUrl, ActionKind.NEXT_STEP))
            }
            if (uploadsAndCloses && isOpen) {
                add(ActionLink("Prüfungsblock abschließen", id.closeUrl, ActionKind.NEXT_STEP))
                add(ActionLink("Bewertungen hochladen", id.uploadUrl))
            }
            if (corrects) add(ActionLink("Bewertung hinzufügen", id.addBewertungUrl))
            if (revokes && isClosed) add(ActionLink("Abschluss aufheben", id.revokeUrl))
            if (editsKatalog) add(ActionLink("Prüfungsblock ändern", id.changeUrl))
            if (deletes && isOpen) {
                val url = id.deleteBewertungenUrl
                add(ActionLink("Alle Bewertungen löschen", url, ActionKind.DELETING))
            }
            if (editsKatalog) {
                add(ActionLink("Prüfungsblock entfernen", id.removeUrl, ActionKind.DELETING))
            }
        }
    }
}

/** The same answer for missing pages and missing permissions (architecture, section 8.5). */
fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND)
