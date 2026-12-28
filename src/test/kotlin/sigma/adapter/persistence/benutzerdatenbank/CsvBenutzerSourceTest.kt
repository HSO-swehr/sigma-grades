package sigma.adapter.persistence.benutzerdatenbank

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import sigma.adapter.directory.CsvStudiengangDirectory
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult.Invalid
import sigma.adapter.persistence.benutzerdatenbank.BenutzerSourceResult.Valid
import sigma.domain.Benutzer
import sigma.domain.BenutzerRolle
import sigma.domain.Benutzerkennung
import sigma.domain.Kohorte
import sigma.domain.Matrikelnummer
import sigma.studiengangId

private const val HEADER = "kennung;vorname;nachname;rolle;matrikelnummer;studiengang"

class CsvBenutzerSourceTest {
    private val studiengaenge =
        CsvStudiengangDirectory { "id;name\nAI;A\nWIN;W\nMB;M\nX-2b;X".byteInputStream() }

    // ---------- Valid files ----------

    @Test
    fun `reads all columns`() {
        val benutzer =
            readValid(
                HEADER,
                "vbeispiel;Vera;Beispiel;student;123456;AI3",
                "pmuster;Paul;Müster;pruefer;;",
                "amt;Anton;Amtmann;pruefungsamt;;",
                "nora;Nora;Niemand;;;",
            )

        assertThat(benutzer).containsExactly(
            benutzer("vbeispiel", "Vera", "Beispiel", student("123456", "AI", 3)),
            benutzer("pmuster", "Paul", "Müster", BenutzerRolle.Pruefer),
            benutzer("amt", "Anton", "Amtmann", BenutzerRolle.Pruefungsamt),
            benutzer("nora", "Nora", "Niemand", null),
        )
    }

    @Test
    fun `ignores a byte order mark, line breaks of Windows and empty lines`() {
        val text = "\uFEFF$HEADER\r\n\r\nnora;Nora;Niemand;;;\r\n\r\n"

        assertThat(read(text.toByteArray()))
            .isEqualTo(Valid(listOf(benutzer("nora", "Nora", "Niemand", null))))
    }

    @Test
    fun `finds the columns by name and does not need the Studiengang`() {
        assertThat(
            readValid(
                "matrikelnummer;rolle;nachname;vorname;kennung",
                "7;student;Beispiel;Vera;vb",
            ),
        ).containsExactly(benutzer("vb", "Vera", "Beispiel", student("7")))
    }

    @Test
    fun `removes spaces around values and converts the Kennung to lower case`() {
        assertThat(readValid(HEADER, " VBeispiel ; Vera ; Beispiel ; student ; 123456 ; "))
            .containsExactly(
                benutzer("vbeispiel", "Vera", "Beispiel", student("123456")),
            )
    }

    @Test
    fun `quotes may contain semicolons and quotes`() {
        assertThat(readValid(HEADER, "nora;\"Nora \"\"No\"\"\";\"Nie;mand\";;;").single())
            .isEqualTo(benutzer("nora", "Nora \"No\"", "Nie;mand", null))
    }

    @ParameterizedTest
    @CsvSource(
        "AI3, AI, 3",
        "WIN7, WIN, 7",
        "MB12, MB, 12",
        "AI, AI,",
        "X-2b4, X-2b, 4",
        "AI 3, AI, 3",
    )
    fun `separates the Studiengang from the Fachsemester`(
        text: String,
        id: String,
        fachsemester: Int?,
    ) {
        assertThat(readValid(HEADER, "vb;Vera;Beispiel;student;1;$text").single().rolle)
            .isEqualTo(student("1", id, fachsemester))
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
            "vb;Vera;Beispiel;admin;;   | rolle: is unknown",
            "vb;Vera;Beispiel;Student;; | rolle: is unknown",
            "vb;Vera;Beispiel;admin;12345;AI3 | rolle: is unknown",
            "vb;Vera;Beispiel;pruefer,pruefungsamt;; | rolle: contains several Rollen",
            "vb;Vera;Beispiel;student,pruefer;12345;AI3 " +
                "| rolle: contains several Rollen",
            "vb;Vera;Beispiel;student;; | matrikelnummer: is missing for a student",
            "vb;Vera;Beispiel;pruefer;12345; | matrikelnummer: is only allowed for a student",
            "vb;Vera;Beispiel;;12345;   | matrikelnummer: is only allowed for a student",
            "vb;Vera;Beispiel;pruefer;;AI3 | studiengang: is only allowed for a student",
            "vb;Vera;Beispiel;pruefungsamt;;AI3 " +
                "| studiengang: is only allowed for a student",
            "vb;Vera;Beispiel;;;AI3 | studiengang: is only allowed for a student",
            "vb;Vera;Beispiel;student;1;3 " +
                "| studiengang: must be a known ID, optionally with a Fachsemester",
            "vb;Vera;Beispiel;student;1;AIX3 " +
                "| studiengang: must be a known ID, optionally with a Fachsemester",
            "vb;Vera;Beispiel;student;1;ai " +
                "| studiengang: must be a known ID, optionally with a Fachsemester",
            "vb;Vera;Beispiel;student;1;AI0 " +
                "| studiengang: must be a known ID, optionally with a Fachsemester",
            "vb;Vera;Beispiel;student;1;AI123 " +
                "| studiengang: must be a known ID, optionally with a Fachsemester",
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
        assertThat(errors(HEADER, "vb;\"Ve\nra\";\"Bei\u0000spiel\";student;1;\"a\tb\""))
            .containsExactly(
                "Line 3, vorname: contains control characters",
                "Line 3, nachname: contains control characters",
                "Line 3, studiengang: must be a known ID, optionally with a Fachsemester",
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
            "Line 5, studiengang: must be a known ID, optionally with a Fachsemester",
            "Line 5, rolle: is unknown",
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
        assertThat(errors("kennung;vorname;vorname;Geheim;rolle", "a;b;c;d;e"))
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

    private fun readValid(vararg lines: String): List<Benutzer> {
        val result = read(lines.joinToString("\n").toByteArray())
        return (result as? Valid)?.benutzer ?: throw AssertionError(result)
    }

    private fun errors(vararg lines: String): List<String> {
        val result = read(lines.joinToString("\n").toByteArray())
        return (result as? Invalid)?.errors ?: throw AssertionError(result)
    }

    private fun read(bytes: ByteArray): BenutzerSourceResult =
        CsvBenutzerSource(studiengaenge) { bytes.inputStream() }.read()

    private fun benutzer(
        kennung: String,
        vorname: String,
        nachname: String,
        rolle: BenutzerRolle?,
    ) = Benutzer(Benutzerkennung.of(kennung)!!, vorname, nachname, rolle)

    private fun student(
        matrikelnummer: String,
        studiengang: String? = null,
        fachsemester: Int? = null,
    ) = BenutzerRolle.Student(
        Matrikelnummer.of(matrikelnummer)!!,
        studiengang?.let { Kohorte(studiengangId(it), fachsemester) },
    )
}
