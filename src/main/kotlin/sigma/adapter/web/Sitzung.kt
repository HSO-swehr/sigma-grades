package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val MAX_INACTIVITY = Duration.ofMinutes(30)
private val MAX_DURATION = Duration.ofHours(8)
private val HINT_BEFORE_INACTIVITY = Duration.ofMinutes(5)
private val HINT_BEFORE_MAX_DURATION = Duration.ofMinutes(15)

private val TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Europe/Berlin"))

/**
 * What the server remembers about a logged-in Benutzer (ADR 10). Everything else is read again for
 * every request.
 */
class Sitzung(
    val kennung: Benutzerkennung,
    val matrikelnummer: Matrikelnummer?,
    private val login: Instant,
    private val lastActivity: Instant = login,
    /** Tells pages to which Sitzung they belong. Unlike the ID in the cookie, it is no secret. */
    val id: String = UUID.randomUUID().toString(),
) {
    private val endOfInactivity get() = lastActivity + MAX_INACTIVITY
    private val endOfDuration get() = login + MAX_DURATION

    fun active(now: Instant) = Sitzung(kennung, matrikelnummer, login, now, id)

    /** Why the Sitzung has ended, `null` if it has not. */
    fun ended(now: Instant): Meldung? =
        when {
            now >= endOfDuration -> Meldung.DAUER
            now >= endOfInactivity -> Meldung.INAKTIV
            else -> null
        }

    fun status(now: Instant): SitzungStatus {
        val hintOfInactivity = endOfInactivity - HINT_BEFORE_INACTIVITY
        val hintOfDuration = endOfDuration - HINT_BEFORE_MAX_DURATION
        val nextChange =
            listOf(hintOfInactivity, endOfInactivity, hintOfDuration, endOfDuration)
                .filter { it > now }
                .minOrNull() ?: now
        // Extending does not help if the Sitzung ends at the same time anyway.
        val canExtend = now >= hintOfInactivity && endOfInactivity < endOfDuration
        val hint =
            when {
                canExtend ->
                    "Ihre Sitzung endet um ${TIME.format(endOfInactivity)} Uhr, " +
                        "weil Sie längere Zeit nicht aktiv waren."
                now >= hintOfDuration ->
                    "Ihre Sitzung endet um ${TIME.format(endOfDuration)} Uhr, weil sie höchstens " +
                        "8 Stunden dauert. Bitte speichern Sie bis dahin Ihre Arbeit und melden " +
                        "Sie sich danach neu an."
                else -> ""
            }
        // Rounded up, so that the next question does not come too early.
        val seconds = Duration.between(now, nextChange).plusMillis(999).toSeconds()
        return SitzungStatus(id, hint, canExtend, seconds)
    }
}

/** For the script in the browser. The [hint] is empty if there is none. */
data class SitzungStatus(
    val id: String,
    val hint: String,
    val canExtend: Boolean,
    val secondsUntilNextChange: Long,
)

private const val SITZUNG = "sigma.sitzung"
private const val REQUESTED_PAGE = "sigma.requestedPage"

var HttpSession.sitzung: Sitzung?
    get() = getAttribute(SITZUNG) as Sitzung?
    set(value) = setAttribute(SITZUNG, value)

/** Path and query of the page that opens after the login. */
var HttpSession.requestedPage: String?
    get() = getAttribute(REQUESTED_PAGE) as String?
    set(value) = setAttribute(REQUESTED_PAGE, value)

/** Always a new session with a new ID, so that nobody can prepare one for somebody else. */
fun startSitzung(
    request: HttpServletRequest,
    sitzung: Sitzung,
) {
    request.getSession(false)?.invalidate()
    request.getSession(true).sitzung = sitzung
}
