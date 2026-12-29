package sigma.deploy

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

const val FIRST = "1111111111111111111111111111111111111111"
const val SECOND = "2222222222222222222222222222222222222222"

const val THIRD = "3333333333333333333333333333333333333333"

/** The answers to the questions of setup. */
const val SETUP_INPUT = "sigma.example.org\ntest\n2026-WS\n"

/**
 * A checkout of the repository with an installation in deploy/, and with simulated `docker` and
 * `git` that record their calls. The registry offers the version [newest].
 */
class TestInstallation : AutoCloseable {
    private val root = Files.createTempDirectory(Path.of("/tmp"), "sigma-deploy-")
    private val bin = root.resolve("bin").createDirectories()
    private val calls = root.resolve("calls")
    private val log = root.resolve("log").apply { writeText("") }
    private val failure = root.resolve("failure")
    private val checkout = root.resolve("sigma")
    val directory: Path = checkout.resolve("deploy")

    /** What the checkout contains after switching to another commit. */
    val scriptsOnGitHub: Path = root.resolve("github/deploy")

    /** The simulated programs. */
    val docker: Path = bin.resolve("docker")

    val settings: Path = directory.resolve("settings.env")
    val page: Path = directory.resolve("state/deployment/index.html")

    /** The file that the last update of the Benutzerdatenbank has passed to the container. */
    val imported: Path = root.resolve("imported")

    var newest: String
        get() = root.resolve("newest").readText()
        set(value) = root.resolve("newest").writeText(value)

    /** A commit that is not on the branch main on GitHub. */
    var unpushed: String
        get() = root.resolve("unpushed").readText()
        set(value) = root.resolve("unpushed").writeText(value)

    init {
        listOf(checkout, root.resolve("github")).forEach {
            it.resolve("docker").createDirectories()
            // Like git, cp keeps the permissions of the scripts.
            val copy = ProcessBuilder("cp", "-R", "deploy", "$it/deploy").inheritIO().start()
            check(copy.waitFor() == 0) { "cp failed" }
            Path.of("docker/versions.env").copyTo(it.resolve("docker/versions.env"))
        }
        command("docker", DOCKER)
        command("git", GIT)
        calls.writeText("")
        newest = FIRST
        unpushed = ""
    }

    /** Replaces a program that the scripts call. */
    fun command(
        name: String,
        script: String,
    ) {
        val file = bin.resolve(name)
        file.writeText("#!/bin/bash\nroot='$root'\n$script\n")
        file.toFile().setExecutable(true)
    }

    /** Lets all calls of docker and git fail that match the regular expression. */
    fun failAt(call: String?) {
        if (call == null) failure.deleteIfExists() else failure.writeText(call)
    }

    fun start(
        script: String,
        vararg arguments: String,
        input: String = "",
    ): Process {
        // A file, because a script may end before it has read the input.
        val file = Files.createTempFile(root, "input", null).apply { writeText(input) }
        return processBuilder(directory.resolve(script).toString(), *arguments)
            .redirectInput(file.toFile())
            .start()
    }

    fun run(
        script: String,
        vararg arguments: String,
        input: String = "",
    ): Int = start(script, *arguments, input = input).waitFor()

    fun setUp() = check(run("setup", input = SETUP_INPUT) == 0) { "setup failed" }

    /** The calls of docker and git since the last time. */
    fun calls(): List<String> = calls.readLines().also { calls.writeText("") }

    fun state(name: String): String? =
        directory
            .resolve("state/$name")
            .takeIf { it.exists() }
            ?.readText()
            ?.trim()

    val output: String get() = log.readText()

    private fun processBuilder(vararg command: String): ProcessBuilder =
        ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
            .apply {
                environment()["PATH"] = "$bin:${System.getenv("PATH")}"
                environment()["SIGMA_START_ATTEMPTS"] = "1"
            }

    /** Prints the output of the scripts, so that it is part of the test report. */
    override fun close() {
        println(output)
        root.toFile().deleteRecursively()
    }

    private companion object {
        /**
         * `running` contains the commit that the simulated application shows, `passwords` the
         * passwords that the simulated database knows. As in reality, they do not follow the
         * settings on their own.
         *
         * `latest` contains the commit to which the tag latest pointed when it was last pulled.
         */
        const val DOCKER = $$"""
if [ "$1" = compose ]; then
    shift
    while [[ "${1:-}" = --* ]]; do shift 2; done
    set -- compose "$@"
fi
echo "$*" >> "$root/calls"
if [ -f "$root/failure" ] && [[ "$*" =~ $(cat "$root/failure") ]]; then exit 1; fi
passwords() { grep PASSWORD "$root/sigma/deploy/settings.env"; }
case "$*" in
    "compose up"*" db") [ -f "$root/passwords" ] || passwords > "$root/passwords" ;;
    "compose exec -T db psql"*) passwords > "$root/passwords" ;;
    "compose run"*|"compose up"*" app")
        if [ "$(passwords)" != "$(cat "$root/passwords")" ]; then
            echo "password authentication failed" >&2
            exit 1
        fi ;;
esac
case "$*" in
    "pull --quiet skogsbaer/sigma:latest") cp "$root/newest" "$root/latest" ;;
    "image inspect"*" skogsbaer/sigma:latest") cat "$root/latest" ;;
    "image ls"*)
        for tag in latest 1111111111111111111111111111111111111111 \
            2222222222222222222222222222222222222222 3333333333333333333333333333333333333333; do
            echo "skogsbaer/sigma:$tag"
        done ;;
    "compose run"*update-benutzerdatenbank) cp -p "${7%%:*}" "$root/imported" ;;
    "compose stop app") sleep 0.3; rm -f "$root/running" ;;
    "compose up --detach --no-deps app") echo "$SIGMA_COMMIT" > "$root/running" ;;
    "compose exec -T web "*wget*)
        [ ! -f "$root/running" ] || echo "<p>Version: $(head -c 7 "$root/running")</p>" ;;
esac
"""

        /** Simulated, because the image of the CI does not contain git. */
        const val GIT = $$"""
[ "$1 $2" = "-C $root/sigma/deploy" ] || exit 1
shift 2
echo "git $*" >> "$root/calls"
if [ -f "$root/failure" ] && [[ "git $*" =~ $(cat "$root/failure") ]]; then exit 1; fi
case "$*" in
    "merge-base --is-ancestor "*" origin/main") [ "$3" != "$(cat "$root/unpushed")" ] ;;
    "checkout "*) cp -a --remove-destination "$root/github/." "$root/sigma/" ;;
esac
"""
    }
}
