package sigma.adapter.web

import jakarta.servlet.http.HttpServletRequest
import org.apache.catalina.valves.AbstractAccessLogValve
import java.io.CharArrayWriter

private const val IP_ADDRESS = "sigma.access.ip"
private const val KENNUNG = "sigma.access.kennung"
private const val SITZUNG_ID = "sigma.access.sitzung"

/**
 * The time has the same format as in `logback.xml`. The address has no query: Spring also accepts
 * the fields of a form there, so a request of a script could contain a password or a name.
 */
private const val PATTERN =
    "%{begin:yyyy-MM-dd'T'HH:mm:ss.SSSXXX}t %{$IP_ADDRESS}r \"%m %U %H\" %s " +
        "\"%{User-Agent}i\" %{$KENNUNG}r %{$SITZUNG_ID}r"

/**
 * Lets the access log record this request as one of the [sitzung], also if the Sitzung ends with
 * it. The log contains [Sitzung.id], because whoever knows the ID in the cookie can take over the
 * Sitzung.
 */
fun HttpServletRequest.recordAccess(sitzung: Sitzung) {
    // The web server replaces what a browser sends in this header. Nobody else reaches the
    // application (architecture, section 7.2).
    setAttribute(IP_ADDRESS, getHeader("X-Forwarded-For") ?: remoteAddr)
    setAttribute(KENNUNG, sitzung.kennung.value)
    setAttribute(SITZUNG_ID, sitzung.id)
}

/**
 * Writes one line per request of a logged-in Benutzer, see [recordAccess]. Tomcat escapes quotes
 * and line breaks, so nobody can invent entries with the values that a browser sends.
 */
class AccessLogValve(
    private val files: AccessLogFiles,
) : AbstractAccessLogValve() {
    init {
        // As a property, this would be the field of the class above, without reading the pattern.
        setPattern(PATTERN)
        // Otherwise anybody in the network could fill the log without knowing a password.
        setConditionIf(KENNUNG)
    }

    override fun log(message: CharArrayWriter) = files.write(message.toString())

    /** Tomcat calls it every few seconds. */
    override fun backgroundProcess() = files.rotate()
}
