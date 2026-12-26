package sigma.domain

/** What a list knows about a Pruefungsblock. */
data class PruefungsblockSummary(
    val id: PruefungsblockId,
    val stammdaten: PruefungsblockStammdaten,
    val zustand: ZustandPruefungsblock,
) {
    /** Only the ID, because logs must not contain names. */
    override fun toString() = "PruefungsblockSummary($id)"
}
