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
import sigma.application.AdditionCheck
import sigma.application.AdditionResult
import sigma.application.KorrekturAnsicht
import sigma.application.KorrekturResult
import sigma.application.KorrekturTarget
import sigma.application.Korrekturen
import sigma.domain.EventNummer
import sigma.domain.PruefungsblockId

private const val HINZUFUEGEN = "/pruefungsblock/{id}/bewertung-hinzufuegen"
private const val AENDERN = "/pruefungsblock/{id}/bewertung/{nummer}/aendern"
private const val LOESCHEN = "/pruefungsblock/{id}/bewertung/{nummer}/loeschen"

/**
 * The pages that add, change and delete a single Bewertung after the Abschluss (user story U15).
 * The address names a Bewertung by the number of its last event, because a Matrikelnummer must not
 * be part of it (architecture, section 8.7). This number is also the state that the page has shown
 * (ADR 7).
 *
 * A missing permission, an invalid ID or number and a missing or removed Pruefungsblock get the
 * answer of an unknown address (architecture, section 8.5).
 */
@RestController
class KorrekturController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val korrekturen: Korrekturen,
) {
    @GetMapping(HINZUFUEGEN, produces = [HTML])
    fun additionForm(
        @PathVariable id: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showAddition(request, AdditionView(find(id, request)))

    /**
     * The first step checks the input, and the second one saves it. In between, the Benutzer sees
     * the name of the student. Every other button only shows the form with the input.
     */
    @PostMapping(HINZUFUEGEN, produces = [HTML])
    fun add(
        @PathVariable id: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val benutzer = checkNotNull(request.benutzer)
        val pruefungsblockId = pruefungsblockId(id)
        val form = KorrekturForm(parameters)
        return when (parameters.getFirst("aktion")) {
            "pruefen" -> {
                val check = korrekturen.checkAddition(benutzer, pruefungsblockId, form.addition)
                showCheck(request, check ?: throw notFound(), form)
            }
            "hinzufuegen" -> {
                val version = parseEventNummer(form.version)
                when (
                    val result =
                        korrekturen.add(benutzer, pruefungsblockId, version, form.addition)
                ) {
                    AdditionResult.Added ->
                        redirect(request, pruefungsblockId, Notice.BEWERTUNG_ADDED)
                    is AdditionResult.NotAdded -> showCheck(request, result.check, form, result)
                    AdditionResult.NotFound -> throw notFound()
                }
            }
            else -> showAddition(request, AdditionView(find(id, request), form))
        }
    }

    @GetMapping(AENDERN, produces = [HTML])
    fun changeForm(
        @PathVariable id: String,
        @PathVariable nummer: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showChange(request, KorrekturView(find(id, nummer, request)))

    @PostMapping(AENDERN, produces = [HTML])
    fun change(
        @PathVariable id: String,
        @PathVariable nummer: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblockId = pruefungsblockId(id)
        val form = KorrekturForm(parameters)
        val result =
            korrekturen.change(
                checkNotNull(request.benutzer),
                pruefungsblockId,
                form.storedMatrikelnummer,
                eventNummer(nummer),
                form.chosenBewertung,
                form.begruendung,
            )
        return when (result) {
            is KorrekturResult.Saved ->
                redirect(request, pruefungsblockId, Notice.BEWERTUNG_CHANGED)
            is KorrekturResult.NotSaved ->
                showChange(request, KorrekturView(result.current, form, result))
            KorrekturResult.NotFound -> throw notFound()
        }
    }

    @GetMapping(LOESCHEN, produces = [HTML])
    fun confirmDeletion(
        @PathVariable id: String,
        @PathVariable nummer: String,
        request: HttpServletRequest,
    ): ResponseEntity<String> = showDeletion(request, KorrekturView(find(id, nummer, request)))

    @PostMapping(LOESCHEN, produces = [HTML])
    fun delete(
        @PathVariable id: String,
        @PathVariable nummer: String,
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val pruefungsblockId = pruefungsblockId(id)
        val form = KorrekturForm(parameters)
        val result =
            korrekturen.delete(
                checkNotNull(request.benutzer),
                pruefungsblockId,
                form.storedMatrikelnummer,
                eventNummer(nummer),
                form.endsAbschluss,
                form.begruendung,
            )
        return when (result) {
            is KorrekturResult.Saved -> {
                val notice =
                    if (result.abschlussAufgehoben) {
                        Notice.LAST_BEWERTUNG_DELETED
                    } else {
                        Notice.BEWERTUNG_DELETED
                    }
                redirect(request, pruefungsblockId, notice)
            }
            is KorrekturResult.NotSaved ->
                showDeletion(request, KorrekturView(result.current, form, result))
            KorrekturResult.NotFound -> throw notFound()
        }
    }

    private fun find(
        id: String,
        request: HttpServletRequest,
    ): KorrekturTarget =
        korrekturen.find(checkNotNull(request.benutzer), pruefungsblockId(id)) ?: throw notFound()

    private fun find(
        id: String,
        nummer: String,
        request: HttpServletRequest,
    ): KorrekturAnsicht {
        val benutzer = checkNotNull(request.benutzer)
        return korrekturen.find(benutzer, pruefungsblockId(id), eventNummer(nummer))
            ?: throw notFound()
    }

    private fun pruefungsblockId(text: String): PruefungsblockId =
        PruefungsblockId.of(text) ?: throw notFound()

    private fun eventNummer(text: String): EventNummer = parseEventNummer(text) ?: throw notFound()

    /** The second step if the input is valid, and otherwise the first one with the errors. */
    private fun showCheck(
        request: HttpServletRequest,
        check: AdditionCheck,
        form: KorrekturForm,
        notAdded: AdditionResult.NotAdded? = null,
    ): ResponseEntity<String> {
        if (check !is AdditionCheck.Accepted) {
            return showAddition(request, AdditionView(check.target, form, check, notAdded))
        }
        val outdated = notAdded?.outdated == true
        val page = pages.page(request)
        return ResponseEntity.ok(templates.bewertungPruefen(page, check, outdated).render())
    }

    private fun showAddition(
        request: HttpServletRequest,
        view: AdditionView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungHinzufuegen(pages.page(request), view).render())

    private fun showChange(
        request: HttpServletRequest,
        view: KorrekturView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungAendern(pages.page(request), view).render())

    private fun showDeletion(
        request: HttpServletRequest,
        view: KorrekturView,
    ): ResponseEntity<String> =
        ResponseEntity.ok(templates.bewertungLoeschen(pages.page(request), view).render())

    /** The page of the Pruefungsblock says once what has happened. */
    private fun redirect(
        request: HttpServletRequest,
        id: PruefungsblockId,
        notice: Notice,
    ): ResponseEntity<String> {
        request.session.setNotice(id.url, notice)
        return ResponseEntity
            .status(HttpStatus.SEE_OTHER)
            .header(HttpHeaders.LOCATION, id.url)
            .build()
    }
}
