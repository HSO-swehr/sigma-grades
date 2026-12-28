package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.extension
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText

/** Pico CSS 2.1.1 as published on npm: `css/pico.min.css` of the package `@picocss/pico`. */
private const val PICO = "fbc9a63fc9fc9f72d12fd7fc9806e11fa9f77ae4f9cad146b27003a1119ba3db"

/** htmx 2.0.11 as published on npm: `dist/htmx.min.js` of the package `htmx.org`. */
private const val HTMX = "d6fdc75f204e6bdefa99b69bf1e6d4ac69b8a364f77929f45c13476b4000f717"

/** The files for the look and the scripts of the pages (user stories U14 and U33). */
class AssetsTest {
    private val directory = Path.of("src/main/resources/static/assets")
    private val css = directory.resolve("sigma.css").readText()
    private val statements = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")

    /** Everything after the line that loads Pico. */
    private val withoutComments = statements.substringAfter("$IMPORT\n")

    @Test
    fun `Pico CSS is unchanged and has its licence`() {
        assertThat(sha256("pico.min.css")).isEqualTo(PICO)
        assertThat(directory.resolve("pico-LICENSE.txt").readText())
            .contains("MIT License", "Copyright (c) 2019-2024 Pico")
    }

    @Test
    fun `htmx is unchanged and has its licence`() {
        assertThat(sha256("htmx.min.js")).isEqualTo(HTMX)
        assertThat(directory.resolve("htmx-LICENSE.txt").readText())
            .contains("Zero-Clause BSD", "Permission to use, copy, modify, and/or distribute")
    }

    /** With a link of its own, Pico could apply first and ask for its icons. */
    @Test
    fun `only sigma css loads Pico, before everything else`() {
        assertThat(statements.trim()).startsWith(IMPORT)
        assertThat(Path.of("src/main/jte").listDirectoryEntries()).isNotEmpty().allSatisfy {
            assertThat(it.readText()).doesNotContain("pico")
        }
    }

    @Test
    fun `every colour is named once, in the first block`() {
        val first = withoutComments.substringBefore("}")
        val rest = withoutComments.substringAfter("}")

        val colors = COLOR.findAll(first).map { it.value.lowercase() }.toList()

        assertThat(first.trim()).startsWith(":root[data-theme=\"light\"] {")
        assertThat(colors).contains("#1d4e89").doesNotHaveDuplicates()
        // Every line of the block names one of them.
        assertThat(first.lines().filter { ":" in it }.drop(1)).hasSameSizeAs(colors)
        assertThat(COLOR.findAll(rest).map { it.value }.toList()).isEmpty()
        // Every variable is used.
        val names = Regex("(--[a-z-]+):").findAll(first).map { it.groupValues[1] }
        assertThat(names.toList()).allSatisfy { assertThat(rest).contains("var($it)") }
    }

    @Test
    fun `there is no data address and no font file`() {
        assertThat(withoutComments).doesNotContain("data:", "@font-face", "@import", "http")
        assertThat(directory.listDirectoryEntries().map { it.extension }.toSet())
            .containsExactlyInAnyOrder("css", "js", "svg", "txt", "xlsx")
    }

    @Test
    fun `sigma replaces every icon of Pico`() {
        val pico = directory.resolve("pico.min.css").readText()

        val icons = Regex("(--pico-icon-[a-z]+):url\\(").findAll(pico).map { it.groupValues[1] }

        assertThat(icons.toSet()).hasSize(10).allSatisfy {
            assertThat(withoutComments).containsPattern("$it: (none|url\\(\"/assets/[a-z]+\\.svg)")
        }
        val files = Regex("url\\(\"/assets/([a-z]+\\.svg)\"\\)").findAll(withoutComments)
        assertThat(files.toList()).hasSize(4).allSatisfy {
            assertThat(directory.resolve(it.groupValues[1])).exists()
        }
    }

    private fun sha256(file: String): String {
        val content = directory.resolve(file).readBytes()
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content))
    }

    private companion object {
        const val IMPORT = "@import url(\"/assets/pico.min.css\");"

        /** Hexadecimal, as a function or by name. */
        val COLOR =
            Regex(
                "#[0-9a-f]{3,8}\\b|\\b(rgb|hsl|hwb|lab|lch|oklab|oklch|color|color-mix)a?\\(|" +
                    "(?<!-)\\b(white|black|red|green|blue|yellow|gr[ae]y|orange|navy)\\b(?!-)",
                RegexOption.IGNORE_CASE,
            )
    }
}
