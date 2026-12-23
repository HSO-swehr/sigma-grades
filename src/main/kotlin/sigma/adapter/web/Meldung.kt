package sigma.adapter.web

import sigma.application.DenialReason

/** Why the login page appears. The name in lower case is part of the URL. */
enum class Meldung(
    val text: String,
) {
    INAKTIV("Ihre Sitzung wurde beendet, weil Sie 30 Minuten nicht aktiv waren."),
    DAUER("Ihre Sitzung wurde nach 8 Stunden beendet."),
    ZUGANG("Ihre Sitzung wurde beendet, weil Sie keinen Zugang mehr haben."),
    MATRIKELNUMMER("Ihre Sitzung wurde beendet, weil sich Ihre Matrikelnummer geändert hat."),
    ABGEMELDET("Sie sind abgemeldet."),
    VERALTET("Die Anmeldeseite war zu lange geöffnet. Bitte melden Sie sich noch einmal an."),
    ;

    val url get() = "/login?meldung=${name.lowercase()}"

    companion object {
        fun of(name: String?): Meldung? = entries.find { it.name.lowercase() == name }

        fun of(reason: DenialReason): Meldung =
            when (reason) {
                DenialReason.UNKNOWN, DenialReason.NO_ROLLE -> ZUGANG
                DenialReason.DIFFERENT_MATRIKELNUMMER -> MATRIKELNUMMER
            }
    }
}
