package sigma

import sigma.domain.Benutzerkennung
import sigma.domain.BewertungArt
import sigma.domain.Matrikelnummer
import sigma.domain.PruefungId
import sigma.domain.PruefungStammdaten
import sigma.domain.Pruefungsnummer
import sigma.domain.Semester
import sigma.domain.StudiengangId
import java.time.LocalDate

val WS_2026 = Semester.of("2026-WS")!!

val PRUEFUNG_ID = pruefungId("INF 007a")

val STAMMDATEN =
    PruefungStammdaten(
        id = PRUEFUNG_ID,
        datum = LocalDate.of(2027, 2, 1),
        name = "Einführung in die Informatik",
        pruefer = setOf(kennung("amüller"), kennung("pmeier")),
        art = BewertungArt.BENOTET,
        studiengaenge = studiengangIds("Informatik", "Medientechnik"),
    )

val OTHER_STAMMDATEN =
    PruefungStammdaten(
        id = PRUEFUNG_ID,
        datum = LocalDate.of(2027, 2, 8),
        name = "Projektarbeit",
        pruefer = emptySet(),
        art = BewertungArt.UNBENOTET,
        studiengaenge = emptySet(),
    )

fun pruefungId(
    nummer: String,
    semester: Semester = WS_2026,
) = PruefungId(semester, Pruefungsnummer.of(nummer)!!)

fun kennung(text: String) = Benutzerkennung.of(text)!!

fun matrikelnummer(text: String) = Matrikelnummer.of(text)!!

fun studiengangId(text: String) = StudiengangId.of(text)!!

fun studiengangIds(vararg texts: String) = texts.map(::studiengangId).toSet()
