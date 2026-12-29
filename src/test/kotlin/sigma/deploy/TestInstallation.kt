package sigma.deploy

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

const val FIRST = "1111111111111111111111111111111111111111"
const val SECOND = "2222222222222222222222222222222222222222"

const val THIRD = "3333333333333333333333333333333333333333"

/** The digest of the image that the simulated registry offers for a commit. */
fun digest(commit: String) = "sha256:$commit${"0".repeat(24)}"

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

    /** What all images contain in /app/deploy. */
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

    /** Replaces the installed files by those from before the approval, without the new state. */
    fun installOldFiles() {
        Path.of("src/test/resources/deploy-before-approval").listDirectoryEntries().forEach {
            it.copyTo(directory.resolve(it.name), REPLACE_EXISTING, COPY_ATTRIBUTES)
        }
        listOf("digest", "files").forEach { directory.resolve("state/$it").deleteExisting() }
    }

    /** Lets all calls of docker fail that match the regular expression. */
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

    /** The calls of docker since the last time. */
    fun calls(): List<String> = calls.readLines().also { calls.writeText("") }

    fun state(name: String): String? =
        directory
            .resolve("state/$name")
            .takeIf { it.exists() }
            ?.readText()
            ?.trim()

    val output: String get() = log.readText()

    fun installedFiles(): Map<String, String> = files(directory)

    /** All files for the deployment, with their permissions and content. */
    fun files(directory: Path): Map<String, String> =
        directory
            .listDirectoryEntries()
            .filter { it.isRegularFile() && it != settings }
            .associate {
                val permissions = PosixFilePermissions.toString(it.getPosixFilePermissions())
                it.name to "$permissions ${it.readText()}"
            }

    /**
     * Runs a script in a terminal, as a person does. Calls [beforeAnswer] when the script asks for
     * the confirmation, then gives the [answer].
     */
    fun runInTerminal(
        script: String,
        vararg arguments: String,
        answer: String,
        beforeAnswer: () -> Unit = {},
    ): Int {
        val command = (listOf(directory.resolve(script)) + arguments).joinToString(" ")
        val start = log.readText().length
        val process =
            processBuilder("script", "--quiet", "--return", "--command", command, "/dev/null")
                .start()
        while (process.isAlive && "Enter yes" !in log.readText().substring(start)) {
            Thread.sleep(20)
        }
        if (process.isAlive) {
            beforeAnswer()
            process.outputWriter().use { it.write("$answer\n") }
        }
        return process.waitFor()
    }

    private fun processBuilder(vararg command: String): ProcessBuilder =
        ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
            .apply {
                environment()["PATH"] = "$bin:${System.getenv("PATH")}"
                environment()["SIGMA_SYSTEMD_DIR"] = units.toString()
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
         * `main` contains the commit to which the tag main pointed when it was last pulled.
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
# Prints the commit of an image that is named by the tag main, another tag or a digest.
commit_of() {
    case "$1" in
        *@sha256:*) commit="${1#*@sha256:}"; echo "${commit:0:40}" ;;
        *:main) cat "$root/main" ;;
        *) echo "${1##*:}" ;;
    esac
}
case "$*" in
    "pull --quiet "*:main) cp "$root/newest" "$root/main" ;;
    "image inspect"*RepoDigests*)
        echo "example.org/other@sha256:$(printf '%064d' 0)"
        echo "ghcr.io/hso-swehr/sigma@sha256:$(commit_of "$5")$(printf '%024d' 0)" ;;
    "image inspect"*) commit_of "$5" ;;
    "create "*) echo container ;;
    "cp "*/deploy/.\ *) cp -a "$root/image/." "$3" ;; # only before the approval existed
    "cp "*) cp -a "$root/image" "$3" ;;
    "image ls"*)
        for tag in main 1111111111111111111111111111111111111111 \
            2222222222222222222222222222222222222222 3333333333333333333333333333333333333333; do
            echo "ghcr.io/hso-swehr/sigma:$tag"
        done ;;
    "compose run"*update-benutzerdatenbank) cp -p "${7%%:*}" "$root/imported" ;;
    "compose stop app") sleep 0.3; rm -f "$root/running" ;;
    "compose up --detach --no-deps app") commit_of "@$SIGMA_DIGEST" > "$root/running" ;;
    "compose exec -T web "*wget*)
        [ ! -f "$root/running" ] || echo "<p>Version: $(head -c 7 "$root/running")</p>" ;;
esac
"""
    }
}
