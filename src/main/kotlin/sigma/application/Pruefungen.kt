package sigma.application

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdaten
import sigma.domain.ZustandPruefung
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungRepository

/** Shows Pruefungen with their Zustand. */
class Pruefungen(
    private val repository: PruefungRepository,
    private val directory: BenutzerDirectory,
) {
    /**
     * Returns `null` if the Pruefung does not exist or the Benutzer must not see it. Nobody can tell
     * the difference (architecture, section 8.5).
     */
    fun find(
        benutzer: AngemeldeterBenutzer,
        id: PruefungId,
    ): PruefungAnsicht? {
        val pruefung = repository.find(id) ?: return null
        val stammdaten = pruefung.stammdaten
        if (!Rechte.darf(benutzer, Aktion.PRUEFUNGEN_SEHEN, stammdaten.pruefer)) return null
        return PruefungAnsicht(
            stammdaten,
            pruefung.zustand,
            stammdaten.pruefer.associateWith(directory::find),
        )
    }
}

class PruefungAnsicht(
    val stammdaten: PruefungStammdaten,
    val zustand: ZustandPruefung,
    /** With `null` for those who are missing in the Benutzerdatenbank. */
    val pruefer: Map<Benutzerkennung, Benutzer?>,
) {
    val id: PruefungId get() = stammdaten.id
}
