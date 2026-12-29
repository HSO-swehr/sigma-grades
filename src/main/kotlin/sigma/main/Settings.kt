package sigma.main

import org.springframework.core.env.Environment
import sigma.domain.Benutzerkennung
import sigma.domain.Semester
import sigma.domain.Umgebung
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isWritable

/** The switch of ADR 14. */
enum class LoginMode(
    val umgebung: Umgebung,
) {
    TEST(Umgebung.TEST),
    LDAP(Umgebung.PRODUKTION),
    ;

    companion object {
        /** There is no default, so that nobody chooses the wrong one by accident. */
        fun parse(text: String): LoginMode =
            checkNotNull(entries.find { it.name.lowercase() == text }) {
                "SIGMA_LOGIN must be \"test\" or \"ldap\""
            }
    }
}

/** Finds typing errors. The scripts in deploy/ check the same before they stop the application. */
private val SEMESTER_YEARS = 2000..2099

/** The settings of the server. Invalid ones prevent the start. */
class ServerSettings(
    val login: LoginMode,
    /** Only with [LoginMode.TEST]. */
    val testPassword: String?,
    val pruefungsamt: Set<Benutzerkennung>,
    /** The current one. */
    val semester: Semester,
    /** The directory for the files of the access log. */
    val accessLog: Path,
) {
    companion object {
        fun of(environment: Environment): ServerSettings {
            val login = LoginMode.parse(environment.getRequiredProperty("sigma.login"))
            val testPassword =
                environment
                    .getRequiredProperty("sigma.test-password")
                    .takeIf { login == LoginMode.TEST }
            check(testPassword == null || testPassword.isNotBlank()) {
                "SIGMA_TEST_PASSWORD is not set"
            }
            val secureCookies =
                environment.getRequiredProperty(
                    "server.servlet.session.cookie.secure",
                    Boolean::class.javaObjectType,
                )
            check(secureCookies || login == LoginMode.TEST) {
                "SIGMA_COOKIE_SECURE=false is only allowed for test users"
            }
            val pruefungsamt = kennungen(environment.getRequiredProperty("sigma.pruefungsamt"))
            val semester =
                Semester
                    .of(environment.getRequiredProperty("sigma.semester"))
                    ?.takeIf { it.jahr in SEMESTER_YEARS }
            checkNotNull(semester) { "SIGMA_SEMESTER must look like 2026-SS or 2026-WS" }
            val accessLog = accessLog(environment.getRequiredProperty("sigma.access-log"))
            return ServerSettings(login, testPassword, pruefungsamt, semester, accessLog)
        }

        private fun accessLog(text: String): Path {
            check(text.isNotBlank()) { "SIGMA_ACCESS_LOG is not set" }
            return Path.of(text).also {
                check(it.isDirectory() && it.isWritable()) {
                    "SIGMA_ACCESS_LOG must be a directory that the application can write to"
                }
            }
        }

        private fun kennungen(text: String): Set<Benutzerkennung> =
            text
                .takeIf { it.isNotBlank() }
                ?.split(',')
                ?.map {
                    checkNotNull(Benutzerkennung.of(it)) {
                        "SIGMA_PRUEFUNGSAMT must contain Kennungen separated by commas"
                    }
                }?.toSet()
                .orEmpty()
    }
}
