package sigma.application

import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.ports.BenutzerDirectory

/**
 * The members of the Pruefungsamt from the configuration on the VM. It only gives the Rolle to
 * Benutzer without one (requirements, section 6.2).
 */
class Pruefungsamt(
    private val kennungen: Set<Benutzerkennung>,
) {
    fun rolle(benutzer: Benutzer): BenutzerRolle? =
        benutzer.rolle
            ?: BenutzerRolle.Pruefungsamt.takeIf { benutzer.kennung in kennungen }

    /** The entries without the intended effect. The messages only contain Kennungen. */
    fun errors(directory: BenutzerDirectory): List<String> =
        kennungen.mapNotNull { kennung ->
            val benutzer = directory.find(kennung)
            val reason =
                when {
                    benutzer == null -> "is missing in the Benutzerverzeichnis"
                    rolle(benutzer) == BenutzerRolle.Pruefungsamt -> null
                    else -> "already has a different Rolle and keeps it"
                }
            reason?.let { "Kennung ${kennung.value} from the configuration $it" }
        }
}
