package sigma.main

import org.springframework.beans.factory.InitializingBean
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import sigma.adapter.persistence.SchemaCheck
import sigma.adapter.persistence.migrate
import sigma.adapter.web.StartseiteController
import sigma.adapter.web.templates.StaticTemplates
import sigma.application.UpdateBenutzerdatenbank.Result
import java.nio.file.Path
import java.util.Properties
import javax.sql.DataSource
import kotlin.system.exitProcess

private const val COMMIT_LENGTH = 7

/** Creates and connects all parts of the server. */
@SpringBootApplication(proxyBeanMethods = false)
class SigmaApplication {
    /** Runs before the web server accepts requests, a failure prevents the start. */
    @Bean
    fun schemaCheck(dataSource: DataSource) =
        InitializingBean { SchemaCheck(dataSource).requireAllMigrations() }

    @Bean
    fun startseiteController() = StartseiteController(StaticTemplates(), commit())
}

/** The short commit from the build, with the suffix "-dirty" if there were uncommitted changes. */
fun commit(): String {
    val properties = Properties()
    SigmaApplication::class.java.getResourceAsStream("/sigma/build.properties").use {
        properties.load(checkNotNull(it) { "build.properties is missing" })
    }
    val commit = properties.getProperty("commit")
    val dirty = if (commit.endsWith("-dirty")) "-dirty" else ""
    return commit.take(COMMIT_LENGTH) + dirty
}

fun main(arguments: Array<String>) {
    when (StartCommand.parse(arguments.toList())) {
        StartCommand.SERVER -> runApplication<SigmaApplication>()
        StartCommand.MIGRATE -> database().run { migrate(url, user, password) }
        StartCommand.RESET_TEST_DATA -> resetToTestdaten(database())
        StartCommand.UPDATE_BENUTZERDATENBANK -> {
            val file = Path.of(setting("SIGMA_BENUTZERDATENBANK_FILE"))
            when (val result = updateBenutzerdatenbank(file, database())) {
                is Result.Updated -> println("Added or updated ${result.people} people")
                is Result.Rejected -> {
                    System.err.println("The file was rejected, nothing has changed:")
                    result.errors.forEach(System.err::println)
                    exitProcess(1)
                }
            }
        }
        null -> {
            System.err.println(StartCommand.USAGE)
            exitProcess(2)
        }
    }
}

private fun database() =
    MaintenanceDatabase(
        url = setting("SIGMA_DB_URL"),
        user = setting("SIGMA_DB_USER"),
        password = setting("SIGMA_DB_PASSWORD"),
    )

private fun setting(name: String): String = checkNotNull(System.getenv(name)) { "$name is not set" }
