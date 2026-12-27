package sigma.domain

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.kennung
import sigma.matrikelnummer

/**
 * The Namensabgleich of user story U8: it is there to find a wrong Matrikelnummer, not every
 * other notation of a name. The people are those of the test people, see `benutzer.csv`.
 */
class NamensabgleichTest {
    // ---------- Normalizing ----------

    @Test
    fun `a normalized name has lower case, no accents and one space between its parts`() {
        val names =
            mapOf(
                "  Müller " to "muller",
                "MÜLLER" to "muller",
                // The umlaut as a letter and a combining mark.
                "Mu\u0308ller" to "muller",
                "René" to "rene",
                "Lefèvre" to "lefevre",
                "Ayşe" to "ayse",
                "Yıldız" to "yildiz",
                "İPEK" to "ipek",
                "Karl-Heinz" to "karl heinz",
                "Maria   Luisa" to "maria luisa",
                "van\tden\u00a0Berg" to "van den berg",
                "O'Brien" to "o brien",
                "O’Brien" to "o brien",
                "K.-H." to "k h",
                "Anna-Lena (Leni)" to "anna lena leni",
                "Karl 3" to "karl 3",
                // A ligature and letters of full width.
                "Steﬃ" to "steffi",
                "Ａｎｎａ" to "anna",
                "" to "",
                " -.- " to "",
            )

        names.forEach { (name, normalized) ->
            assertThat(normalizedName(name)).describedAs(name).isEqualTo(normalized)
        }
    }

    @Test
    fun `letters without an accent to remove have a notation of their own`() {
        val names =
            mapOf(
                "Groß" to "gross",
                "GROẞ" to "gross",
                "Æsop" to "asop",
                "Œhler" to "ohler",
                "Søren" to "soren",
                "Paweł" to "pawel",
                "Đorđe" to "dorde",
                "Guðrún" to "gudrun",
                "Þór" to "thor",
            )

        names.forEach { (name, normalized) ->
            assertThat(normalizedName(name)).describedAs(name).isEqualTo(normalized)
        }
    }

    @Test
    fun `an umlaut that is written out is the same as the umlaut and as its letter`() {
        val names =
            mapOf(
                listOf("Jäger", "Jaeger", "Jager", "JAEGER") to "jager",
                listOf("Köhler", "Koehler", "Kohler") to "kohler",
                listOf("Müller", "Mueller", "Muller") to "muller",
                listOf("Zoë", "Zoe") to "zo",
                // The price: a few different names become the same.
                listOf("Bauer", "Baur") to "baur",
                listOf("Manuel", "Manul") to "manul",
            )

        names.forEach { (notations, normalized) ->
            notations.forEach {
                assertThat(normalizedName(it)).describedAs(it).isEqualTo(normalized)
            }
        }
    }

    @Test
    fun `a normalized name stays as it is when it is normalized again`() {
        val names =
            listOf("Müller", "Jaeger", "Saeed", "Zoë", "Groß", "Æsop", "Œhler", "Þór", "Steﬃ") +
                listOf("Karl-Heinz", "O'Brien", "K.-H.", "Aeeeh", "Lueeder", "İpek", "van den Berg")

        names.forEach {
            val normalized = normalizedName(it)
            assertThat(normalizedName(normalized)).describedAs(it).isEqualTo(normalized)
        }
    }

    // ---------- No Abweichung ----------

    @Test
    fun `upper and lower case and further spaces are no Abweichung`() {
        val known = student("Maria Luisa", "van den Berg")

        assertThat(namesMatch("maria luisa", "VAN DEN BERG", known)).isTrue()
        assertThat(namesMatch("  Maria   Luisa ", " van  den\u00a0Berg  ", known)).isTrue()
        assertThat(namesMatch("MARIA LUISA", "Van Den Berg", known)).isTrue()
    }

    @Test
    fun `a hyphen for a space or nothing between the parts is no Abweichung`() {
        val hyphens = student("Karl-Heinz", "Schmidt-Schulz")
        val spaces = student("Maria Luisa", "van den Berg")

        assertThat(namesMatch("Karl Heinz", "Schmidt Schulz", hyphens)).isTrue()
        assertThat(namesMatch("Karlheinz", "Schmidtschulz", hyphens)).isTrue()
        assertThat(namesMatch("Maria-Luisa", "van-den-Berg", spaces)).isTrue()
        assertThat(namesMatch("Marialuisa", "Vandenberg", spaces)).isTrue()
        assertThat(namesMatch("Sean", "OBrien", student("Sean", "O'Brien"))).isTrue()
        assertThat(namesMatch("Sean", "O’Brien", student("Sean", "O'Brien"))).isTrue()
    }

