package sigma.domain

/** What somebody is at the university. It decides what they may do (requirements, section 2.2). */
sealed interface BenutzerRolle {
    data class Student(
        val matrikelnummer: Matrikelnummer,
        /** `null` if the Benutzerverzeichnis does not supply it. */
        val kohorte: Kohorte?,
    ) : BenutzerRolle {
        /** Without the data, because logs must not contain Matrikelnummern. */
        override fun toString() = "Student"
    }

    data object Pruefer : BenutzerRolle

    data object Pruefungsamt : BenutzerRolle
}
