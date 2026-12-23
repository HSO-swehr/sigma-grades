package sigma.main

import org.springframework.core.env.Environment
import sigma.domain.Benutzerkennung
import sigma.domain.Semester
import sigma.domain.Umgebung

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

/** The settings of the server. Invalid ones prevent the start. */
class ServerSettings(
    val login: LoginMode,
    /** Only with [LoginMode.TEST]. */
    val testPassword: String?,
    val pruefungsamt: Set<Benutzerkennung>,
    /** The current one. */
    val semester: Semester,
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
                checkNotNull(Semester.of(environment.getRequiredProperty("sigma.semester"))) {
                    "SIGMA_SEMESTER must look like 2026-SS or 2026-WS"
                }
            return ServerSettings(login, testPassword, pruefungsamt, semester)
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
