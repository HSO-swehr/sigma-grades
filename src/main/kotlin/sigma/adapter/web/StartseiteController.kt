package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** There is no page of its own at `/`. It leads every Rolle to its first page. */
@RestController
class StartseiteController {
    @GetMapping("/")
    fun startseite(request: HttpServletRequest): ResponseEntity<Unit> {
        val url = navigation(checkNotNull(request.benutzer)).first().url
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION, url).build()
    }
}