    @Test
    fun `umlauts and accents in another notation are no Abweichung`() {
        val pairs =
            listOf(
                student("Anna", "Müller") to listOf("Mueller", "Muller", "MUELLER", "Mu\u0308ller"),
                student("Anna", "Mueller") to listOf("Müller", "Muller"),
                student("Jörg", "Groß") to listOf("Gross", "GROSS", "Groß"),
                student("Ayşe", "Yıldız") to listOf("Yildiz", "YILDIZ", "Yıldız"),
                student("Paweł", "Kowalski") to listOf("Kowalski"),
                student("René", "Lefèvre") to listOf("Lefevre", "Lefe\u0300vre"),
            )
        val vornamen =
            listOf(
                student("René", "Lefèvre") to listOf("Rene", "RENE", "Rene\u0301"),
                student("Jörg", "Groß") to listOf("Joerg", "Jorg"),
                student("Ayşe", "Yıldız") to listOf("Ayse"),
                student("Paweł", "Kowalski") to listOf("Pawel"),
                student("Chloé", "Dupont-Lang") to listOf("Chloe"),
            )

        pairs.forEach { (known, nachnamen) ->
            nachnamen.forEach {
                assertThat(namesMatch(known.vorname, it, known)).describedAs(it).isTrue()
            }
        }
        vornamen.forEach { (known, notations) ->
            notations.forEach {
                assertThat(namesMatch(it, known.nachname, known)).describedAs(it).isTrue()
            }
        }
    }

    @Test
    fun `a part of the Vornamen is no Abweichung if at least one is the same`() {
        val three = student("Felix Johannes Maximilian", "Becker")
        val one = student("Anna", "Müller")

        // The file has fewer Vornamen than the Benutzerverzeichnis.
        assertThat(namesMatch("Felix", "Becker", three)).isTrue()
        assertThat(namesMatch("Maximilian", "Becker", three)).isTrue()
        assertThat(namesMatch("Johannes Felix", "Becker", three)).isTrue()
        assertThat(namesMatch("Karl", "Schmidt-Schulz", student("Karl-Heinz", "Schmidt-Schulz")))
            .isTrue()
        // The file has more of them.
        assertThat(namesMatch("Anna Maria", "Müller", one)).isTrue()
        assertThat(namesMatch("Lena-Anna", "Müller", one)).isTrue()
        // One is the same, the other is not.
        assertThat(namesMatch("Felix Paul", "Becker", three)).isTrue()
    }

    @Test
    fun `Vorname and Nachname in the wrong columns are no Abweichung`() {
        assertThat(namesMatch("Müller", "Anna", student("Anna", "Müller"))).isTrue()
        assertThat(namesMatch("mueller", "ANNA", student("Anna", "Müller"))).isTrue()
        assertThat(namesMatch("Schmidt Schulz", "Karl", student("Karl-Heinz", "Schmidt-Schulz")))
            .isTrue()
        assertThat(namesMatch("van den Berg", "Lars", student("Lars", "van den Berg"))).isTrue()
    }

    @Test
    fun `an abbreviated Vorname is no Abweichung`() {
        val karlHeinz = student("Karl-Heinz", "Schmidt-Schulz")

        assertThat(namesMatch("A.", "Müller", student("Anna", "Müller"))).isTrue()
        assertThat(namesMatch("a", "Müller", student("Anna", "Müller"))).isTrue()
        assertThat(namesMatch("K.-H.", "Schmidt-Schulz", karlHeinz)).isTrue()
        assertThat(namesMatch("K.H.", "Schmidt-Schulz", karlHeinz)).isTrue()
        assertThat(namesMatch("K. H.", "Schmidt-Schulz", karlHeinz)).isTrue()
        assertThat(namesMatch("H.", "Schmidt-Schulz", karlHeinz)).isTrue()
        assertThat(namesMatch("Chr.", "Kaiser", student("Christian", "Kaiser"))).isTrue()
        assertThat(namesMatch("J.", "Groß", student("Jörg", "Groß"))).isTrue()
        assertThat(namesMatch("Jö.", "Groß", student("Jörg", "Groß"))).isTrue()
        assertThat(namesMatch("Joe.", "Groß", student("Jörg", "Groß"))).isTrue()
        // With one Vorname in full and one abbreviated, and in the wrong columns.
        assertThat(namesMatch("Anna M.", "Weber", student("Maria Luisa", "Weber"))).isTrue()
        assertThat(namesMatch("Weber", "M. L.", student("Maria Luisa", "Weber"))).isTrue()
        // The Benutzerverzeichnis may abbreviate as well.
        assertThat(namesMatch("Thi Mai", "Nguyen", student("T. M.", "Nguyen"))).isTrue()
    }

