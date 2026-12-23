package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.Rechte

@RestController
class StartseiteController(
    private val templates: Templates,
    private val pages: PageFactory,
) {
    @GetMapping("/", produces = [HTML])
    fun startseite(request: HttpServletRequest): String {
        val benutzer = checkNotNull(request.benutzer)
        val editsKatalog = Rechte.darf(benutzer, Aktion.KATALOG_BEARBEITEN)
        return templates.startseite(pages.page(request), editsKatalog).render()
    }
}
