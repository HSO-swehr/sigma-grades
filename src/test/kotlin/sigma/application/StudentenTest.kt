package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.TestBenutzerDirectory
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Bewertung
import sigma.domain.EigeneBewertungenScope
import sigma.domain.Kohorte
import sigma.domain.Matrikelnummer
import sigma.domain.PersonName
import sigma.domain.PruefungsblockFilter
import sigma.domain.PruefungsblockScope
import sigma.domain.StudentBewertung
import sigma.domain.ZustandPruefungsblock.ABGESCHLOSSEN
import sigma.domain.ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN
import sigma.kennung
import sigma.main.studiengaenge
import sigma.matrikelnummer
import sigma.ports.BenutzerDirectory
import sigma.ports.PruefungsblockQueries
import sigma.pruefungsblockId
import sigma.studiengangId
import java.time.LocalDate

private val PRUEFUNGSAMT =
    AngemeldeterBenutzer(kennung("uhoffmann"), "Ute", "Hoffmann", BenutzerRolle.Pruefungsamt)
private val PRUEFER =
    AngemeldeterBenutzer(kennung("tfischer"), "Thomas", "Fischer", BenutzerRolle.Pruefer)
private val MUELLER_ROLLE =
    BenutzerRolle.Student(matrikelnummer("100001"), Kohorte(studiengangId("AI-B"), 3))
private val STUDENT =
    AngemeldeterBenutzer(kennung("amueller"), "Anna", "Müller", MUELLER_ROLLE)
private val MUELLER = Benutzer(kennung("amueller"), "Anna", "Müller", MUELLER_ROLLE)

/** The search for students and the Uebersicht pro Person (user story U17), without the server. */
class StudentenTest {
    private val directory = RecordingDirectory(MUELLER)
    private val queries = RecordingQueries()
    private val studenten = Studenten(queries, directory, studiengaenge())

    // ---------- Search ----------

    @Test
    fun `the search asks for the words and returns the text as it was entered`() {
        directory.found = listOf(MUELLER)

        val search = studenten.search(PRUEFUNGSAMT, " Müller, 100001 ")!!

        assertThat(directory.searches).containsExactly(listOf("Müller", "100001") to 21)
        assertThat(search.text).isEqualTo(" Müller, 100001 ")
        val result = search.result!!
        assertThat(result.found).containsExactly(MUELLER)
        assertThat(result.hasMore).isFalse()
    }

    @Test
    fun `the search returns at most 20 students and whether there are more`() {
        listOf(0 to false, 19 to false, 20 to false, 21 to true).forEach { (count, hasMore) ->
            directory.found = (1..count).map(::student)

            val result = studenten.search(PRUEFUNGSAMT, "x")!!.result!!

            assertThat(result.found).isEqualTo(directory.found.take(20))
            assertThat(result.hasMore).describedAs("$count").isEqualTo(hasMore)
        }
    }

    @Test
    fun `without a word nothing is searched`() {
        listOf("", " ", " , ,", "\u0000", "\u00a0").forEach {
            val search = studenten.search(PRUEFUNGSAMT, it)!!
            assertThat(search.text).isEqualTo(it)
            assertThat(search.result).isNull()
        }
        assertThat(directory.searches).isEmpty()
    }

    // ---------- Uebersicht ----------

    @Test
    fun `the Uebersicht has all data of the student and the newest Semester first`() {
        val january = bewertung(1, "2027-01-15")
        val february = bewertung(2, "2027-02-01")
        val december = bewertung(3, "2026-12-24")
        val summer = bewertung(4, "2027-07-08")
        val ancient = bewertung(5, "1000-01-01")
        queries.bewertungen = listOf(ancient, december, january, february, summer)

        val uebersicht = studenten.find(PRUEFUNGSAMT, MUELLER.kennung)!!

        assertThat(queries.requests).containsExactly(matrikelnummer("100001"))
        assertThat(uebersicht.name).isEqualTo(PersonName("Anna", "Müller"))
        assertThat(uebersicht.matrikelnummer).isEqualTo(matrikelnummer("100001"))
        assertThat(uebersicht.kohorte).isEqualTo(Kohorte(studiengangId("AI-B"), 3))
        assertThat(uebersicht.studiengang!!.name).isEqualTo("Angewandte Informatik")
        assertThat(uebersicht.semesters.map { "${it.semester}" to it.bewertungen })
            .containsExactly(
                "2027-SS" to listOf(summer),
                "2026-WS" to listOf(december, january, february),
                "999-WS" to listOf(ancient),
            )
    }

    @Test
    fun `Bewertungen that the student cannot see yet are reported`() {
        fun hasInvisible(vararg bewertungen: StudentBewertung): Boolean {
            queries.bewertungen = bewertungen.toList()
            return studenten.find(PRUEFUNGSAMT, MUELLER.kennung)!!.hasInvisible
        }
        val closed = bewertung(1, "2026-07-08")
        val open = bewertung(2, "2027-02-01").copy(zustand = BEWERTUNGEN_EINGETRAGEN)

        assertThat(hasInvisible()).isFalse()
        assertThat(hasInvisible(closed)).isFalse()
        assertThat(hasInvisible(closed, open)).isTrue()
        assertThat(hasInvisible(open)).isTrue()
    }

