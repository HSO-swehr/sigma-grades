package sigma.adapter.directory

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.domain.Benutzerkennung
import sigma.domain.Matrikelnummer
import sigma.domain.Person
import sigma.domain.PersonSourceResult
import sigma.domain.PersonSourceResult.Invalid
import sigma.domain.PersonSourceResult.Valid
import sigma.domain.Rolle

private const val HEADER = "kennung;vorname;nachname;rollen;matrikelnummer;studiengang"

class CsvPersonSourceTest {
    // ---------- Valid files ----------

    @Test
    fun `reads all columns`() {
        val people =
            people(
                HEADER,
                "vbeispiel;Vera;Beispiel;student;123456;Informatik",
                "pmuster;Paul;Müster;pruefer,pruefungsamt;;",
                "nora;Nora;Niemand;;;",
            )

        assertThat(people).containsExactly(
            person("vbeispiel", "Vera", "Beispiel", setOf(Rolle.STUDENT), "123456", "Informatik"),
            person("pmuster", "Paul", "Müster", setOf(Rolle.PRUEFER, Rolle.PRUEFUNGSAMT)),
            person("nora", "Nora", "Niemand", emptySet()),
        )
    }

    @Test
    fun `ignores a byte order mark, line breaks of Windows and empty lines`() {
        val text = "\uFEFF$HEADER\r\n\r\nnora;Nora;Niemand;;;\r\n\r\n"

        assertThat(read(text.toByteArray()))
            .isEqualTo(Valid(listOf(person("nora", "Nora", "Niemand", emptySet()))))
    }

    @Test
    fun `finds the columns by name and does not need the Studiengang`() {
        assertThat(
            people("matrikelnummer;rollen;nachname;vorname;kennung", "7;student;Beispiel;Vera;vb"),
        ).containsExactly(person("vb", "Vera", "Beispiel", setOf(Rolle.STUDENT), "7"))
    }

    @Test
    fun `removes spaces around values and converts the Kennung to lower case`() {
        assertThat(people(HEADER, " VBeispiel ; Vera ; Beispiel ; student , pruefer ; 123456 ; "))
            .containsExactly(
                person(
                    "vbeispiel",
                    "Vera",
                    "Beispiel",
                    setOf(Rolle.STUDENT, Rolle.PRUEFER),
                    "123456",
                ),
            )
    }

    @Test
    fun `quotes may contain semicolons and quotes`() {
        assertThat(people(HEADER, "nora;\"Nora \"\"No\"\"\";\"Nie;mand\";;;").single())
            .isEqualTo(person("nora", "Nora \"No\"", "Nie;mand", emptySet()))
    }

