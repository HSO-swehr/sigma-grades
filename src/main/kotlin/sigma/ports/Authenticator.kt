package sigma.ports

import sigma.domain.Authentication

/** Checks Kennung and password at the login. */
fun interface Authenticator {
    fun authenticate(
        kennung: String,
        password: String,
    ): Authentication
}
