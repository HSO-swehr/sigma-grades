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
    @CsvSource("test, PRODUKTION", "production, TEST", "test,", "production,")
    fun `the server does not start if the marking does not match the switch`(
        mode: String,
        umgebung: Umgebung?,
    ) {
        val database = database(umgebung)

        assertThatThrownBy { startServer(database, "sigma.mode=$mode").close() }
            .hasStackTraceContaining("The database is " + if (umgebung == null) "not" else "marked")
    }

    @Test
    fun `without test users nobody can log in yet and the page has no marking`() {
        startServer(database(Umgebung.PRODUKTION), "sigma.mode=production").use {
            val html = TestClient(it.url()).login("amueller").body()

            assertThat(html).contains("Anmeldung zurzeit nicht möglich")
            assertThat(html).doesNotContain("TESTSYSTEM")
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "sigma.mode=",
            "sigma.mode=TEST",
            "sigma.mode=other",
            "sigma.test-password=",
            "sigma.pruefungsamt=a b",
            "sigma.pruefungsamt=a,,b",
            "sigma.semester=",
            "sigma.semester=2026",
            "sigma.semester=WS 2026",
            "sigma.semester=1000-SS",
            "sigma.semester=1999-WS",
            "sigma.semester=2100-SS",
            "sigma.semester=9999-WS",
            "sigma.access-log=",
            "sigma.access-log=/tmp/sigma-missing-directory",
            // Not writable for the user of the tests.
            "sigma.access-log=/etc",
            // Not a directory.
            "sigma.access-log=build.gradle.kts",
        ],
    )
    fun `the server does not start with an invalid setting`(setting: String) {
        val name = "SIGMA_" + setting.removePrefix("sigma.").substringBefore("=")

        assertThatThrownBy { startServer(database(Umgebung.TEST), setting).close() }
            .hasStackTraceContaining(name.uppercase().replace('-', '_'))
    }

    @ParameterizedTest
    @ValueSource(strings = ["2000-SS", "2099-WS"])
    fun `the server starts with the first and the last possible Semester`(semester: String) {
        startServer(database(Umgebung.TEST), "sigma.semester=$semester").use {
            assertThat(TestClient(it.url()).get("/login").statusCode()).isEqualTo(200)
        }
    }

    @Test
    fun `insecure cookies are only possible with test users`() {
        val setting = "server.servlet.session.cookie.secure=false"
        startServer(TestDatabase().withBenutzer(), setting).use {
            // Only a login sets the cookie.
            val header = TestClient(it.url()).login("amueller").headers().firstValue("Set-Cookie")
            assertThat(header.get()).contains("HttpOnly").doesNotContain("Secure")
        }

        assertThatThrownBy {
            startServer(database(Umgebung.PRODUKTION), "sigma.mode=production", setting).close()
        }.hasStackTraceContaining("SIGMA_COOKIE_SECURE")
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the configuration gives the Rolle Pruefungsamt and reports wrong entries`(
        output: CapturedOutput,
    ) {
        val database = TestDatabase().withBenutzer()
        startServer(database, "sigma.pruefungsamt=ORollenlos, amueller,unknown").use {
            val client = TestClient(it.url())
            client.login("orollenlos")
            assertThat(client.firstPage().body())
                .contains("Olaf Rollenlos <small>Rolle: Prüfungsamt</small>")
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
