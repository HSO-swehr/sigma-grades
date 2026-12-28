package sigma.adapter.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class LoginProtectionTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            "/",
            "/pruefungsblock/anlegen",
            "/somewhere?a=1&b=2",
            "/a/b.c-d_e~f?x=%C3%A4+b&y=(1),2;3:4@5!6*7'8$9",
            "/a//b",
            "/?//host",
        ],
    )
    fun `a path of sigma is a valid target`(target: String) {
        assertThat(validTarget(target)).isEqualTo(target)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "//host",
            "//host/path",
            "/\\host",
            "\\\\host",
            "/a\\b",
            "host",
            "host/path",
            "https://host",
            "https:/host",
            "javascript:alert(1)",
            "?a=1",
            "/a b",
            " /a",
            "/a\tb",
            "/\t/host",
            "/a\nb",
            "/a\r\nLocation: https://host",
            "/a\u0000b",
            "/a#b",
            "/ä",
            "/a<b>",
            "/a\"b",
        ],
    )
    fun `everything else is no valid target`(target: String) {
        assertThat(validTarget(target)).isNull()
    }

    @Test
    fun `a target has at most 500 characters`() {
        assertThat(validTarget("/" + "a".repeat(499))).hasSize(500)
        assertThat(validTarget("/" + "a".repeat(500))).isNull()
        assertThat(validTarget(null)).isNull()
    }

    @Test
    fun `the address of the login page names the reason and the target`() {
        assertThat(loginUrl()).isEqualTo("/login")
        assertThat(loginUrl(Meldung.INAKTIV)).isEqualTo("/login?meldung=inaktiv")
        assertThat(loginUrl(target = "/a/b?c=1&d=%20"))
            .isEqualTo("/login?ziel=%2Fa%2Fb%3Fc%3D1%26d%3D%2520")
        assertThat(loginUrl(Meldung.DAUER, "/a")).isEqualTo("/login?meldung=dauer&ziel=%2Fa")
    }

    @Test
    fun `the address of the login page leaves out the first page and invalid targets`() {
        assertThat(loginUrl(target = "/")).isEqualTo("/login")
        assertThat(loginUrl(Meldung.ZUGANG, "//host")).isEqualTo("/login?meldung=zugang")
        assertThat(loginUrl(target = "/" + "a".repeat(500))).isEqualTo("/login")
    }

    /** An empty value stands for a missing header. */
    @ParameterizedTest
    @CsvSource(
        // What browsers send with the form of the login page.
        "same-origin, https://sigma.example,      sigma.example",
        "same-origin, http://localhost:8080,      localhost:8080",
        "same-origin, ,                           sigma.example",
        ",            https://sigma.example,      sigma.example",
        ",            https://SIGMA.example,      sigma.EXAMPLE",
        "none,        ,                           sigma.example",
        // Tools send neither of the two headers.
        ",            ,                           sigma.example",
        ",            ,                           ",
    )
    fun `a form of sigma itself passes`(
        secFetchSite: String?,
        origin: String?,
        host: String?,
    ) {
        assertThat(isFromOwnPage(secFetchSite, origin, host)).isTrue()
    }

    @ParameterizedTest
    @CsvSource(
        "cross-site,  ,                           sigma.example",
        "same-site,   ,                           sigma.example",
        "SAME-ORIGIN, ,                           sigma.example",
        "unknown,     ,                           sigma.example",
        "'',          ,                           sigma.example",
        "cross-site,  https://sigma.example,      sigma.example",
        "same-origin, https://other.example,      sigma.example",
        ",            https://other.example,      sigma.example",
        ",            https://sigma.example.org,  sigma.example",
        ",            https://sigma.example:8443, sigma.example",
        ",            https://sigma.example,      sigma.example:8443",
        ",            http://localhost:8080,      localhost:8081",
        ",            null,                       sigma.example",
        ",            null,                       null",
        ",            '',                         sigma.example",
        ",            sigma.example,              sigma.example",
        ",            https://sigma.example/,     sigma.example",
        ",            https://sigma.example/x,    sigma.example",
        ",            ftp://sigma.example,        sigma.example",
        ",            https://sigma.example,      ",
        ",            https://,                   ''",
    )
    fun `a form of another website is refused`(
        secFetchSite: String?,
        origin: String?,
        host: String?,
    ) {
        assertThat(isFromOwnPage(secFetchSite, origin, host)).isFalse()
    }
}
