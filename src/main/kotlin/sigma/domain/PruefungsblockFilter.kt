package sigma.domain

/** Which Pruefungsbloecke of its scope a list contains: those that meet all conditions. */
class PruefungsblockFilter(
    /** The one that contains the Datum, `null` for all of them. */
    val semester: Semester?,
    val studiengang: StudiengangId? = null,
    /** Only those to which nobody is assigned. */
    val onlyWithoutPruefer: Boolean = false,
    /** Each occurs in one of the names, in upper or lower case. A word contains no space. */
    val words: List<String> = emptyList(),
) {
    /** Logs must not contain what somebody searches for (architecture, section 8.11). */
    override fun toString() = "PruefungsblockFilter"
}
