package sigma.adapter.persistence

import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.util.Properties
import javax.sql.DataSource

/** Connects maintenance commands. Error messages do not contain the affected data. */
fun maintenanceDataSource(
    url: String,
    user: String,
    password: String,
): DataSource =
    DriverManagerDataSource(url, user, password).apply {
        connectionProperties = Properties().apply { setProperty("logServerErrorDetail", "false") }
    }
