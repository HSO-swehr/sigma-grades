package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Noten

const val NOTEN = "/noten"

/**
 * Shows students their own Bewertungen. Whose they are depends only on the Benutzer of the
 * Sitzung, nothing else of the request is read (architecture, section 8.5).
 */
@RestController
class NotenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val noten: Noten,
) {
    @GetMapping(NOTEN, produces = [HTML])
    fun page(request: HttpServletRequest): String {
        val semesters = noten.find(checkNotNull(request.benutzer)) ?: throw notFound()
        return templates.noten(pages.page(request), semesters).render()
    }
}
