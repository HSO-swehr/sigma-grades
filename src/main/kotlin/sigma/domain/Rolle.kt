package sigma.domain

sealed interface Rolle {
    data class Student(
        val matrikelnummer: Matrikelnummer,
        val studiengang: String?,
    ) : Rolle {
        init {
            require(studiengang == null || studiengang.isNotBlank()) { "The Studiengang is empty" }
        }

        /** Without the data, because logs must not contain Matrikelnummern. */
        override fun toString() = "Student"
    }

    data object Pruefer : Rolle

    data object Pruefungsamt : Rolle
}
