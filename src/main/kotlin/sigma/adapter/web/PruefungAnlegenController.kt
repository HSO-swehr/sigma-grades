package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.util.LinkedMultiValueMap
import org.springframework.util.MultiValueMap
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates
import sigma.application.CreateResult
import sigma.application.InputError
import sigma.application.Katalog

/**
 * The form for creating a Pruefung. It also contains the searches, so that they work without
 * JavaScript and keep the input. Names and search terms are never part of a URL.
 */
@RestController
class PruefungAnlegenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val katalog: Katalog,
) {
    @GetMapping("/pruefung/anlegen", produces = [HTML])
    fun page(request: HttpServletRequest): ResponseEntity<String> =
        show(request, PruefungForm(LinkedMultiValueMap()))

    @PostMapping("/pruefung/anlegen", produces = [HTML])
    fun submit(
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val form = PruefungForm(parameters)
        if (!form.create) return show(request, form)
        return when (val result = katalog.create(checkNotNull(request.benutzer), form.input)) {
            is CreateResult.Created -> {
                request.session.createdPruefung = result.id.toString()
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, result.id.url)
                    .build()
            }
            is CreateResult.Rejected -> show(request, form, result.errors)
            CreateResult.NotAllowed -> throw notFound()
        }
    }

    private fun show(
        request: HttpServletRequest,
        form: PruefungForm,
        errors: Set<InputError> = emptySet(),
    ): ResponseEntity<String> {
        val choices =
            katalog.choices(
                checkNotNull(request.benutzer),
                form.input,
                form.prueferSearch,
                form.studiengangSearch,
            ) ?: throw notFound()
        val fieldErrors = errors.sorted().map(::FieldError)
        return ResponseEntity.ok(
            templates.pruefungAnlegen(pages.page(request), form, choices, fieldErrors).render(),
        )
    }
}
