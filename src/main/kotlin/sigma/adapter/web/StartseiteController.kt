package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates

@RestController
class StartseiteController(
    private val templates: Templates,
    private val pages: PageFactory,
) {
    @GetMapping("/", produces = [HTML])
    fun startseite(request: HttpServletRequest): String =
        templates.startseite(pages.page(request)).render()
}
