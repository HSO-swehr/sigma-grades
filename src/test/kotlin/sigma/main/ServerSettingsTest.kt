package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import sigma.TestClient
import sigma.TestDatabase
import sigma.adapter.persistence.UmgebungMarking
import sigma.domain.Umgebung
import sigma.startServer
import sigma.url

class ServerSettingsTest {
    @ParameterizedTest
    @CsvSource("test, PRODUKTION", "ldap, TEST", "test,", "ldap,")
    fun `the server does not start if the marking does not match the switch`(
        login: String,
        umgebung: Umgebung?,
    ) {
        val database = database(umgebung)

        assertThatThrownBy { startServer(database, "sigma.login=$login").close() }
            .hasStackTraceContaining("The database is " + if (umgebung == null) "not" else "marked")
    }

    @Test
    fun `without test users nobody can log in yet and the page has no marking`() {
        startServer(database(Umgebung.PRODUKTION), "sigma.login=ldap").use {
            val html = TestClient(it.url()).login("amueller").body()

            assertThat(html).contains("Anmeldung zurzeit nicht möglich")
            assertThat(html).doesNotContain("TESTSYSTEM")
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "sigma.login=",
            "sigma.login=TEST",
            "sigma.login=other",
            "sigma.test-password=",
            "sigma.pruefungsamt=a b",
            "sigma.pruefungsamt=a,,b",
            "sigma.semester=",
            "sigma.semester=2026",
            "sigma.semester=WS 2026",
        ],
    )
    fun `the server does not start with an invalid setting`(setting: String) {
        val name = "SIGMA_" + setting.removePrefix("sigma.").substringBefore("=")

        assertThatThrownBy { startServer(database(Umgebung.TEST), setting).close() }
            .hasStackTraceContaining(name.uppercase().replace('-', '_'))
    }

    @Test
    fun `insecure cookies are only possible with test users`() {
        val setting = "server.servlet.session.cookie.secure=false"
        startServer(database(Umgebung.TEST), setting).use {
            val header = TestClient(it.url()).get("/login").headers().firstValue("Set-Cookie")
            assertThat(header.get()).contains("HttpOnly").doesNotContain("Secure")
        }

        assertThatThrownBy {
            startServer(database(Umgebung.PRODUKTION), "sigma.login=ldap", setting).close()
        }.hasStackTraceContaining("SIGMA_COOKIE_SECURE")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the configuration gives the Rolle Pruefungsamt and reports wrong entries`(
        output: CapturedOutput,
    ) {
        val database = TestDatabase().withTestdaten()
        startServer(database, "sigma.pruefungsamt=ORollenlos, amueller,unknown").use {
            val client = TestClient(it.url())
            client.login("orollenlos")
            assertThat(client.get("/").body()).contains("Olaf Rollenlos, Rolle: Prüfungsamt")
        }

        assertThat(output.all.lines().filter { "ERROR" in it })
            .hasSize(2)
            .anyMatch { "Kennung amueller" in it }
            .anyMatch { "Kennung unknown" in it }
    }

    private fun database(umgebung: Umgebung?) =
        TestDatabase().migrated().apply {
            umgebung?.let { UmgebungMarking(asMigration()).mark(it) }
        }
}
