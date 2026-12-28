package sigma

/**
 * A regular expression for the addresses in the frame of every page of a Pruefer or of the
 * Pruefungsamt: files, navigation, the link to the content and the forms for the Sitzung.
 */
const val FRAME_ADDRESS =
    "/|#inhalt|/pruefungsbloecke|/logout|/sitzung/verlaengern|/assets/sitzung\\.js|" +
        "/assets/(pico\\.min|sigma)\\.css|/assets/symbol\\.svg"

/** The link at the top of a page to the one above it, whose name is [text]. */
fun backLink(
    url: String,
    text: String,
) = "<a href=\"$url\" aria-label=\"Zurück: $text\"><span aria-hidden=\"true\">←</span> $text</a>"

/** The mark with the Zustand of a Pruefungsblock, next to its heading and in the list. */
fun zustandMark(text: String) =
    "<span class=\"zustand ${text.lowercase().replace(' ', '_')}\">$text</span>"
