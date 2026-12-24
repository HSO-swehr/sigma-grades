package sigma.domain

sealed interface Rolle {
    data class Student(
        val matrikelnummer: Matrikelnummer,
        val studiengang: StudiengangId?,
        /** Additional information that is often missing. No rule depends on it. */
        val fachsemester: Int? = null,
    ) : Rolle {
        init {
            require(fachsemester == null || fachsemester > 0) { "The Fachsemester is not positive" }
            require(fachsemester == null || studiengang != null) { "The Studiengang is missing" }
        }

        /** Without the data, because logs must not contain Matrikelnummern. */
        override fun toString() = "Student"
    }

    data object Pruefer : Rolle

    data object Pruefungsamt : Rolle
}
