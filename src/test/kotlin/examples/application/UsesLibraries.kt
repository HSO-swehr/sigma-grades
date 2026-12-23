package examples.application

import org.springframework.util.StringUtils
import java.sql.Connection

class UsesLibraries(
    val connection: Connection,
) {
    fun hasText(text: String) = StringUtils.hasText(text)
}
