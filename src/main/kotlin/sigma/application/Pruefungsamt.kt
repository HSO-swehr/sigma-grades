package sigma.application

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Rolle
import sigma.ports.BenutzerDirectory

/**
 * The members of the Pruefungsamt from the configuration on the VM. It only gives the Rolle to active
 * Benutzer without one (requirements, section 6.2).
 */
class Pruefungsamt(
    private val kennungen: Set<Benutzerkennung>,
) {
    fun rolle(benutzer: Benutzer): Rolle? =
        benutzer.rolle
            ?: Rolle.Pruefungsamt.takeIf { benutzer.aktiv && benutzer.kennung in kennungen }

    /** The entries without the intended effect. The messages only contain Kennungen. */
    fun errors(directory: BenutzerDirectory): List<String> =
        kennungen.mapNotNull { kennung ->
            val benutzer = directory.find(kennung)
            val reason =
                when {
                    benutzer == null -> "is missing in the Benutzerdatenbank"
                    rolle(benutzer) == Rolle.Pruefungsamt -> null
                    benutzer.rolle != null -> "already has a different Rolle and keeps it"
                    else -> "is inactive"
                }
            reason?.let { "Kennung ${kennung.value} from the configuration $it" }
        }
}
