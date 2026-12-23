package sigma.domain

/** The result of checking a Kennung and a password. */
sealed interface Authentication {
    /** The [matrikelnummer] comes from the same source as the login. */
    data class Successful(
        val kennung: Benutzerkennung,
        val matrikelnummer: Matrikelnummer?,
    ) : Authentication {
        /** Only the Kennung, because logs must not contain Matrikelnummern. */
        override fun toString() = "Successful(${kennung.value})"
    }

    /** The Kennung or the password is wrong. */
    data object Failed : Authentication

    data object Unavailable : Authentication
}
