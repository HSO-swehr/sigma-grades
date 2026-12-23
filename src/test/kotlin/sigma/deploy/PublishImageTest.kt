package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.io.path.writeText

class PublishImageTest {
    private val bin = Files.createTempDirectory(Path.of("/tmp"), "sigma-publish-")
    private val pushes = bin.resolve("pushes").apply { writeText("") }

    @AfterEach
    fun close() {
        bin.toFile().deleteRecursively()
    }

    @ParameterizedTest
    @ValueSource(strings = ["ahead", "identical", "diverged"])
    fun `moves the tag main to the new commit`(relation: String) {
        assertThat(publish(pull = "true", compare = "echo $relation")).isZero()
        assertThat(pushes.readLines()).containsExactly("push sigma:$SECOND", "push sigma:main")
    }

    @Test
    fun `never moves the tag main back to an older commit`() {
        assertThat(publish(pull = "true", compare = "echo behind")).isZero()
        assertThat(pushes.readLines()).containsExactly("push sigma:$SECOND")
    }

    @Test
    fun `creates the tag main for the first image`() {
        val pull = "echo 'manifest unknown' >&2; exit 1"
        assertThat(publish(pull, compare = "exit 1")).isZero()
        assertThat(pushes.readLines()).containsExactly("push sigma:$SECOND", "push sigma:main")
    }

    @Test
    fun `does not move the tag main if the published commit is unknown`() {
        val pull = "echo 'connection refused' >&2; exit 1"
        assertThat(publish(pull, compare = "exit 1")).isNotZero()
        assertThat(publish(pull = "true", compare = "exit 1")).isNotZero()
        assertThat(pushes.readLines()).doesNotContain("push sigma:main")
    }

    private fun publish(
        pull: String,
        compare: String,
    ): Int {
        command(
            "docker",
            """
            case "$1" in
                push) echo "$*" >> '$pushes' ;;
                pull) $pull ;;
                image) echo $FIRST ;;
            esac
            """.trimIndent(),
        )
        command("gh", "[ \"$2\" = repos/o/r/compare/$FIRST...$SECOND ] || exit 1\n$compare")
        return ProcessBuilder("tools/publish-image", "sigma", SECOND)
            .inheritIO()
            .apply {
                environment()["PATH"] = "$bin:${System.getenv("PATH")}"
                environment()["GITHUB_REPOSITORY"] = "o/r"
            }.start()
            .waitFor()
    }

    private fun command(
        name: String,
        script: String,
    ) = bin.resolve(name).run {
        writeText("#!/bin/bash\n$script\n")
        toFile().setExecutable(true)
    }
}
