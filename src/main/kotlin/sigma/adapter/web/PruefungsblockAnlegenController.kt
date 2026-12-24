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
import sigma.application.Katalog

/**
 * The form for creating a Pruefungsblock. It also contains the search, so that it works without
 * JavaScript and keeps the input. Names and search terms are never part of a URL.
 */
@RestController
class PruefungsblockAnlegenController(
    private val templates: Templates,
    private val pages: PageFactory,
    private val katalog: Katalog,
) {
    @GetMapping(ANLEGEN, produces = [HTML])
    fun page(request: HttpServletRequest): ResponseEntity<String> =
        show(request, PruefungsblockForm(LinkedMultiValueMap()))

    @PostMapping(ANLEGEN, produces = [HTML])
    fun submit(
        @RequestParam parameters: MultiValueMap<String, String>,
        request: HttpServletRequest,
    ): ResponseEntity<String> {
        val form = PruefungsblockForm(parameters)
        if (!form.create) return show(request, form)
        return when (val result = katalog.create(checkNotNull(request.benutzer), form.input)) {
            is CreateResult.Created -> {
                request.session.createdPruefungsblock = result.id.toString()
                ResponseEntity
                    .status(HttpStatus.SEE_OTHER)
                    .header(HttpHeaders.LOCATION, result.id.url)
                    .build()
            }
            is CreateResult.Rejected -> show(request, form, result)
            CreateResult.NotAllowed -> throw notFound()
        }
    }

    private fun show(
        request: HttpServletRequest,
        form: PruefungsblockForm,
        rejected: CreateResult.Rejected? = null,
    ): ResponseEntity<String> {
        val choices =
            katalog.choices(
                checkNotNull(request.benutzer),
                form.input,
                form.prueferSearch,
            ) ?: throw notFound()
        val errors =
            rejected
                ?.errors
                .orEmpty()
                .sorted()
                .map { FieldError(it, rejected?.existing) }
        return ResponseEntity.ok(
            templates.pruefungsblockAnlegen(pages.page(request), form, choices, errors).render(),
        )
    }

    private companion object {
        const val ANLEGEN = "/pruefungsblock/anlegen"
    }
}
