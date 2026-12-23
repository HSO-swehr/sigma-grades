package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import sigma.adapter.web.templates.Templates
import sigma.application.Pruefungen
import sigma.domain.PruefungId
import sigma.domain.Pruefungsnummer
import sigma.domain.Semester

/** Shows a single Pruefung. */
@RestController
class PruefungController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val pruefungen: Pruefungen,
) {
    @GetMapping("/pruefung", produces = [HTML])
    fun page(
        @RequestParam(defaultValue = "") semester: String,
        @RequestParam(defaultValue = "") id: String,
        request: HttpServletRequest,
    ): String {
        val pruefung =
            pruefungId(semester, id)
                ?.let { pruefungen.find(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        val isNew = request.session.createdPruefung == pruefung.id.toString()
        if (isNew) request.session.createdPruefung = null
        return templates.pruefung(pages.page(request), pruefung, isNew).render()
    }
}

fun pruefungId(
    semester: String,
    nummer: String,
): PruefungId? {
    return PruefungId(
        Semester.of(semester) ?: return null,
        Pruefungsnummer.of(nummer) ?: return null,
    )
}

/** The same answer for missing pages and missing permissions (architecture, section 8.5). */
fun notFound() = ResponseStatusException(HttpStatus.NOT_FOUND)

private const val CREATED_PRUEFUNG = "sigma.createdPruefung"

/** The Pruefung whose page confirms once that it has been created. */
var HttpSession.createdPruefung: String?
    get() = getAttribute(CREATED_PRUEFUNG) as String?
    set(value) = setAttribute(CREATED_PRUEFUNG, value)
