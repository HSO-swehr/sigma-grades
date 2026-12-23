package sigma.main

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class StartCommandTest {
    @Test
    fun `starts the server without arguments`() {
        assertThat(StartCommand.parse(emptyList())).isEqualTo(StartCommand.SERVER)
    }

    @Test
    fun `runs the migrations`() {
        assertThat(StartCommand.parse(listOf("migrate"))).isEqualTo(StartCommand.MIGRATE)
    }

    @Test
    fun `marks the database`() {
        assertThat(StartCommand.parse(listOf("mark-database")))
            .isEqualTo(StartCommand.MARK_DATABASE)
    }

    @Test
    fun `resets the test data`() {
        assertThat(StartCommand.parse(listOf("reset-test-data")))
            .isEqualTo(StartCommand.RESET_TEST_DATA)
    }

    @Test
    fun `updates the Benutzerdatenbank`() {
        assertThat(StartCommand.parse(listOf("update-benutzerdatenbank")))
            .isEqualTo(StartCommand.UPDATE_BENUTZERDATENBANK)
    }

    @Test
    fun `rejects unknown and additional arguments`() {
        assertThat(StartCommand.parse(listOf("server"))).isNull()
        assertThat(StartCommand.parse(listOf("migrate", "now"))).isNull()
        assertThat(StartCommand.parse(listOf("--server.port=1"))).isNull()
    }
}
