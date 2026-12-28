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
import sigma.application.ChangeResult
import sigma.application.EditablePruefungsblock
import sigma.application.Katalog
import sigma.application.Pruefungsbloecke
import sigma.application.RemoveResult
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockId

/**
 * The form that changes a Pruefungsblock and the page that removes one. Both send the version that
 * they have shown, so that nobody overwrites or removes what somebody else has changed in the
 * meantime (ADR 7). A missing permission, an invalid ID and a missing or removed Pruefungsblock get
 * the answer of an unknown address (architecture, section 8.5).
 */
@RestController
class PruefungsblockAendernController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val katalog: Katalog,
    private val pruefungsbloecke: Pruefungsbloecke,
) {
    @GetMapping(AENDERN, produces = [HTML])
    fun form(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblock = find(id, request)
        val form = PruefungsblockForm.of(pruefungsblock.stammdaten)
        return showForm(request, pruefungsblock, form, pruefungsblock.version)
    }

    @PostMapping(AENDERN, produces = [HTML])
    fun change(
        @PathVariable id: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val form = PruefungsblockForm(parameters)
        // A search keeps the version of the form, so that saving still notices a change by
        // somebody else. An error does the same.
        if (!form.save) return showForm(request, find(id, request), form, form.version)
        val pruefungsblockId = PruefungsblockId.of(id) ?: throw notFound()
        val benutzer = checkNotNull(request.benutzer)
        val result = katalog.change(benutzer, pruefungsblockId, form.version, form.input)
        return when (result) {
            ChangeResult.Changed -> redirect(request, pruefungsblockId.url, Notice.CHANGED)
            ChangeResult.Unchanged -> redirect(request, pruefungsblockId.url, Notice.UNCHANGED)
            is ChangeResult.Rejected ->
                showForm(request, find(id, request), form, form.version, rejected = result)
            ChangeResult.Outdated -> {
                // The input stays, and saving it again replaces the state that is shown now.
                val current = find(id, request)
                showForm(request, current, form, current.version, outdated = true)
            }
            ChangeResult.NotFound -> throw notFound()
        }
    }

    @GetMapping(ENTFERNEN, produces = [HTML])
    fun confirmRemoval(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showRemoval(request, find(id, request))

    @PostMapping(ENTFERNEN, produces = [HTML])
    fun remove(
        @PathVariable id: String,
        @RequestParam(required = false) version: String?,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblockId = PruefungsblockId.of(id) ?: throw notFound()
        val benutzer = checkNotNull(request.benutzer)
        val result = katalog.remove(benutzer, pruefungsblockId, parseEventNummer(version))
        return when (result) {
            is RemoveResult.Removed -> {
                val semester = pruefungsbloecke.semesterOf(result.datum)
                val liste = request.session.listUrl(benutzer, semester)
                redirect(request, liste, Notice.REMOVED, page = LISTE)
            }
            // The page says why it stays.
            RemoveResult.HadBewertungen -> showRemoval(request, find(id, request))
            RemoveResult.Outdated -> showRemoval(request, find(id, request), outdated = true)
            RemoveResult.NotFound -> throw notFound()
        }
    }

    /** An invalid ID gets the same answer as an unknown one. */
    private fun find(
        id: String,
        request: HttpServletRequest,
    ): EditablePruefungsblock =
        PruefungsblockId
            .of(id)
            ?.let { katalog.edit(checkNotNull(request.benutzer), it) }
            ?: throw notFound()

    /**
     * Shows the [submitted] form for the stored [pruefungsblock]. The [version] is the one that
     * the form sends when it is saved, `null` if the request had no valid one.
     */
    private fun showForm(
        request: HttpServletRequest,
        pruefungsblock: EditablePruefungsblock,
        submitted: PruefungsblockForm,
        version: EventNummer?,
        rejected: ChangeResult.Rejected? = null,
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val locked = pruefungsblock.locked
        val form = if (locked) submitted.withLocked(pruefungsblock.stammdaten) else submitted
        val choices =
            katalog.choices(
                checkNotNull(request.benutzer),
                form.input,
                form.prueferSearch,
                form.studiengangSearch,
            ) ?: throw notFound()
        val errors =
            rejected
                ?.errors
                .orEmpty()
                .sorted()
                .map { FieldError(it, rejected?.existing, changes = true, locked = locked) }
        val change = ChangeForm(pruefungsblock, form, version?.toString().orEmpty(), outdated)
        return ResponseEntity.ok(
            templates.pruefungsblockAendern(pages.page(request), change, choices, errors).render(),
        )
    }

    private fun showRemoval(
        request: HttpServletRequest,
        pruefungsblock: EditablePruefungsblock,
        outdated: Boolean = false,
    ): ResponseEntity<String> {
        val page = pages.page(request)
        return ResponseEntity.ok(
            templates.pruefungsblockEntfernen(page, pruefungsblock, outdated).render(),
        )
    }

    /** Redirects to [location]. The [page] there, its address without a query, says it once. */
    private fun redirect(
        request: HttpServletRequest,
        location: String,
        notice: Notice,
        page: String = location,
    ): ResponseEntity<String> {
        request.session.setNotice(page, notice)
        return ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .header(HttpHeaders.LOCATION, location)
            .build()
    }

    private companion object {
        const val AENDERN = "/pruefungsblock/{id}/aendern"
        const val ENTFERNEN = "/pruefungsblock/{id}/entfernen"
    }
}

/** What the form for changing shows next to the fields of the form for creating. */
class ChangeForm(
    /** The stored state. */
    val pruefungsblock: EditablePruefungsblock,
    /** The input. Its Datum, Beginn, Namen and Art are the stored ones if these are locked. */
    val input: PruefungsblockForm,
    /** The version that saving sends. Empty if the request had no valid one. */
    val version: String,
    /** Saving was refused, because the Pruefungsblock has changed in the meantime (ADR 7). */
    val outdated: Boolean,
) {
    /** The IDs of the stored Studiengaenge that the list does not contain any more. */
    private val dropped: List<String> =
        pruefungsblock.studiengaenge
            .filterValues { it == null }
            .keys
            .map { it.value }
            .sorted()

    /** Announces that saving drops these Studiengaenge. `null` if there are none. */
    val droppedText: String? =
        when (dropped.size) {
            0 -> null
            1 ->
                "Nicht mehr in der Liste: ${dropped.single()}. Beim Speichern wird dieser " +
                    "Studiengang entfernt."
            else ->
                "Nicht mehr in der Liste: ${dropped.joinToString(", ")}. Beim Speichern werden " +
                    "diese Studiengänge entfernt."
        }
}
