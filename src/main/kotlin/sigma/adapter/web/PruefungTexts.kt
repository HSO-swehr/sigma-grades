package sigma.adapter.web

import sigma.domain.Benutzer
import sigma.domain.BewertungArt
import sigma.domain.PruefungId
import sigma.domain.Semester
import sigma.domain.Semesterart
import sigma.domain.Studiengang
import sigma.domain.ZustandPruefung
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** The ID is a parameter, because it can be any text, for example with a slash. */
val PruefungId.url: String
    get() = "/pruefung?semester=$semester&id=${URLEncoder.encode(nummer.value, Charsets.UTF_8)}"

/** For example "Wintersemester 2026/27". */
val Semester.text: String
    get() =
        when (art) {
            Semesterart.SOMMERSEMESTER -> "Sommersemester $jahr"
            Semesterart.WINTERSEMESTER -> "Wintersemester $jahr/${"${jahr + 1}".takeLast(2)}"
        }

val BewertungArt.text: String
    get() =
        when (this) {
            BewertungArt.BENOTET -> "benotet"
            BewertungArt.UNBENOTET -> "unbenotet"
        }

val ZustandPruefung.text: String
    get() =
        when (this) {
            ZustandPruefung.OHNE_BEWERTUNGEN -> "ohne Bewertungen"
            ZustandPruefung.BEWERTUNGEN_EINGETRAGEN -> "Bewertungen eingetragen"
            ZustandPruefung.ABGESCHLOSSEN -> "abgeschlossen"
        }

val LocalDate.text: String get() = format(DATUM)

/** With the Kennung, because several people can have the same name. */
val Benutzer.text: String get() = "$vorname $nachname (${kennung.value})"

val Studiengang.text: String get() = "$name (${id.value})"
