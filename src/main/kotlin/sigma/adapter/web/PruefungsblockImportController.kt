package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartRequest
import org.springframework.web.util.WebUtils
import sigma.adapter.web.templates.Templates
import sigma.application.AngemeldeterBenutzer
import sigma.application.ImportCheck
import sigma.application.ImportConfirmation
import sigma.application.ImportPreview
import sigma.application.KatalogImport
import sigma.domain.ImportFileError

private const val NO_FILE = "Bitte wählen Sie eine Datei aus."
private const val INVALID_PREVIEW =
    "Die Vorschau ließ sich nicht lesen. Bitte laden Sie die Datei noch einmal hoch."

/**
 * The import of a list of Pruefungsbloecke (user story U20): a page for the upload, and the
 * preview that the Pruefungsamt confirms. Nothing of the file is part of an address or of the
 * log, and neither its name nor the type that the browser claims is used.
 *
 * A request that is too large never arrives here: it gets the error page for the status 413.
 */
@RestController
class PruefungsblockImportController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val katalogImport: KatalogImport,
) {
    @GetMapping(IMPORT, produces = [HTML])
    fun page(request: HttpServletRequest): ResponseEntity<String> {
        allowed(request)
        return upload(request)
    }

    /** The button decides: check a file, or confirm the preview. Anything else saves nothing. */
    @PostMapping(IMPORT, produces = [HTML])
    fun submit(request: HttpServletRequest): ResponseEntity<String> {
        // Before anything of the request is read.
        val benutzer = allowed(request)
        return when (request.getParameter("aktion")) {
            "pruefen" -> check(request, benutzer)
            "importieren" -> confirm(request, benutzer)
            else -> upload(request)
        }
    }

    /** Everybody else gets the answer of an unknown address (architecture, section 8.5). */
    private fun allowed(request: HttpServletRequest): AngemeldeterBenutzer =
        checkNotNull(request.benutzer).takeIf(katalogImport::allowed) ?: throw notFound()

    private fun check(
        request: HttpServletRequest,
        benutzer: AngemeldeterBenutzer,
    ): ResponseEntity<String> {
        val file =
            WebUtils
                .getNativeRequest(request, MultipartRequest::class.java)
                ?.getFile("datei")
                // A form without a chosen file sends an empty one.
                ?.takeUnless { it.isEmpty }
                ?: return upload(request, NO_FILE)
        return when (val result = katalogImport.check(benutzer, file.bytes)) {
            is ImportCheck.Checked -> preview(request, result.preview)
            is ImportCheck.Unreadable -> upload(request, result.error.text)
            ImportCheck.NotAllowed -> throw notFound()
        }
    }

    private fun confirm(
        request: HttpServletRequest,
        benutzer: AngemeldeterBenutzer,
    ): ResponseEntity<String> {
        val rows =
            PruefungsblockImportForm.read(request.getParameter("zeilen"))
                ?: return upload(request, INVALID_PREVIEW)
        return when (val result = katalogImport.confirm(benutzer, rows)) {
            is ImportConfirmation.Imported -> {
                // The list says the numbers once. Its address contains nothing of the file.
                request.session.setNotice(LISTE, result.numbers.importedText)
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, LISTE)
                    .build()
            }
            is ImportConfirmation.NotImported -> preview(request, result.preview, result.differs)
            ImportConfirmation.Invalid -> upload(request, INVALID_PREVIEW)
            ImportConfirmation.NotAllowed -> throw notFound()
        }
    }

    /** [error] says why nothing was checked or saved. The status is 200, like for a form. */
    private fun upload(
        request: HttpServletRequest,
        error: String? = null,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.pruefungsblockImport(pages.page(request), error).render())

    /**
     * Every preview that appears can be confirmed: one that does not fit into its form is an
     * error of the file. [differs] says that a confirmation has found another result.
     */
    private fun preview(
        request: HttpServletRequest,
        preview: ImportPreview,
        differs: Boolean = false,
    ): ResponseEntity<String> {
        val zeilen =
            PruefungsblockImportForm.write(preview)
                ?: return upload(request, ImportFileError.TooMuchText.text)
        val view = ImportPreviewView(preview)
        return ResponseEntity.ok(
            templates
                .pruefungsblockImportVorschau(
                    pages.page(request),
                    view,
                    zeilen,
                    differs,
                ).render(),
        )
    }
}
