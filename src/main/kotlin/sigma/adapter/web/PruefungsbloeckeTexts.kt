package sigma.adapter.web

import sigma.application.PruefungsblockListe

/** The entry that selects all Semesters, also as the beginning of the caption. */
const val ALL_SEMESTERS_TEXT = "Alle Semester"

/** The caption of the table, for example "Alle Semester, gefiltert: 1 Prüfungsblock". */
val PruefungsblockListe.caption: String
    get() {
        val semester = selection.semester?.text ?: ALL_SEMESTERS_TEXT
        val filtered = if (isFiltered) ", gefiltert" else ""
        return "$semester$filtered: ${pruefungsbloeckeText(pruefungsbloecke.size)}"
    }

/** What the page says instead of a table without rows. */
val PruefungsblockListe.emptyText: String
    get() {
        val semester = selection.semester?.text
        return when {
            semester == null && isFiltered -> "Kein Prüfungsblock passt zu dieser Auswahl."
            semester == null -> "Es gibt noch keine Prüfungsblöcke."
            onlyOwn -> "Im $semester sind Ihnen keine Prüfungsblöcke zugeordnet."
            isFiltered -> "Im $semester passt kein Prüfungsblock zu dieser Auswahl."
            else -> "Im $semester gibt es keine Prüfungsblöcke."
        }
    }
