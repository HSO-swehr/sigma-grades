package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The rules for a Begründung that somebody enters (user story U15). */
class BegruendungTest {
    @Test
    fun `a text without anything special stays as it is`() {
        assertValid(
            "Punkte falsch addiert: 1,7 <statt> \"2,0\"",
            "Punkte falsch addiert: 1,7 <statt> \"2,0\"",
        )
        assertValid("x", "x")
    }

    @Test
    fun `spaces, tabs and every kind of line break become a single space`() {
        val breaks =
            listOf("\r\n", "\n", "\r", "\u000B", "\u000C", "\u0085", "\u2028", "\u2029")
        val spaces = listOf(" ", "\t", "\u00A0", "\u2003", "\u202F", "\u3000")

        (breaks + spaces).forEach {
            assertValid("Punkte${it}falsch", "Punkte falsch")
            assertValid("$it${it}Punkte $it${it}falsch$it", "Punkte falsch")
        }
        assertValid("  Punkte\r\n\r\n\tfalsch \r\n addiert\r\n", "Punkte falsch addiert")
    }

    @Test
    fun `spaces, tabs and line breaks alone are no Begruendung`() {
        listOf("", " ", "     ", "\t", "\r\n", " \r\n\t ", "\u00A0", "\u2003\u3000").forEach {
            assertThat(EnteredBegruendung(it).error).isEqualTo(BegruendungError.MISSING)
        }
    }

    @Test
    fun `other invisible characters are rejected, also alone and in a long text`() {
        // Those of the second list count as letters, marks or symbols, but a text of them looks
        // empty. The last one consists of two chars.
        val invisible =
            listOf("\u0000", "\u0007", "\u001C", "\u007F", "\u00AD", "\u200B", "\u202E", "\uFEFF") +
                listOf("\u034F", "\u115F", "\u2800", "\u3164", "\uFE0F", "\uFFA0", "\uDB40\uDC41")
        invisible.forEach {
            listOf(it, "Punkte${it}falsch", "${it}Punkte", "Punkte$it", "$it" + "x".repeat(600))
                .forEach { text ->
                    assertThat(EnteredBegruendung(text).error)
                        .describedAs(it.map { char -> char.code }.toString())
                        .isEqualTo(BegruendungError.INVISIBLE_CHARACTERS)
                }
        }
    }

    @Test
    fun `at most 500 characters are possible, and nothing is cut off`() {
        assertValid("ä".repeat(500), "ä".repeat(500))
        val tooLong = EnteredBegruendung("ä".repeat(501))
        assertThat(tooLong.error).isEqualTo(BegruendungError.TOO_LONG)
        assertThat(tooLong.text).hasSize(501)
    }

    @Test
    fun `the characters count as people see them, after the spaces were joined`() {
        // An emoji consists of two chars.
        assertValid("\uD83D\uDE00".repeat(500), "\uD83D\uDE00".repeat(500))
        assertThat(EnteredBegruendung("\uD83D\uDE00".repeat(501)).error)
            .isEqualTo(BegruendungError.TOO_LONG)

        val words = List(250) { "x" }
        assertValid(words.joinToString("  \r\n"), words.joinToString(" "))
        assertThat(EnteredBegruendung((words + "xy").joinToString("  \r\n")).error)
            .isEqualTo(BegruendungError.TOO_LONG)
    }

    @Test
    fun `the text for logs does not contain the Begruendung`() {
        assertThat("${EnteredBegruendung("Punkte falsch")}").isEqualTo("EnteredBegruendung")
    }

    private fun assertValid(
        entered: String,
        stored: String,
    ) {
        val begruendung = EnteredBegruendung(entered)
        assertThat(begruendung.error).describedAs(entered).isNull()
        assertThat(begruendung.text).isEqualTo(stored)
    }
}
