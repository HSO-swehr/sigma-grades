package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.AngemeldeterBenutzer
import sigma.application.BewertungUpload
import sigma.application.NotSavedReason
import sigma.application.UploadCheck
import sigma.application.UploadConfirmation
import sigma.application.UploadPreview
import sigma.application.UploadTarget
import sigma.domain.PruefungsblockId
import sigma.domain.UploadFileError

private const val HOCHLADEN = "/pruefungsblock/{id}/hochladen"

/**
 * The upload of the Bewertungen of a Pruefungsblock: a page for the file (user story U8), and the
 * preview that the Benutzer confirms (user story U9). Nothing of the file is part of an address or
 * of the log, and neither its name nor the type that the browser claims is used.
 *
 * A missing permission, an invalid ID and a missing or removed Pruefungsblock get the answer of an
 * unknown address (architecture, section 8.5). A request that is too large never arrives here: it
 * gets the error page for the status 413.
 */
@RestController
class BewertungUploadController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val upload: BewertungUpload,
) {
    @GetMapping(HOCHLADEN, produces = [HTML])
    fun page(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = show(request, BewertungUploadView(target(id, request)))

    /**
     * The button decides: check a file, or save the preview. Anything else saves nothing. The
     * status is 200, like for a form with errors, unless something was saved.
     */
    @PostMapping(HOCHLADEN, produces = [HTML])
    fun submit(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        // Before anything of the request is looked at.
        val target = target(id, request)
        return when (request.getParameter("aktion")) {
            "pruefen" -> check(request, benutzer, target)
            "speichern" -> confirm(request, benutzer, target)
            else -> show(request, BewertungUploadView(target))
        }
    }

    private fun target(
        id: String,
        request: HttpServletRequest,
    ): UploadTarget {
        val benutzer = checkNotNull(request.benutzer)
        return PruefungsblockId.of(id)?.let { upload.find(benutzer, it) } ?: throw notFound()
    }

    private fun check(
        request: HttpServletRequest,
        benutzer: AngemeldeterBenutzer,
        target: UploadTarget,
    ): ResponseEntity<String> {
        if (target.abgeschlossen) return show(request, BewertungUploadView(target))
        val file =
            request.uploadedFile
                ?: return show(request, BewertungUploadView(target, error = NO_UPLOAD_FILE))
        return when (val result = upload.check(benutzer, target.id, file)) {
            UploadCheck.NotFound -> throw notFound()
            is UploadCheck.Abgeschlossen -> show(request, BewertungUploadView(result.target))
            is UploadCheck.Unreadable ->
                show(request, BewertungUploadView(result.target, error = result.error.view))
            is UploadCheck.Rejected ->
                show(
                    request,
                    BewertungUploadView(result.target, rejected = RejectedUploadView(result)),
                )
            is UploadCheck.Accepted -> preview(request, result.preview)
        }
    }

    private fun confirm(
        request: HttpServletRequest,
        benutzer: AngemeldeterBenutzer,
        target: UploadTarget,
    ): ResponseEntity<String> {
        val shown =
            BewertungUploadForm.read(
                request.getParameter("vorschau"),
                namesConfirmed = request.getParameter(NAMEN_BESTAETIGT) != null,
                droppedConfirmed = request.getParameter(WEGFALL_BESTAETIGT) != null,
            )
        if (shown == null) return show(request, unreadable(target))
        return when (val result = upload.confirm(benutzer, target.id, shown)) {
            UploadConfirmation.NotFound -> throw notFound()
            is UploadConfirmation.Abgeschlossen ->
                show(
                    request,
                    BewertungUploadView(result.target, notSaved = ABGESCHLOSSEN_MEANWHILE),
                )
            is UploadConfirmation.Invalid -> show(request, unreadable(result.target))
            is UploadConfirmation.Rejected ->
                show(
                    request,
                    BewertungUploadView(
                        result.check.target,
                        rejected = RejectedUploadView(result.check),
                        notSaved = REJECTED_MEANWHILE,
                    ),
                )
            is UploadConfirmation.NotSaved -> preview(request, result.preview, result.reason)
            is UploadConfirmation.Saved -> {
                // The page of the Pruefungsblock says the numbers once and shows all Bewertungen.
                val url = target.id.url
                request.session.setNotice(url, result.numbers.savedText)
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, url)
                    .build()
            }
        }
    }

    /** After the Abschluss there is no form for another file, so the page says why. */
    private fun unreadable(target: UploadTarget): BewertungUploadView =
        if (target.abgeschlossen) {
            BewertungUploadView(target, notSaved = ABGESCHLOSSEN_MEANWHILE)
        } else {
            BewertungUploadView(target, error = INVALID_UPLOAD_PREVIEW)
        }

    private fun show(
        request: HttpServletRequest,
        view: BewertungUploadView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungUpload(pages.page(request), view).render())

    /**
     * Every preview that appears can be saved: one that does not fit into its form is an error of
     * the file. [reason] says why a confirmation has not saved anything.
     */
    private fun preview(
        request: HttpServletRequest,
        preview: UploadPreview,
        reason: NotSavedReason? = null,
    ): ResponseEntity<String> {
        val vorschau = BewertungUploadForm.write(preview)
        if (vorschau == null) {
            val error = UploadFileError.TooMuchText.view
            return show(request, BewertungUploadView(preview.target, error = error))
        }
        val view = UploadPreviewView(preview, reason)
        return ResponseEntity.ok(
            templates.bewertungUploadVorschau(pages.page(request), view, vorschau).render(),
        )
    }
}
