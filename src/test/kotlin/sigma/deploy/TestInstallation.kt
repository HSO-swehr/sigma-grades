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
 * The scripts of deploy/ in a directory of their own, with a simulated `docker` that records its
 * calls. The registry offers the version [newest].
 */
class TestInstallation : AutoCloseable {
    private val root = Files.createTempDirectory(Path.of("/tmp"), "sigma-deploy-")
    private val bin = root.resolve("bin").createDirectories()
    private val calls = root.resolve("calls")
    private val log = root.resolve("log").apply { writeText("") }
    private val failure = root.resolve("failure")
    val directory: Path = root.resolve("sigma")
    val units: Path = root.resolve("units").createDirectories()

    /** What the image contains in /app/deploy. */
    val scriptsInImage: Path = root.resolve("image")

    val settings: Path = directory.resolve("settings.env")
    val page: Path = directory.resolve("state/deployment/index.html")

    /** The file that the last update of the Benutzerdatenbank has passed to the container. */
    val imported: Path = root.resolve("imported")

    var newest: String
        get() = root.resolve("newest").readText()
        set(value) = root.resolve("newest").writeText(value)

    init {
        listOf(directory, scriptsInImage).forEach {
            // Like an image, cp keeps the permissions of the scripts.
            val copy = ProcessBuilder("cp", "-R", "deploy", it.toString()).inheritIO().start()
            check(copy.waitFor() == 0) { "cp failed" }
            Path.of("docker/versions.env").copyTo(it.resolve("versions.env"))
        }
        command("docker", DOCKER)
        command("systemctl", "exit 1")
        calls.writeText("")
        newest = FIRST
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

    /** Lets all calls of docker fail that match the regular expression. */
    fun failAt(call: String?) {
        if (call == null) failure.deleteIfExists() else failure.writeText(call)
    }

    fun start(
        script: String,
        vararg arguments: String,
        input: String = "",
    ): Process =
        ProcessBuilder(directory.resolve(script).toString(), *arguments)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
            .apply {
                environment()["PATH"] = "$bin:${System.getenv("PATH")}"
                environment()["SIGMA_SYSTEMD_DIR"] = units.toString()
                environment()["SIGMA_START_ATTEMPTS"] = "1"
            }.start()
            .also { process -> process.outputWriter().use { it.write(input) } }

    fun run(
        script: String,
        vararg arguments: String,
        input: String = "",
    ): Int = start(script, *arguments, input = input).waitFor()

    fun setUp() = check(run("setup", input = SETUP_INPUT) == 0) { "setup failed" }

    /** The calls of docker since the last time. */
    fun calls(): List<String> = calls.readLines().also { calls.writeText("") }

    fun state(name: String): String? =
        directory
            .resolve("state/$name")
            .takeIf { it.exists() }
            ?.readText()
            ?.trim()

    val output: String get() = log.readText()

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
         */
        const val DOCKER = $$"""
if [ "$1" = compose ]; then
    shift
    while [[ "${1:-}" = --* ]]; do shift 2; done
    set -- compose "$@"
fi
echo "$*" >> "$root/calls"
if [ -f "$root/failure" ] && [[ "$*" =~ $(cat "$root/failure") ]]; then exit 1; fi
passwords() { grep PASSWORD "$root/sigma/settings.env"; }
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
    "image inspect"*) cat "$root/newest" ;;
    "create "*) echo container ;;
    "cp "*) cp -r "$root/image/." "$3" ;;
    "image ls"*)
        for tag in main 1111111111111111111111111111111111111111 \
            2222222222222222222222222222222222222222 3333333333333333333333333333333333333333; do
            echo "ghcr.io/hso-swehr/sigma:$tag"
        done ;;
    "compose run"*update-benutzerdatenbank) cp -p "${7%%:*}" "$root/imported" ;;
    "compose stop app") sleep 0.3; rm -f "$root/running" ;;
    "compose up --detach --no-deps app") echo "$SIGMA_COMMIT" > "$root/running" ;;
    "compose exec -T web wget"*)
        [ ! -f "$root/running" ] || echo "<p>Version: $(head -c 7 "$root/running")</p>" ;;
esac
"""
    }
}
