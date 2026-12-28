package sigma.application

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class WordsTest {
    @Test
    fun `spaces, commas and control characters separate words`() {
        assertThat(words("Fischer, Thomas")).containsExactly("Fischer", "Thomas")
        assertThat(words("  a\tb\nc\u0000d\u00a0e\u2003f,,g ,"))
            .containsExactly("a", "b", "c", "d", "e", "f", "g")
        // Everything else is part of a word.
        assertThat(words("C++ 100% A_B AI-B Ökologie/Übung"))
            .containsExactly("C++", "100%", "A_B", "AI-B", "Ökologie/Übung")
    }

    @Test
    fun `there can be no word at all`() {
        listOf("", " ", ",", " , ", "\u0000", "\u00a0").forEach {
            assertThat(words(it)).isEmpty()
        }
    }
}
