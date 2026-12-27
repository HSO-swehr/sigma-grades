package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.Rechte
import sigma.application.Umfang

@RestController
class StartseiteController(
    private val templates: Templates,
    private val pages: PageFactory,
) {
    @GetMapping("/", produces = [HTML])
    fun startseite(request: HttpServletRequest): String {
        val benutzer = checkNotNull(request.benutzer)
        // The name of the link to the list, if the Benutzer has one.
        val liste =
            when (Rechte.umfang(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN)) {
                Umfang.NEIN -> null
                Umfang.EIGENE -> listTitle(onlyOwn = true)
                Umfang.JA -> listTitle(onlyOwn = false)
            }
        val editsKatalog = Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)
        val hasNoten = Rechte.darf(benutzer, Aktion.EIGENE_BEWERTUNGEN_SEHEN)
        return templates.startseite(pages.page(request), liste, editsKatalog, hasNoten).render()
    }
}
