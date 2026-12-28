package sigma.application

import sigma.domain.Semester
import java.time.LocalDate

/** The Bewertungen of a student in a [semester], at least one. */
class SemesterBewertungen<T>(
    val semester: Semester,
    val bewertungen: List<T>,
)

/** The newest Semester first. Within a Semester, the [bewertungen] keep their order. */
internal fun <T> bySemester(
    bewertungen: List<T>,
    datum: (T) -> LocalDate,
): List<SemesterBewertungen<T>> =
    bewertungen
        .groupBy { Semester.containing(datum(it)) }
        .map { (semester, ofSemester) -> SemesterBewertungen(semester, ofSemester) }
        .sortedByDescending { it.semester }
