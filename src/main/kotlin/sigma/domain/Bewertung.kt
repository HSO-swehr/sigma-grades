package sigma.domain

import sigma.domain.BewertungArt.BENOTET
import sigma.domain.BewertungArt.UNBENOTET

/** The Art der Bewertung of a Pruefungsblock. */
enum class BewertungArt {
    BENOTET,
    UNBENOTET,
}

/** All possible Bewertungen, with the [arten] that allow them (requirements, section 5). */
enum class Bewertung(
    vararg arten: BewertungArt,
) {
    NOTE_1_0(BENOTET),
    NOTE_1_3(BENOTET),
    NOTE_1_7(BENOTET),
    NOTE_2_0(BENOTET),
    NOTE_2_3(BENOTET),
    NOTE_2_7(BENOTET),
    NOTE_3_0(BENOTET),
    NOTE_3_3(BENOTET),
    NOTE_3_7(BENOTET),
    NOTE_4_0(BENOTET),
    NOTE_4_3(BENOTET),
    NOTE_4_7(BENOTET),
    NOTE_5_0(BENOTET),
    BESTANDEN(UNBENOTET),
    NICHT_BESTANDEN(UNBENOTET),
    KRANK(BENOTET, UNBENOTET),
    FEHLT(BENOTET, UNBENOTET),
    TAEUSCHUNG(BENOTET, UNBENOTET),
    ;

    val arten: Set<BewertungArt> = arten.toSet()
}
