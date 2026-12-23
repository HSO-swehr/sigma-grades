package sigma.adapter.web

import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import sigma.adapter.web.templates.Templates

@RestController
class StartseiteController(
    private val templates: Templates,
    private val commit: String,
) {
    @GetMapping("/", produces = ["${MediaType.TEXT_HTML_VALUE};charset=UTF-8"])
    fun startseite(): String = templates.startseite(commit).render()
}