    @Test
    fun `a missing Studiengang or Fachsemester stays missing`() {
        fun find(kohorte: Kohorte?): StudentUebersicht {
            val rolle = BenutzerRolle.Student(matrikelnummer("100001"), kohorte)
            val directory = RecordingDirectory(MUELLER.copy(rolle = rolle))
            return Studenten(queries, directory, studiengaenge())
                .find(PRUEFUNGSAMT, MUELLER.kennung)!!
        }

        val unknown = find(Kohorte(studiengangId("XYZ"), 2))
        assertThat(unknown.kohorte!!.studiengang).isEqualTo(studiengangId("XYZ"))
        assertThat(unknown.studiengang).isNull()

        val without = find(null)
        assertThat(without.kohorte).isNull()
        assertThat(without.studiengang).isNull()

        val withoutFachsemester = find(Kohorte(studiengangId("AI-B")))
        assertThat(withoutFachsemester.kohorte!!.fachsemester).isNull()
        assertThat(withoutFachsemester.studiengang).isNotNull()
    }

    @Test
    fun `there is no Uebersicht for an unknown Kennung or somebody who is no student`() {
        val people =
            listOf(BenutzerRolle.Pruefer, BenutzerRolle.Pruefungsamt, null)
                .mapIndexed { i, rolle -> Benutzer(kennung("x$i"), "Vera", "Beispiel", rolle) }
        val directory = RecordingDirectory(*people.toTypedArray())
        val studenten = Studenten(queries, directory, studiengaenge())

        (people.map { it.kennung } + kennung("unknown")).forEach {
            assertThat(studenten.find(PRUEFUNGSAMT, it)).describedAs(it.value).isNull()
        }
        assertThat(directory.lookups).hasSize(4)
        assertThat(queries.requests).isEmpty()
    }

    // ---------- Permissions and logs ----------

    @Test
    fun `without the permission there is no result and nobody is asked`() {
        directory.found = listOf(MUELLER)
        queries.bewertungen = listOf(bewertung(1, "2027-02-01"))

        listOf(STUDENT, PRUEFER).forEach {
            assertThat(studenten.search(it, "Müller")).isNull()
            assertThat(studenten.search(it, "")).isNull()
            // Also not for the own Kennung.
            assertThat(studenten.find(it, MUELLER.kennung)).isNull()
            assertThat(studenten.find(it, it.kennung)).isNull()
        }

        assertThat(directory.searches).isEmpty()
        assertThat(directory.lookups).isEmpty()
        assertThat(queries.requests).isEmpty()
    }

    @Test
    fun `no result shows its data as text`() {
        directory.found = listOf(MUELLER)
        queries.bewertungen = listOf(bewertung(1, "2027-02-01"))

        val search = studenten.search(PRUEFUNGSAMT, "Anna")!!
        val uebersicht = studenten.find(PRUEFUNGSAMT, MUELLER.kennung)!!

        val texts =
            listOf(search, search.result, search.result!!.found) +
                listOf(uebersicht, uebersicht.semesters, uebersicht.semesters.single().bewertungen)
        assertThat(texts).allSatisfy {
            assertThat("$it").doesNotContain("Anna", "Müller", "100001", "Informatik", "1,3")
        }
    }

    private fun bewertung(
        number: Int,
        datum: String,
    ) = StudentBewertung(
        pruefungsblockId(number),
        listOf("Informatik $number"),
        LocalDate.parse(datum),
        ABGESCHLOSSEN,
        Bewertung.NOTE_1_3,
    )

    private fun student(number: Int) =
        Benutzer(
            kennung("student$number"),
            "Vera",
            "Beispiel",
            BenutzerRolle.Student(matrikelnummer("$number"), null),
        )
}

/** Knows the [people], finds what a test sets, and remembers every request. */
private class RecordingDirectory(
    vararg people: Benutzer,
) : BenutzerDirectory by TestBenutzerDirectory(*people) {
    private val people = people.associateBy { it.kennung }
    var found = emptyList<Benutzer>()
    val lookups = mutableListOf<String>()
    val searches = mutableListOf<Pair<List<String>, Int>>()

    override fun find(kennung: Benutzerkennung): Benutzer? {
        lookups += kennung.value
        return people[kennung]
    }

    override fun searchStudenten(
        words: List<String>,
        limit: Int,
    ): List<Benutzer> {
        searches += words to limit
        return found.take(limit)
    }
}

/** Returns the [bewertungen] that a test sets, and remembers for whom it was asked. */
private class RecordingQueries : PruefungsblockQueries {
    var bewertungen = emptyList<StudentBewertung>()
    val requests = mutableListOf<Matrikelnummer>()

    override fun list(
        scope: PruefungsblockScope,
        filter: PruefungsblockFilter,
    ) = error("Only the Bewertungen of a student are needed")

    override fun eigeneBewertungen(scope: EigeneBewertungenScope) =
        error("These are only for students")

    override fun studentBewertungen(
        scope: PruefungsblockScope.All,
        matrikelnummer: Matrikelnummer,
    ): List<StudentBewertung> {
        requests += matrikelnummer
        return bewertungen
    }
}
