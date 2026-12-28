package sigma

import sigma.domain.Benutzer
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.ports.BenutzerDirectory

/** A Benutzerverzeichnis for tests that only look up single Kennungen. */
class TestBenutzerDirectory(
    private vararg val benutzer: Benutzer,
) : BenutzerDirectory {
    override fun find(kennung: Benutzerkennung) = benutzer.find { it.kennung == kennung }

    override fun findMany(kennungen: Set<Benutzerkennung>) =
        benutzer.filter { it.kennung in kennungen }.associateBy { it.kennung }

    override fun findStudenten(matrikelnummern: Set<Matrikelnummer>) =
        throw UnsupportedOperationException()

    override fun searchPruefer(
        words: List<String>,
        without: Set<Benutzerkennung>,
        limit: Int,
    ) = throw UnsupportedOperationException()

    override fun searchStudenten(
        words: List<String>,
        limit: Int,
    ) = throw UnsupportedOperationException()
}
