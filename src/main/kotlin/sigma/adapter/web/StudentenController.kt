package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.Aktion
import sigma.application.Rechte
import sigma.application.Studenten
import sigma.domain.Benutzerkennung

/**
 * The search for students and the Uebersicht pro Person. Only the Pruefungsamt gets them, everybody
 * else the answer of an unknown address (architecture, section 8.5). The search is sent by POST and
 * remembered in the session, because no address may contain it.
 */
@RestController
class StudentenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val studenten: Studenten,
) {
    /** Shows the remembered search with its current result. Nothing of the address is read. */
    @GetMapping(STUDENTEN, produces = [HTML])
    fun page(request: HttpServletRequest): String {
        val benutzer = checkNotNull(request.benutzer)
        val suche =
            studenten.search(benutzer, request.session.studentenSearch()) ?: throw notFound()
        return templates.studenten(pages.page(request), suche).render()
    }

    /** Without the permission, nothing is remembered. */
    @PostMapping(STUDENTEN, produces = [HTML])
    fun search(
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        if (!Rechte.darf(benutzer, Aktion.STUDENTEN_SUCHEN)) throw notFound()
        request.session.setStudentenSearch(StudentenSearchForm(parameters).search)
        return ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .header(HttpHeaders.LOCATION, STUDENTEN)
            .build()
    }

    @GetMapping("$STUDENTEN/{kennung}", produces = [HTML])
    fun uebersicht(
        @PathVariable kennung: String,
        request: HttpServletRequest,
    ): String {
        val uebersicht =
            Benutzerkennung
                .of(kennung)
                ?.let { studenten.find(checkNotNull(request.benutzer), it) }
                ?: throw notFound()
        return templates.studentUebersicht(pages.page(request), uebersicht).render()
    }
}
