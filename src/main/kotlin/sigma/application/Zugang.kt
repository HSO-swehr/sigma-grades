package sigma.application

import sigma.domain.Authentication
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.ports.Authenticator
import sigma.ports.BenutzerDirectory

/** Decides who gets access, at the login and at every later request (ADR 10). */
class Zugang(
    private val authenticator: Authenticator,
    private val directory: BenutzerDirectory,
    private val pruefungsamt: Pruefungsamt,
) {
    fun login(
        kennung: String,
        password: String,
    ): LoginResult =
        when (val result = authenticator.authenticate(kennung, password)) {
            Authentication.Failed -> LoginResult.Failed
            Authentication.Unavailable -> LoginResult.Unavailable
            is Authentication.Successful ->
                access(result.kennung) { benutzer ->
                    // Only students need a Matrikelnummer.
                    benutzer.rolle !is BenutzerRolle.Student ||
                        benutzer.matrikelnummer == result.matrikelnummer
                }
        }

    /** Checks a Benutzer who has logged in earlier, with the Matrikelnummer of that time. */
    fun check(
        kennung: Benutzerkennung,
        matrikelnummer: Matrikelnummer?,
    ): AccessResult = access(kennung) { it.matrikelnummer == matrikelnummer }

    private fun access(
        kennung: Benutzerkennung,
        hasSameMatrikelnummer: (AngemeldeterBenutzer) -> Boolean,
    ): AccessResult {
        val benutzer =
            directory.find(kennung) ?: return AccessResult.Denied(kennung, DenialReason.UNKNOWN)
        val rolle =
            pruefungsamt.rolle(benutzer)
                ?: return AccessResult.Denied(kennung, DenialReason.NO_ROLLE)
        val angemeldet =
            AngemeldeterBenutzer(benutzer.kennung, benutzer.vorname, benutzer.nachname, rolle)
        return if (hasSameMatrikelnummer(angemeldet)) {
            AccessResult.Granted(angemeldet)
        } else {
            AccessResult.Denied(kennung, DenialReason.DIFFERENT_MATRIKELNUMMER)
        }
    }
}

sealed interface LoginResult {
    /** The Kennung or the password is wrong. */
    data object Failed : LoginResult

    data object Unavailable : LoginResult
}

/** The password was right, now or at the login. */
sealed interface AccessResult : LoginResult {
    data class Granted(
        val benutzer: AngemeldeterBenutzer,
    ) : AccessResult

    data class Denied(
        val kennung: Benutzerkennung,
        val reason: DenialReason,
    ) : AccessResult
}

enum class DenialReason {
    /** The Kennung is missing in the Benutzerverzeichnis. */
    UNKNOWN,
    NO_ROLLE,
    DIFFERENT_MATRIKELNUMMER,
}
