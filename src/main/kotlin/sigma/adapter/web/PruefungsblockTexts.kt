package sigma.adapter.web

import sigma.domain.Benutzer
import sigma.domain.BewertungArt
import sigma.domain.PruefungsblockId
import sigma.domain.PruefungsblockStammdaten
import sigma.domain.Semester
import sigma.domain.Semesterart
import sigma.domain.Studiengang
import sigma.domain.ZustandPruefungsblock
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val UHRZEIT = DateTimeFormatter.ofPattern("HH:mm")

/** The address of a Pruefungsblock contains nothing but its ID (architecture, section 8.7). */
val PruefungsblockId.url: String get() = "/pruefungsblock/$this"

/** The address of the form that changes the Pruefungsblock. */
val PruefungsblockId.changeUrl: String get() = "$url/aendern"

/** The address of the page that removes the Pruefungsblock. */
val PruefungsblockId.removeUrl: String get() = "$url/entfernen"

/** The address of the page that uploads the Bewertungen of the Pruefungsblock. */
val PruefungsblockId.uploadUrl: String get() = "$url/hochladen"

/** The address of the page that deletes all Bewertungen of the Pruefungsblock. */
val PruefungsblockId.deleteBewertungenUrl: String get() = "$url/bewertungen-loeschen"

/** The address of the page that closes the Pruefungsblock. */
val PruefungsblockId.closeUrl: String get() = "$url/abschliessen"

/** The address of the page that revokes the Abschluss of the Pruefungsblock. */
val PruefungsblockId.revokeUrl: String get() = "$url/abschluss-aufheben"

/** The form that creates a Pruefungsblock (user story U6). */
const val ANLEGEN = "/pruefungsblock/anlegen"

const val LISTE = "/pruefungsbloecke"

/** The import of a list of Pruefungsbloecke (user story U20). */
const val IMPORT = "$LISTE/importieren"

/**
 * The address of the list of a Semester. Without one, the list shows the remembered selection or
 * the current Semester.
 */
fun listUrl(semester: Semester?): String =
    if (semester == null) LISTE else "$LISTE?semester=$semester"

/** The name of the list, as its heading and as the link to it. */
fun listTitle(onlyOwn: Boolean): String = if (onlyOwn) "Meine Prüfungsblöcke" else "Prüfungsblöcke"

/** For example "Art, Beginn und Datum". */
fun enumeration(items: List<String>): String =
    if (items.size < 2) {
        items.joinToString()
    } else {
        "${items.dropLast(1).joinToString()} und ${items.last()}"
    }

/** For example "1 Prüfungsblock". */
fun pruefungsbloeckeText(count: Int): String =
    if (count == 1) "1 Prüfungsblock" else "$count Prüfungsblöcke"

/** For example "Wintersemester 2026/27". */
val Semester.text: String
    get() =
        when (art) {
            Semesterart.SOMMERSEMESTER -> "Sommersemester $jahr"
            Semesterart.WINTERSEMESTER -> "Wintersemester $jahr/${"${jahr + 1}".takeLast(2)}"
        }

/** All names, for a heading or a link. */
val PruefungsblockStammdaten.title: String get() = namen.joinToString(", ")

val BewertungArt.text: String
    get() =
        when (this) {
            BewertungArt.BENOTET -> "benotet"
            BewertungArt.UNBENOTET -> "unbenotet"
        }

val ZustandPruefungsblock.text: String
    get() =
        when (this) {
            ZustandPruefungsblock.OHNE_BEWERTUNGEN -> "ohne Bewertungen"
            ZustandPruefungsblock.BEWERTUNGEN_EINGETRAGEN -> "Bewertungen eingetragen"
            ZustandPruefungsblock.ABGESCHLOSSEN -> "abgeschlossen"
        }

val LocalDate.text: String get() = format(DATUM)

/** For example "08:00 Uhr". */
val LocalTime.text: String get() = "${format(UHRZEIT)} Uhr"

/** With the Kennung, because several people can have the same name. */
val Benutzer.text: String get() = "$vorname $nachname (${kennung.value})"

val Studiengang.text: String get() = "$name (${id.value})"
