package sigma

import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import sigma.main.SigmaApplication

/** Starts the complete server on a free port, as the database user of the application. */
fun startServer(database: TestDatabase): ConfigurableApplicationContext =
    SpringApplicationBuilder(SigmaApplication::class.java).run(
        "--server.port=0",
        "--spring.datasource.url=${database.url}",
        "--spring.datasource.username=${TestDatabase.APPLICATION}",
        "--spring.datasource.password=",
    )

fun ConfigurableApplicationContext.url(): String =
    "http://localhost:${environment.getRequiredProperty("local.server.port")}"