    // ---------- Rejected lines ----------

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            ";Vera;Beispiel;;;          | kennung: is empty",
            "a b;Vera;Beispiel;;;       | kennung: is invalid",
            "vb;;Beispiel;;;            | vorname: is empty",
            "vb;Vera;' ';;;             | nachname: is empty",
            "vb;Vera;Beispiel;admin;;   | rollen: contains an unknown Rolle",
            "vb;Vera;Beispiel;Student;; | rollen: contains an unknown Rolle",
            "vb;Vera;Beispiel;pruefer,;;| rollen: contains an unknown Rolle",
            "vb;Vera;Beispiel;student;; | matrikelnummer: is missing for a student",
            "vb;Vera;Beispiel;pruefer;12345; | matrikelnummer: is only allowed for a student",
            "vb;Vera;Beispiel;;12345;   | matrikelnummer: is only allowed for a student",
            "vb;Vera;Beispiel;student;012345; " +
                "| matrikelnummer: must consist of digits without a leading zero",
            "vb;Vera;Beispiel;student;12a; " +
                "| matrikelnummer: must consist of digits without a leading zero",
        ],
        quoteCharacter = '"',
    )
    fun `rejects invalid values`(
        line: String,
        error: String,
    ) {
        assertThat(errors(HEADER, "nora;Nora;Niemand;;;", line.replace("' '", " ")))
            .containsExactly("Line 3, $error")
    }

    @Test
    fun `rejects control characters`() {
        assertThat(errors(HEADER, "vb;\"Ve\nra\";\"Bei\u0000spiel\";;;\"a\tb\""))
            .containsExactly(
                "Line 3, vorname: contains control characters",
                "Line 3, nachname: contains control characters",
                "Line 3, studiengang: contains control characters",
            )
    }

    @Test
    fun `rejects duplicate Kennungen and Matrikelnummern in any notation`() {
        assertThat(
            errors(
                HEADER,
                "vb;Vera;Beispiel;student;123456;",
                "nora;Nora;Niemand;;;",
                "VB ;Viktor;Beispiel;student; 123456 ;",
            ),
        ).containsExactly(
            "Line 4, kennung: is the same as in line 2",
            "Line 4, matrikelnummer: is the same as in line 2",
        )
    }

    @Test
    fun `rejects duplicate Kennungen whose lower case depends on the position of a letter`() {
        assertThat(errors(HEADER, "ΟΣ;Vera;Beispiel;;;", "οσ;Nora;Niemand;;;"))
            .containsExactly("Line 3, kennung: is the same as in line 2")
    }

    @Test
    fun `rejects a wrong number of fields`() {
        assertThat(errors(HEADER, "vb;Vera;Beispiel;;", "nora;Nora;Niemand;;;;"))
            .containsExactly(
                "Line 2: 5 instead of 6 fields",
                "Line 3: 7 instead of 6 fields",
            )
    }

    @Test
    fun `reports all errors at once, with line numbers and without the values`() {
        val errors =
            errors(
                HEADER,
                "geheim1;;Geheim;student;0999;",
                "",
                "ok;Olga;Korrekt;;;",
                "geheim 2;Geheim;;geheim;999;Geheim",
                "geheim3;Geheim",
            )

        assertThat(errors).containsExactly(
            "Line 2, vorname: is empty",
            "Line 2, matrikelnummer: must consist of digits without a leading zero",
            "Line 5, kennung: is invalid",
            "Line 5, nachname: is empty",
            "Line 5, rollen: contains an unknown Rolle",
            "Line 6: 2 instead of 6 fields",
        )
        assertThat(errors).noneMatch { "geheim" in it.lowercase() || "999" in it }
    }

    // ---------- Rejected files ----------

    @Test
    fun `rejects other encodings`() {
        val bytes = "$HEADER\nvb;Vera;Müller;;;\n".toByteArray(Charsets.ISO_8859_1)

        assertThat(read(bytes)).isEqualTo(Invalid(listOf("The file is not encoded in UTF-8")))
    }

    @Test
    fun `rejects missing, duplicate and unknown columns`() {
        assertThat(errors("kennung;vorname;vorname;Geheim;rollen", "a;b;c;d;e"))
            .containsExactly(
                "The name of column 4 is unknown",
                "The column vorname exists more than once",
                "The column nachname is missing",
                "The column matrikelnummer is missing",
            )
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "\uFEFF", "\n\n"])
    fun `rejects an empty file`(text: String) {
        assertThat(errors(text)).containsExactly("The file is empty")
    }

    @Test
    fun `rejects a file without people`() {
        assertThat(errors(HEADER)).containsExactly("The file contains no people")
    }

    @ParameterizedTest
    @ValueSource(strings = ["vb;\"Geheim\"x;Beispiel;;;", "vb;\"Geheim;Beispiel;;;"])
    fun `rejects invalid quotes and still checks the lines before`(line: String) {
        assertThat(errors(HEADER, "nora;;Niemand;;;", line, "vb;;;;;"))
            .containsExactly(
                "Line 2, vorname: is empty",
                "Invalid quotes after line 2, the rest was not checked",
            )
    }

    private fun people(vararg lines: String): List<Person> {
        val result = read(lines.joinToString("\n").toByteArray())
        return (result as? Valid)?.people ?: throw AssertionError(result)
    }

    private fun errors(vararg lines: String): List<String> {
        val result = read(lines.joinToString("\n").toByteArray())
        return (result as? Invalid)?.errors ?: throw AssertionError(result)
    }

    private fun read(bytes: ByteArray): PersonSourceResult =
        CsvPersonSource { bytes.inputStream() }.read()

    private fun person(
        kennung: String,
        vorname: String,
        nachname: String,
        rollen: Set<Rolle>,
        matrikelnummer: String? = null,
        studiengang: String? = null,
    ) = Person(
        Benutzerkennung.of(kennung)!!,
        vorname,
        nachname,
        rollen,
        matrikelnummer?.let(Matrikelnummer::of),
        studiengang,
    )
}
