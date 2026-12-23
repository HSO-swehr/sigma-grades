package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.io.path.writeText

/**
 * The run belongs to the commit FIRST. Since then, SECOND and THIRD have been pushed to main, which
 * git only knows after fetching.
 */
class MoveMainTagTest {
    private val bin = Files.createTempDirectory(Path.of("/tmp"), "sigma-main-tag-")
    private val changes = bin.resolve("changes").apply { writeText("") }

    @AfterEach
    fun close() {
        bin.toFile().deleteRecursively()
    }

    @Test
    fun `moves the tag to the newest commit even if older images are published later`() {
        assertThat(moveMainTag(THIRD, SECOND, FIRST)).isZero()
        assertThat(changes.readLines())
            .containsExactly("tag sigma:$THIRD sigma:main", "push sigma:main")
    }

    @Test
    fun `skips commits without an image`() {
        assertThat(moveMainTag(SECOND, FIRST)).isZero()
        assertThat(changes.readLines())
            .containsExactly("tag sigma:$SECOND sigma:main", "push sigma:main")
    }

    @Test
    fun `finds the newest image even if many commits without an image follow`() {
        val later = List(150) { "%040x".format(it) }
        assertThat(moveMainTag(FIRST, history = later + FIRST)).isZero()
        assertThat(changes.readLines())
            .containsExactly("tag sigma:$FIRST sigma:main", "push sigma:main")
    }

    @Test
    fun `does not move the tag if no commit has an image`() {
        assertThat(moveMainTag()).isNotZero()
        assertThat(changes.readLines()).isEmpty()
    }

    @Test
    fun `does not fall back to an older commit if the registry fails`() {
        assertThat(moveMainTag(SECOND, error = "connection refused")).isNotZero()
        assertThat(changes.readLines()).isEmpty()
    }

    private fun moveMainTag(
        vararg published: String,
        error: String = "manifest unknown",
        history: List<String> = listOf(THIRD, SECOND, FIRST),
    ): Int {
        command(
            "git",
            """
            if [ "$1" = fetch ]; then
                touch '$bin/fetched'
            elif [ -e '$bin/fetched' ] && [[ "$*" = "rev-list "*origin/main ]]; then
                limit="$(sed -n 's/.*--max-count=\([0-9]*\).*/\1/p' <<< "$*")"
                echo '${history.joinToString(" ")}' | tr ' ' '\n' | head -n "${'$'}{limit:-1000}"
            else
                echo $FIRST
            fi
            """.trimIndent(),
        )
        command(
            "docker",
            """
            if [ "$1" = pull ]; then
                [[ " ${published.joinToString(" ")} " = *" ${'$'}{3#sigma:} "* ]] && exit
                echo '$error' >&2
                exit 1
            fi
            echo "$*" >> '$changes'
            """.trimIndent(),
        )
        return ProcessBuilder("tools/move-main-tag", "sigma")
            .inheritIO()
            .apply { environment()["PATH"] = "$bin:${System.getenv("PATH")}" }
            .start()
            .waitFor()
    }

    private fun command(
        name: String,
        script: String,
    ) {
        val file = bin.resolve(name)
        file.writeText("#!/bin/bash\n$script\n")
        file.toFile().setExecutable(true)
    }
}
