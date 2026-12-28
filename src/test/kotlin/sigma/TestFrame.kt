package sigma

/**
 * A regular expression for the addresses in the frame of every page of a Pruefer or of the
 * Pruefungsamt: files, navigation, the link to the content and the forms for the Sitzung.
 */
const val FRAME_ADDRESS =
    "/|#inhalt|/pruefungsbloecke|/logout|/sitzung/verlaengern|/assets/sitzung\\.js|" +
        "/assets/(pico\\.min|sigma)\\.css|/assets/symbol\\.svg"
