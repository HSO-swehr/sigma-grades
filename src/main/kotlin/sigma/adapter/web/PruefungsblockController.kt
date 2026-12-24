package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import sigma.adapter.web.templates.Templates
import sigma.application.Pruefungsbloecke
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
        val pruefungsblock =
            PruefungsblockId
                .of(id)
                ?.let { pruefungsbloecke.find(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        val isNew = request.session.createdPruefungsblock == pruefungsblock.id.toString()
        if (isNew) request.session.createdPruefungsblock = null
        return templates.pruefungsblock(pages.page(request), pruefungsblock, isNew).render()
    }
}

/** The same answer for missing pages and missing permissions (architecture, section 8.5). */
fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND)

private const val CREATED_PRUEFUNGSBLOCK = "sigma.createdPruefungsblock"

/** The Pruefungsblock whose page confirms once that it has been created. */
var HttpSession.createdPruefungsblock: String?
    get() = getAttribute(CREATED_PRUEFUNGSBLOCK) as String?
    set(value) = setAttribute(CREATED_PRUEFUNGSBLOCK, value)
