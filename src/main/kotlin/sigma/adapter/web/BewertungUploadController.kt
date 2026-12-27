package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartRequest
import org.springframework.web.util.WebUtils
import sigma.adapter.web.templates.Templates
import sigma.application.BewertungUpload
import sigma.application.UploadCheck
import sigma.domain.PruefungsblockId

private const val HOCHLADEN = "/pruefungsblock/{id}/hochladen"

/**
 * The page that uploads the Bewertungen of a Pruefungsblock (user story U8). It checks the file
 * and saves nothing, preview and saving follow with user story U9. Nothing of the file is part of
 * an address or of the log, and neither its name nor the type that the browser claims is used.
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
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val target = PruefungsblockId.of(id)?.let { upload.find(benutzer, it) } ?: throw notFound()
        return show(request, BewertungUploadView(target))
    }

    /** The answer is the page again, with what the check has found. The status is 200. */
    @PostMapping(HOCHLADEN, produces = [HTML])
    fun check(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblock = PruefungsblockId.of(id) ?: throw notFound()
        // Before anything of the request is looked at.
        val target = upload.find(benutzer, pruefungsblock) ?: throw notFound()
        if (target.abgeschlossen) return show(request, BewertungUploadView(target))
        val file =
            WebUtils
                .getNativeRequest(request, MultipartRequest::class.java)
                ?.getFile("datei")
                // A form without a chosen file sends an empty one.
                ?.takeUnless { it.isEmpty }
                ?: return show(request, BewertungUploadView(target, error = NO_UPLOAD_FILE))
        val view =
            when (val result = upload.check(benutzer, pruefungsblock, file.bytes)) {
                UploadCheck.NotFound -> throw notFound()
                is UploadCheck.Abgeschlossen -> BewertungUploadView(result.target)
                is UploadCheck.Unreadable ->
                    BewertungUploadView(result.target, error = result.error.view)
                is UploadCheck.Rejected ->
                    BewertungUploadView(result.target, rejected = RejectedUploadView(result))
                is UploadCheck.Accepted ->
                    BewertungUploadView(result.target, accepted = acceptedText(result.rows.size))
            }
        return show(request, view)
    }

    private fun show(
        request: HttpServletRequest,
        view: BewertungUploadView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungUpload(pages.page(request), view).render())
}
