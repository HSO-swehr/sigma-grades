package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class TextUtilTest {
    @Test
    fun `control and format characters are invisible`() {
        listOf(0x00, 0x07, 0x1F, 0x7F, 0x9F, 0xAD, 0x200B, 0x200D, 0x202E, 0xFEFF, 0xE0041)
            .forEach(::assertInvisible)
    }

    /** They count as letters, marks or symbols, but a text of them looks empty. */
    @Test
    fun `fillers, variation selectors and blank symbols are invisible`() {
        val single = listOf(0x034F, 0x2065, 0x2800, 0x3164, 0xFFA0, 0x1D159)
        val ranges =
            listOf(
                0x115F..0x1160,
                0x17B4..0x17B5,
                0x180B..0x180F,
                0xFE00..0xFE0F,
                0xFFF0..0xFFF8,
                0xE0000..0xE0FFF,
            )

        (single + ranges.flatten()).forEach(::assertInvisible)
    }

    @Test
    fun `characters that people see are not invisible`() {
        // The neighbours of invisible ones.
        listOf(0x034E, 0x0350, 0x115E, 0x1161, 0x2801, 0x3163, 0x3165, 0xFE10, 0xFFA1).forEach {
            assertThat(Character.toString(it).hasInvisibleCharacters())
                .describedAs(Integer.toHexString(it))
                .isFalse()
        }
        listOf(
            "",
            "Punkte falsch addiert: 1,7 <statt> \"2,0\"",
            "Jörg Süßkirsche, René Lefèvre, Paweł, Ayşe Yıldız",
            // With an accent of its own, as macOS writes file names.
            "Jo\u0308rg",
            "Αθηνά, Иван, 한글, 山田, नमस्ते",
            "\uD83D\uDE00",
        ).forEach { assertThat(it.hasInvisibleCharacters()).describedAs(it).isFalse() }
    }

    private fun assertInvisible(codePoint: Int) {
        val character = Character.toString(codePoint)
        listOf(character, "a$character", "${character}a", "a${character}b").forEach {
            assertThat(it.hasInvisibleCharacters())
                .describedAs(Integer.toHexString(codePoint))
                .isTrue()
        }
    }
}
