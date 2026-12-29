package sigma

import org.springframework.beans.factory.config.BeanDefinitionCustomizer
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.support.GenericApplicationContext
import sigma.main.SigmaApplication
import sigma.ports.Authenticator
import sigma.ports.PruefungsblockRepository
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.function.Supplier

const val TEST_PASSWORD = "invented password"

/** Shared by all servers. A test that reads the access log uses a directory of its own. */
private val accessLog =
    Files.createTempDirectory(Path.of("/tmp"), "sigma-access-log-").also {
        Runtime.getRuntime().addShutdownHook(Thread { it.toFile().deleteRecursively() })
    }

private val DEFAULTS =
    mapOf(
        "sigma.mode" to "test",
        "sigma.test-password" to TEST_PASSWORD,
        "sigma.semester" to "2026-WS",
        "sigma.access-log" to accessLog.toString(),
    )

/**
 * Starts the complete server on a free port, as the database user of the application. The clock,
 * the authenticator and the repository can be replaced, and [settings] like `sigma.mode=production`
 * can be added.
 */
fun startServer(
    database: TestDatabase,
    vararg settings: String,
    clock: Clock? = null,
    authenticator: Authenticator? = null,
    repository: PruefungsblockRepository? = null,
): ConfigurableApplicationContext =
    SpringApplicationBuilder(SigmaApplication::class.java)
        .initializers({ context ->
            val primary = BeanDefinitionCustomizer { it.isPrimary = true }
            context as GenericApplicationContext
            clock?.let { replacement ->
                val supplier = Supplier { replacement }
                context.registerBean("testClock", Clock::class.java, supplier, primary)
            }
            authenticator?.let { replacement ->
                val supplier = Supplier { replacement }
                context.registerBean("simulated", Authenticator::class.java, supplier, primary)
            }
            repository?.let { replacement ->
                val supplier = Supplier { replacement }
                val type = PruefungsblockRepository::class.java
                context.registerBean("testRepository", type, supplier, primary)
            }
        })
        .run(
            "--server.port=0",
            "--spring.datasource.url=${database.url}",
            "--spring.datasource.username=${TestDatabase.APPLICATION}",
            "--spring.datasource.password=",
            // Two arguments with the same name would become a list.
            *(DEFAULTS + settings.associate { it.substringBefore("=") to it.substringAfter("=") })
                .map { (name, value) -> "--$name=$value" }
                .toTypedArray(),
        )

fun ConfigurableApplicationContext.url(): String =
    "http://localhost:${environment.getRequiredProperty("local.server.port")}"

/** Waits for something that the server does after its response, for example for the access log. */
fun await(condition: () -> Boolean) {
    val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
    while (!condition()) {
        check(System.nanoTime() < end) { "The condition has not become true" }
        Thread.sleep(10)
    }
}

/** 23 December 2026, 9:00 in Berlin, until a test changes it. */
class TestClock : Clock() {
    @Volatile
    private var now: Instant = Instant.parse("2026-12-23T08:00:00Z")

    fun advance(duration: Duration) {
        now += duration
    }

    override fun instant() = now

    override fun getZone(): ZoneOffset = ZoneOffset.UTC

    override fun withZone(zone: ZoneId) = throw UnsupportedOperationException()
}
