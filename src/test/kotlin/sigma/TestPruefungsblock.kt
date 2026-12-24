package sigma

import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Semester
import sigma.domain.StudiengangId
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

val WS_2026 = Semester.of("2026-WS")!!

val PRUEFUNGSBLOCK_ID = pruefungsblockId(1)

val STAMMDATEN =
    PruefungsblockStammdaten(
        semester = WS_2026,
        datum = LocalDate.of(2027, 2, 1),
        beginn = LocalTime.of(8, 0),
        namen = listOf("Einführung in die Informatik", "Informatik 1"),
        pruefer = setOf(kennung("amüller"), kennung("pmeier")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("AI-B", "WIN-B"),
    )

val OTHER_STAMMDATEN =
    PruefungsblockStammdaten(
        semester = Semester.of("2027-SS")!!,
        datum = LocalDate.of(2027, 7, 8),
        beginn = LocalTime.of(13, 30),
        namen = listOf("Projektarbeit"),
        pruefer = emptySet(),
        art = BewertungArt.UNBENOTET,
        studiengaenge = emptySet(),
    )

/** Always the same ID for the same number. */
fun pruefungsblockId(number: Int) = PruefungsblockId(UUID(0, number.toLong()))

fun kennung(text: String) = Benutzerkennung.of(text)!!

fun matrikelnummer(text: String) = Matrikelnummer.of(text)!!

fun studiengangId(text: String) = StudiengangId.of(text)!!

fun studiengangIds(vararg texts: String) = texts.map(::studiengangId).toSet()
