package sigma.adapter.directory

import sigma.domain.Authentication
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.ports.Authenticator
import sigma.ports.BenutzerDirectory
import java.security.MessageDigest

/**
 * The login of the test system and of local instances: all Kennungen have the same password. The
 * Matrikelnummer comes from the Benutzerverzeichnis, so people from an imported file can log in,
 * too.
 */
class TestAuthenticator(
    private val password: String,
    private val directory: BenutzerDirectory,
) : Authenticator {
    init {
        require(password.isNotBlank()) { "The password for test users is empty" }
    }

    override fun authenticate(
        kennung: String,
        password: String,
    ): Authentication {
        val valid = Benutzerkennung.of(kennung)
        if (valid == null || !isCorrect(password)) return Authentication.Failed
        val student = directory.find(valid)?.rolle as? BenutzerRolle.Student
        return Authentication.Successful(valid, student?.matrikelnummer)
    }

    private fun isCorrect(password: String) =
        MessageDigest.isEqual(password.toByteArray(), this.password.toByteArray())
}
