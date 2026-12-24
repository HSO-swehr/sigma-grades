package sigma.ports

import sigma.domain.Studiengang
import sigma.domain.StudiengangId

/** The fixed list of all Studiengaenge. It is small and does not change while the server runs. */
interface StudiengangDirectory {
    /** In the order in which they are shown. */
    fun all(): List<Studiengang>

    /** Returns `null` if it is not in the list. */
    fun find(id: StudiengangId): Studiengang?
}
