package sigma

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Runs a copy of the script whose build only copies the jar that Gradle has just built. */
class RunLocalTest {
    private val root = Files.createTempDirectory(Path.of("/tmp"), "sigma-run-local-")
    private val directory = root.resolve("instance")
    private val port = ServerSocket(0).use { it.localPort }

    @BeforeEach
    fun copyScripts() {
        root.resolve("tools").createDirectories()
        root.resolve("build/libs").createDirectories()
        listOf("tools/run-local", "tools/temp-postgres").forEach {
            Path.of(it).copyTo(root.resolve(it))
        }
        build("cp '${System.getProperty("sigma.jar")}' build/libs/sigma.jar")
    }

    @AfterEach
    fun stop() {
        runLocal("stop")
        root.toFile().deleteRecursively()
    }

    @Test
    fun `starts, replaces and stops an instance`() {
        assertThat(runLocal("stop")).isZero()

        assertThat(runLocal("start")).isZero()
        val first = pid()
        val firstDatabase = databasePid()
        assertThat(status()).isEqualTo(200)
        assertThat(people()).isGreaterThan(20)
        val login = TestClient("http://localhost:$port").login("bbutterblume", "test")
        assertThat(login.location).isEqualTo("/")
        assertThat(login.headers().firstValue("Set-Cookie").get()).doesNotContain("Secure")
        await { "bbutterblume" in accessLog() }

        build("exit 1")
        assertThat(runLocal("start")).isNotZero()
        assertThat(pid()).isEqualTo(first)
        assertThat(status()).isEqualTo(200)

        build("true")
        assertThat(runLocal("start")).isZero()
        assertThat(pid()).isNotEqualTo(first)
        assertThat(isRunning(first)).isFalse()
        assertThat(isRunning(firstDatabase)).isFalse()
        assertThat(status()).isEqualTo(200)
        assertThat(accessLog()).isEmpty()

        val second = pid()
        val secondDatabase = databasePid()
        assertThat(runLocal("stop")).isZero()
        assertThat(isRunning(second)).isFalse()
        assertThat(isRunning(secondDatabase)).isFalse()
        assertThat(status()).isNull()
        assertThat(directory.resolve("postgres").exists()).isFalse()
    }

    @Test
    fun `fails if another program uses the port`() {
        ServerSocket(port).use {
            assertThat(runLocal("start")).isNotZero()
        }
        assertThat(directory.resolve("postgres").exists()).isFalse()
    }

    private fun build(command: String) {
        root.resolve("gradlew").apply {
            writeText("#!/bin/sh\n$command\n")
            toFile().setExecutable(true)
        }
    }

    private fun runLocal(command: String): Int =
        ProcessBuilder(root.resolve("tools/run-local").toString(), command)
            .inheritIO()
            .apply {
                environment()["SIGMA_LOCAL_PORT"] = port.toString()
                environment()["SIGMA_LOCAL_DIR"] = directory.toString()
            }.start()
            .waitFor()

    private fun accessLog() =
        directory
            .resolve("access-log")
            .listDirectoryEntries()
            .joinToString("") { it.readText() }

    private fun pid() =
        directory
            .resolve("pid")
            .readText()
            .trim()
            .toLong()

    private fun databasePid() =
        directory
            .resolve("postgres/data/postmaster.pid")
            .readText()
            .lines()
            .first()
            .toLong()

    /** The number of people that the application can read. */
    private fun people(): Int {
        val port = directory.resolve("postgres/port").readText().trim()
        val url = "jdbc:postgresql://127.0.0.1:$port/sigma"
        return DriverManager.getConnection(url, TestDatabase.APPLICATION, "").use { connection ->
            connection.createStatement().executeQuery("SELECT count(*) FROM benutzer").use {
                it.next()
                it.getInt(1)
            }
        }
    }

    private fun isRunning(pid: Long) = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)

    /** Uses the external address of the container. Returns `null` if nothing responds. */
    private fun status(): Int? =
        try {
            HttpClient
                .newHttpClient()
                .send(
                    HttpRequest
                        .newBuilder(
                            URI("http://${InetAddress.getLocalHost().hostAddress}:$port/login"),
                        ).build(),
                    HttpResponse.BodyHandlers.discarding(),
                ).statusCode()
        } catch (_: IOException) {
            null
        }
}