    // ---------- Abweichung ----------

    @Test
    fun `another Nachname is an Abweichung`() {
        assertThat(namesMatch("Emma", "Meier", student("Emma", "Maier"))).isFalse()
        assertThat(namesMatch("Emma", "Maier", student("Emma", "Meier"))).isFalse()
        assertThat(namesMatch("Anna", "Möller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Anna", "Miller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Anna", "Müllers", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Anna", "Vogel", student("Anna", "Müller"))).isFalse()
        // An abbreviation only stands for a Vorname.
        assertThat(namesMatch("Anna", "M.", student("Anna", "Müller"))).isFalse()
    }

    @Test
    fun `entirely different Vornamen are an Abweichung`() {
        assertThat(namesMatch("Hannah", "Müller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Lena Marie", "Weber", student("Maria Luisa", "Weber"))).isFalse()
        assertThat(namesMatch("Ann", "Müller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Annamaria", "Müller", student("Anna", "Müller"))).isFalse()
        // Both names belong to somebody else.
        assertThat(namesMatch("David", "Kaiser", student("Anna", "Müller"))).isFalse()
    }

    @Test
    fun `a part of a double surname is an Abweichung`() {
        val karlHeinz = student("Karl-Heinz", "Schmidt-Schulz")

        assertThat(namesMatch("Karl-Heinz", "Schmidt", karlHeinz)).isFalse()
        assertThat(namesMatch("Karl-Heinz", "Schulz", karlHeinz)).isFalse()
        assertThat(namesMatch("Lars", "Berg", student("Lars", "van den Berg"))).isFalse()
        assertThat(namesMatch("Lars", "van den Berg", student("Lars", "Berg"))).isFalse()
        assertThat(namesMatch("Chloé", "Dupont", student("Chloé", "Dupont-Lang"))).isFalse()
    }

    @Test
    fun `an abbreviation that does not fit is an Abweichung, and so is one without a dot`() {
        assertThat(namesMatch("B.", "Müller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("An.", "Müller", student("Anna", "Müller"))).isTrue()
        assertThat(namesMatch("Am.", "Müller", student("Anna", "Müller"))).isFalse()
        assertThat(namesMatch("Alex", "Kaiser", student("Alexander", "Kaiser"))).isFalse()
        assertThat(namesMatch("Alex.", "Kaiser", student("Alexander", "Kaiser"))).isTrue()
        assertThat(namesMatch("Chr", "Kaiser", student("Christian", "Kaiser"))).isFalse()
        // The dot belongs to the part before it only.
        assertThat(namesMatch("Al Ex.", "Kaiser", student("Alexander", "Kaiser"))).isFalse()
    }

    @Test
    fun `a name without letters fits nothing`() {
        val known = student("Anna", "Müller")

        assertThat(namesMatch("Anna", "-", known)).isFalse()
        assertThat(namesMatch("?", "Müller", known)).isFalse()
        assertThat(namesMatch("...", "---", known)).isFalse()
        assertThat(namesMatch("", "", known)).isFalse()
        assertThat(namesMatch(".", "Anna Müller", known)).isFalse()
        assertThat(namesMatch("-", "-", student("-", "-"))).isFalse()
    }

    private fun namesMatch(
        vorname: String,
        nachname: String,
        known: Benutzer,
    ) = namesMatch(PersonName(vorname, nachname), known.name)

    private fun student(
        vorname: String,
        nachname: String,
    ) = Benutzer(
        kennung("student"),
        vorname,
        nachname,
        BenutzerRolle.Student(matrikelnummer("100001"), null),
    )
}
