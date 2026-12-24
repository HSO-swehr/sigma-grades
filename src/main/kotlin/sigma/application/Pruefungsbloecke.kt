package sigma.application

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Studiengang
import sigma.domain.StudiengangId
import sigma.domain.ZustandPruefungsblock
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory

/** Shows Pruefungsbloecke with their Zustand. */
class Pruefungsbloecke(
    private val repository: PruefungsblockRepository,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
) {
    /**
     * Returns `null` if the Pruefungsblock does not exist or the Benutzer must not see it. Nobody
     * can tell the difference (architecture, section 8.5).
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungsblockId,
    ): PruefungsblockAnsicht? {
        val pruefungsblock = repository.find(id) ?: return null
        val stammdaten = pruefungsblock.stammdaten
        if (!Rechte.darf(benutzer, Aktion.PRUEFUNGSBLOECKE_SEHEN, stammdaten.pruefer)) return null
        return PruefungsblockAnsicht(
            id,
            stammdaten,
            pruefungsblock.zustand,
            stammdaten.pruefer.associateWith(directory::find),
            stammdaten.studiengaenge.associateWith(studiengaenge::find),
        )
    }
}

class PruefungsblockAnsicht(
    val id: PruefungsblockId,
    val stammdaten: PruefungsblockStammdaten,
    val zustand: ZustandPruefungsblock,
    /** With `null` for those who are missing in the Benutzerverzeichnis. */
    val pruefer: Map<Benutzerkennung, Benutzer?>,
    /** With `null` for those who are not in the list any more. */
    val studiengaenge: Map<StudiengangId, Studiengang?>,
)
