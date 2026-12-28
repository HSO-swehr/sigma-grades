package sigma.application

import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Kohorte
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockScope
import sigma.domain.StudentBewertung
import sigma.domain.Studiengang
import sigma.domain.ZustandPruefungsblock
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockQueries
import sigma.ports.StudiengangDirectory

/**
 * Finds students and shows all Bewertungen of one of them (user story U17). Only allowed with
 * [Aktion.STUDENTEN_SUCHEN]. Without it, both functions return `null` and ask nobody.
 */
class Studenten(
    private val queries: PruefungsblockQueries,
    private val directory: BenutzerDirectory,
    private val studiengaenge: StudiengangDirectory,
) {
    /** Searches for the words of the [text], as it was entered. */
    fun search(
        benutzer: AngemeldeterBenutzer,
        text: String,
    ): StudentenSuche? {
        scope(benutzer) ?: return null
        return StudentenSuche(text, search(text, directory::searchStudenten))
    }

    /** Also returns `null` if the [kennung] is unknown or does not belong to a student. */
    fun find(
        benutzer: AngemeldeterBenutzer,
        kennung: Benutzerkennung,
    ): StudentUebersicht? {
        val scope = scope(benutzer) ?: return null
        val found = directory.find(kennung) ?: return null
        val student = found.rolle as? BenutzerRolle.Student ?: return null
        val bewertungen = queries.studentBewertungen(scope, student.matrikelnummer)
        return StudentUebersicht(
            name = found.name,
            matrikelnummer = student.matrikelnummer,
            kohorte = student.kohorte,
            studiengang = student.kohorte?.let { studiengaenge.find(it.studiengang) },
            semesters = bySemester(bewertungen) { it.datum },
        )
    }

    /** The Bewertungen of a student can be in every Pruefungsblock. */
    private fun scope(benutzer: AngemeldeterBenutzer): PruefungsblockScope.All? =
        Rechte.scope(benutzer, Aktion.STUDENTEN_SUCHEN) as? PruefungsblockScope.All
}

/** A search for students, with the [text] as it was entered. */
class StudentenSuche(
    val text: String,
    /** `null` if the text contains no word, so nothing was searched. */
    val result: SearchResult<Benutzer>?,
)

/** Everything that the Pruefungsamt sees of one student. */
class StudentUebersicht(
    val name: PersonName,
    val matrikelnummer: Matrikelnummer,
    /** `null` if the Benutzerverzeichnis does not supply it. */
    val kohorte: Kohorte?,
    /** The entry for the ID in [kohorte], `null` if it is not in the list any more. */
    val studiengang: Studiengang?,
    /** The valid Bewertungen, by Semester and then by Datum, Beginn and names. */
    val semesters: List<SemesterBewertungen<StudentBewertung>>,
) {
    /** Students see a Bewertung only after the Abschluss (requirements, section 4.4). */
    val hasInvisible: Boolean =
        semesters.any { entry ->
            entry.bewertungen.any { it.zustand != ZustandPruefungsblock.ABGESCHLOSSEN }
        }
}
