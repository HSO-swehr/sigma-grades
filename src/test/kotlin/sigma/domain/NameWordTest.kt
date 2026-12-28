package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Which names a word of a search finds (user story U17). */
class NameWordTest {
    @Test
    fun `a word fits at every position of the Vorname and of the Nachname`() {
        val name = PersonName("Manuela", "Kowalski")

        listOf("Manuela", "man", "nue", "ela", "a", "Kowalski", "kow", "wal", "ski").forEach {
            assertThat(isPartOf(it, name)).describedAs(it).isTrue()
        }
        listOf("Emanuela", "Manuelas", "walz", "ManuelaKowalski", "elakow").forEach {
            assertThat(isPartOf(it, name)).describedAs(it).isFalse()
        }
    }

    @Test
    fun `upper and lower case are the same`() {
        assertThat(isPartOf("MÜLLER", PersonName("Anna", "Müller"))).isTrue()
        assertThat(isPartOf("ANN", PersonName("Anna", "Müller"))).isTrue()
        assertThat(isPartOf("müller", PersonName("ANNA", "MÜLLER"))).isTrue()
    }

    @Test
    fun `umlauts and accents fit in every spelling`() {
        val words =
            mapOf(
                "Müller" to listOf("Müller", "Mueller", "Muller", "Mu\u0308ller", "mue", "uell"),
                "Mueller" to listOf("Müller", "Mueller", "Muller", "mü"),
                "Mu\u0308ller" to listOf("Müller", "Mueller", "Muller"),
                "Groß" to listOf("Groß", "Gross", "GROSS", "ross"),
                "Gross" to listOf("Groß", "roß"),
                "Yıldız" to listOf("Yıldız", "Yildiz", "YILDIZ", "ildi"),
                "Ayşe" to listOf("Ayşe", "Ayse", "yse"),
                "Paweł" to listOf("Paweł", "Pawel", "wel"),
                "Lefèvre" to listOf("Lefèvre", "Lefevre", "Lefe\u0300vre", "fev"),
                "René" to listOf("René", "Rene", "ene"),
            )

        words.forEach { (name, notations) ->
            notations.forEach {
                assertThat(isPartOf(it, PersonName(name, "X"))).describedAs("$it $name").isTrue()
                assertThat(isPartOf(it, PersonName("X", name))).describedAs("$it $name").isTrue()
            }
        }
    }

    @Test
    fun `an e after another vowel is found although the normalized name does not have it`() {
        assertThat(isPartOf("el", PersonName("Michael", "Klein"))).isTrue()
        assertThat(isPartOf("hael", PersonName("Michael", "Klein"))).isTrue()
        assertThat(isPartOf("uer", PersonName("Eva", "Bauer"))).isTrue()
        assertThat(isPartOf("er", PersonName("Eva", "Bauer"))).isTrue()
        // The price, as in the Namensabgleich.
        assertThat(isPartOf("Baur", PersonName("Eva", "Bauer"))).isTrue()
    }

    @Test
    fun `what separates the parts of a name does not matter`() {
        val hyphens = PersonName("Karl-Heinz", "Schwarz-Erle")

        listOf("Karl-Heinz", "karlheinz", "heinz", "lhei", "Schwarz-Erle", "schwarzerle", "zerl")
            .forEach { assertThat(isPartOf(it, hyphens)).describedAs(it).isTrue() }
        assertThat(isPartOf("vandenberg", PersonName("Lars", "van den Berg"))).isTrue()
        assertThat(isPartOf("van-den", PersonName("Lars", "van den Berg"))).isTrue()
        listOf("O'Brien", "O’Brien", "obrien", "brien").forEach {
            assertThat(isPartOf(it, PersonName("Sean", "O'Brien"))).describedAs(it).isTrue()
        }
    }

    @Test
    fun `two parts that meet like a written out umlaut are found`() {
        val name = PersonName("Maria Eléna", "Weber")

        listOf("Elena", "Eléna", "Mariaelena", "Maria-Elena", "maria").forEach {
            assertThat(isPartOf(it, name)).describedAs(it).isTrue()
        }
    }

    @Test
    fun `a word without letters and digits is only found as it was typed`() {
        val name = PersonName("Anna", "Schwarz-Erle")

        assertThat(isPartOf("-", name)).isTrue()
        listOf("%", "_", "*", ".", "--", "'", "\u0308", "").forEach {
            assertThat(isPartOf(it, name)).describedAs(it).isFalse()
        }
    }

    private fun isPartOf(
        word: String,
        name: PersonName,
    ) = NameWord(word).isPartOf(name)
}
