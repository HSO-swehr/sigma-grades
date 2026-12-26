package sigma.adapter.web

import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.webmvc.error.ErrorController
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates

/** Shows all errors. The pages contain no details, those are in the log. */
@RestController
class ErrorPageController(
    private val templates: Templates,
    private val pages: PageFactory,
) : ErrorController {
    @RequestMapping("/error", produces = [HTML])
    fun error(request: HttpServletRequest): ResponseEntity<String> {
        // Without a status, somebody has opened the URL directly.
        val status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as Int? ?: 404
        val (title, text) =
            when (status) {
                403 ->
                    "Formular veraltet" to
                        "Ihre Eingabe wurde nicht übernommen. Bitte öffnen Sie die Seite neu und " +
                        "versuchen Sie es noch einmal."
                404 -> "Seite nicht gefunden" to "Diese Seite gibt es nicht."
                // Only an upload can be too large. The limits are in application.yaml.
                413 ->
                    "Datei zu groß" to
                        "Die Datei ist größer als 5 MB. Sie wurde nicht geprüft, und es wurde " +
                        "nichts gespeichert."
                in 400..499 -> "Ungültige Anfrage" to "Die Anfrage konnte nicht verarbeitet werden."
                else ->
                    "Technischer Fehler" to
                        "Es ist ein Fehler aufgetreten. Bitte versuchen Sie es später noch einmal."
            }
        return ResponseEntity
            .status(status)
            .body(templates.fehler(pages.page(request), title, text).render())
    }
}
