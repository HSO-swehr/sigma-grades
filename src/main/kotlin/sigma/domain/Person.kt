package sigma.domain

enum class Rolle {
    STUDENT,
    PRUEFER,
    PRUEFUNGSAMT,
}

/** An entry of the Benutzerdatenbank. */
// Person should be called Benutzer
data class Person(
    val kennung: Benutzerkennung, // Benutzerkennung should be called BenutzerId
    val vorname: String,
    val nachname: String,
    // (a) It's not possible that a user has several roles
    // (b) Ensure that illegal states are not representable. If it's a student, there is
    //     a matrikelnummer and an optional studiengang. Otherwise, there is no
    val rollen: Set<Rolle>,
    val matrikelnummer: Matrikelnummer?,
    val studiengang: String?,
) {
    init {
        require(vorname.isNotBlank()) { "The Vorname is empty" }
        require(nachname.isNotBlank()) { "The Nachname is empty" }
        require(studiengang == null || studiengang.isNotBlank()) { "The Studiengang is empty" }
        require((Rolle.STUDENT in rollen) == (matrikelnummer != null)) {
            "The Rolle Student and a Matrikelnummer require each other"
        }
    }

    /** Only the Kennung, because logs must not contain names or Matrikelnummern. */
    override fun toString() = "Person(${kennung.value})"
}

/** What the source of the Benutzerdatenbank has delivered. */
sealed interface PersonSourceResult {
    data class Valid(
        val people: List<Person>,
    ) : PersonSourceResult

    /** The errors contain no personal data. */
    data class Invalid(
        val errors: List<String>,
    ) : PersonSourceResult
}

/** The Matrikelnummer of [kennung] cannot be saved, because it already belongs to [owner]. */
data class MatrikelnummerTaken(
    val kennung: Benutzerkennung,
    val owner: Benutzerkennung,
)
