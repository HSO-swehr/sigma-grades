package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

/** For the script that shows the hint before the end of the Sitzung. */
@RestController
class SitzungController(
    private val clock: Clock,
) {
    /** Does not extend the Sitzung, see [SitzungFilter]. */
    @GetMapping("/sitzung")
    fun status(request: HttpServletRequest): SitzungStatus =
        checkNotNull(request.session.sitzung).status(clock.instant())

    /** Every request except the one above extends the Sitzung, so there is nothing else to do. */
    @PostMapping("/sitzung/verlaengern")
    fun extend(request: HttpServletRequest): SitzungStatus = status(request)
}
