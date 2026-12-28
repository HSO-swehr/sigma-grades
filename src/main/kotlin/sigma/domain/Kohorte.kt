package sigma.domain

/** What a student studies. */
data class Kohorte(
    val studiengang: StudiengangId,
    /** Additional information that is often missing. No rule depends on it. */
    val fachsemester: Int? = null,
) {
    init {
        require(fachsemester == null || fachsemester > 0) { "The Fachsemester is not positive" }
    }
}
