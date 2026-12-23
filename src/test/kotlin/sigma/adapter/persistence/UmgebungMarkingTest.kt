package sigma.adapter.persistence

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.postgresql.util.PSQLException
import sigma.TestDatabase
import sigma.domain.Umgebung
import sigma.execute

class UmgebungMarkingTest {
    @ParameterizedTest
    @EnumSource(Umgebung::class)
    fun `marks a database once and for all`(umgebung: Umgebung) {
        val database = TestDatabase().migrated()
        val marking = UmgebungMarking(database.asMigration())
        val other = Umgebung.entries.single { it != umgebung }
        assertThatIllegalStateException()
            .isThrownBy { marking.require(umgebung) }
            .withMessageContaining("not marked")

        marking.mark(umgebung)
        assertThatCode { marking.mark(umgebung) }.doesNotThrowAnyException()
        assertThatIllegalStateException()
            .isThrownBy { marking.mark(other) }
            .withMessageContaining("is marked as $umgebung")

        val asApplication = UmgebungMarking(database.asApplication())
        assertThatCode { asApplication.require(umgebung) }.doesNotThrowAnyException()
        assertThatIllegalStateException().isThrownBy { asApplication.require(other) }
    }

    @Test
    fun `an empty database is not marked`() {
        assertThatIllegalStateException()
            .isThrownBy { UmgebungMarking(TestDatabase().asMigration()).require(Umgebung.TEST) }
            .withMessageContaining("not marked")
    }

    @Test
    fun `the application cannot change the marking`() {
        val database = TestDatabase().ready()
        listOf(
            "UPDATE umgebung SET umgebung = 'produktion'",
            "DELETE FROM umgebung",
            "INSERT INTO umgebung VALUES ('test')",
        ).forEach { assertSqlState(database, "42501", it) } // insufficient_privilege
    }

    private fun assertSqlState(
        database: TestDatabase,
        state: String,
        sql: String,
    ) {
        assertThatThrownBy { execute(database.asApplication(), sql) }
            .isInstanceOfSatisfying(PSQLException::class.java) {
                assertThat(it.sqlState).isEqualTo(state)
            }
    }
}
