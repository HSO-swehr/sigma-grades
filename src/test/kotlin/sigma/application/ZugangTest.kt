package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.application.DenialReason.DIFFERENT_MATRIKELNUMMER
import sigma.application.DenialReason.NO_ROLLE
import sigma.application.DenialReason.UNKNOWN
import sigma.domain.Authentication
import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.Rolle
import sigma.ports.BenutzerDirectory

private val KENNUNG = Benutzerkennung.of("kennung")!!
private val NUMMER = Matrikelnummer.of("123")!!
private val OTHER_NUMMER = Matrikelnummer.of("456")!!
private val STUDENT = Rolle.Student(NUMMER, null)

class ZugangTest {
    // ---------- Pruefungsamt from the configuration (requirements, section 6.2) ----------

    @Test
    fun `the configuration gives the Rolle to a Benutzer without one`() {
        assertThat(rolle(benutzer(null), configured = true)).isEqualTo(Rolle.Pruefungsamt)
        assertThat(errors(benutzer(null))).isEmpty()
        assertThat(rolle(benutzer(null), configured = false)).isNull()
    }

    @Test
    fun `a Benutzer keeps the Rolle Student or Pruefer, and the entry is an error`() {
        listOf(STUDENT, Rolle.Pruefer).forEach {
            assertThat(rolle(benutzer(it), configured = true)).isEqualTo(it)
            assertThat(errors(benutzer(it)).single()).contains("Kennung kennung", "keeps it")
        }
    }

    @Test
    fun `the entry has no effect for a member of the Pruefungsamt`() {
        val member = benutzer(Rolle.Pruefungsamt)

        assertThat(rolle(member, configured = true)).isEqualTo(Rolle.Pruefungsamt)
        assertThat(errors(member)).isEmpty()
    }

    @Test
    fun `an inactive person does not get the Rolle`() {
        val inactive = benutzer(null).copy(aktiv = false)

        assertThat(rolle(inactive, configured = true)).isNull()
        assertThat(errors(inactive).single()).contains("Kennung kennung", "inactive")
        assertThat(login(inactive, null, configured = true)).isEqualTo(denied(NO_ROLLE))
    }

    @Test
    fun `an unknown Kennung in the configuration is an error`() {
        assertThat(errors(null).single()).contains("Kennung kennung", "missing")
        assertThat(login(null, null, configured = true)).isEqualTo(denied(UNKNOWN))
    }

    // ---------- Login ----------

    @Test
    fun `everybody with a Rolle gets access`() {
        assertThat(login(benutzer(STUDENT), NUMMER)).isEqualTo(granted(STUDENT))
        assertThat(login(benutzer(Rolle.Pruefer), null)).isEqualTo(granted(Rolle.Pruefer))
        assertThat(login(benutzer(Rolle.Pruefungsamt), null))
            .isEqualTo(granted(Rolle.Pruefungsamt))
        assertThat(login(benutzer(null), null, configured = true))
            .isEqualTo(granted(Rolle.Pruefungsamt))
    }

    @Test
    fun `an inactive student gets access`() {
        assertThat(login(benutzer(STUDENT).copy(aktiv = false), NUMMER))
            .isEqualTo(granted(STUDENT))
    }

    @Test
    fun `nobody gets access without an entry or without a Rolle`() {
        assertThat(login(null, null)).isEqualTo(denied(UNKNOWN))
        assertThat(login(benutzer(null), null)).isEqualTo(denied(NO_ROLLE))
    }

    @Test
    fun `a student needs the same Matrikelnummer at the login`() {
        assertThat(login(benutzer(STUDENT), OTHER_NUMMER))
            .isEqualTo(denied(DIFFERENT_MATRIKELNUMMER))
        assertThat(login(benutzer(STUDENT), null)).isEqualTo(denied(DIFFERENT_MATRIKELNUMMER))
    }

    @Test
    fun `passes on that the login has failed or is unavailable`() {
        val directory = BenutzerDirectory { benutzer(Rolle.Pruefer) }
        val none = Pruefungsamt(emptySet())

        assertThat(Zugang({ _, _ -> Authentication.Failed }, directory, none).login("a", "b"))
            .isEqualTo(LoginResult.Failed)
        assertThat(Zugang({ _, _ -> Authentication.Unavailable }, directory, none).login("a", "b"))
            .isEqualTo(LoginResult.Unavailable)
    }

    // ---------- Later requests ----------

    @Test
    fun `uses the current Rolle for every request`() {
        assertThat(check(benutzer(Rolle.Pruefer), null)).isEqualTo(granted(Rolle.Pruefer))
        assertThat(check(benutzer(null), null)).isEqualTo(denied(NO_ROLLE))
        assertThat(check(null, null)).isEqualTo(denied(UNKNOWN))
    }

    @Test
    fun `any difference to the Matrikelnummer of the login ends the access`() {
        assertThat(check(benutzer(STUDENT), NUMMER)).isEqualTo(granted(STUDENT))
        val different = denied(DIFFERENT_MATRIKELNUMMER)
        assertThat(check(benutzer(STUDENT), OTHER_NUMMER)).isEqualTo(different)
        assertThat(check(benutzer(STUDENT), null)).isEqualTo(different)
        assertThat(check(benutzer(Rolle.Pruefer), NUMMER)).isEqualTo(different)
    }

    @Test
    fun `the texts for logs contain no personal data except the Kennung`() {
        assertThat(granted(STUDENT).toString()).doesNotContain("Vera", "Beispiel", "123")
        assertThat(Authentication.Successful(KENNUNG, NUMMER).toString()).doesNotContain("123")
    }

    private fun benutzer(rolle: Rolle?) = Benutzer(KENNUNG, "Vera", "Beispiel", rolle)

    private fun pruefungsamt(configured: Boolean) =
        Pruefungsamt(if (configured) setOf(KENNUNG) else emptySet())

    private fun rolle(
        benutzer: Benutzer,
        configured: Boolean,
    ) = pruefungsamt(configured).rolle(benutzer)

    private fun errors(benutzer: Benutzer?) = pruefungsamt(true).errors { benutzer }

    private fun login(
        benutzer: Benutzer?,
        matrikelnummer: Matrikelnummer?,
        configured: Boolean = false,
    ): LoginResult {
        val success = Authentication.Successful(KENNUNG, matrikelnummer)
        return Zugang({ _, _ -> success }, { benutzer }, pruefungsamt(configured)).login("a", "b")
    }

    private fun check(
        benutzer: Benutzer?,
        matrikelnummer: Matrikelnummer?,
    ) = Zugang({ _, _ -> Authentication.Failed }, { benutzer }, pruefungsamt(false))
        .check(KENNUNG, matrikelnummer)

    private fun granted(rolle: Rolle) =
        AccessResult.Granted(AngemeldeterBenutzer(KENNUNG, "Vera", "Beispiel", rolle))

    private fun denied(reason: DenialReason) = AccessResult.Denied(KENNUNG, reason)
}
