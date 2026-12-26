package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Pruefungsbloecke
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
        val liste =
            pruefungsbloecke.list(checkNotNull(request.benutzer), semester?.let(Semester::of))
                ?: throw notFound()
        // After a Pruefungsblock has been removed and after an import, the list says so once.
        val notice = request.session.takeNotice(LISTE)
        return templates.pruefungsbloecke(pages.page(request), liste, notice).render()
    }
}
