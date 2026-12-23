package sigma.domain

/** An entry of the Benutzerdatenbank. The [rolle] is `null` if the source supplies none. */
data class Benutzer(
    val kennung: Benutzerkennung,
    val vorname: String,
    val nachname: String,
    val rolle: Rolle?,
) {
    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
    }

    /** Only the Kennung, because logs must not contain names or Matrikelnummern. */
    override fun toString() = "Benutzer(${kennung.value})"
}

/** What the source of the Benutzerdatenbank has delivered. */
sealed interface BenutzerSourceResult {
    data class Valid(
        val benutzer: List<Benutzer>,
    ) : BenutzerSourceResult

    /** The errors contain no personal data. */
    data class Invalid(
        val errors: List<String>,
    ) : BenutzerSourceResult
}

/** The Matrikelnummer of [kennung] cannot be saved, because it already belongs to [owner]. */
data class MatrikelnummerTaken(
    val kennung: Benutzerkennung,
    val owner: Benutzerkennung,
)
