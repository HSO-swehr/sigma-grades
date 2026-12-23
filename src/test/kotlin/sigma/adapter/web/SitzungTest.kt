package sigma.adapter.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import sigma.domain.Benutzerkennung
import java.time.Duration
import java.time.Instant

class SitzungTest {
    /** 9:00 in Berlin. */
    private val login = Instant.parse("2026-12-23T08:00:00Z")

    @Test
    fun `ends after 30 minutes without activity`() {
        assertThat(sitzung().ended(at(minutes = 30).minusMillis(1))).isNull()
        assertThat(sitzung().ended(at(minutes = 30))).isEqualTo(Meldung.INAKTIV)
        assertThat(sitzung().active(at(minutes = 20)).ended(at(minutes = 49))).isNull()
        assertThat(sitzung().active(at(minutes = 20)).ended(at(minutes = 50)))
            .isEqualTo(Meldung.INAKTIV)
    }

    @Test
    fun `ends after 8 hours in spite of activity`() {
        val active = sitzung().active(at(hours = 7, minutes = 59))

        assertThat(active.ended(at(hours = 8).minusMillis(1))).isNull()
        assertThat(active.ended(at(hours = 8))).isEqualTo(Meldung.DAUER)
    }

    @Test
    fun `there is a hint 5 minutes before the end of inactivity`() {
        assertThat(sitzung().status(at())).isEqualTo(SitzungStatus("id", "", false, 25 * 60))
        assertThat(sitzung().status(at(minutes = 25).minusMillis(1)))
            .isEqualTo(SitzungStatus("id", "", false, 1))

        val status = sitzung().status(at(minutes = 25))

        assertThat(status.hint).contains("9:30 Uhr", "nicht aktiv")
        assertThat(status.canExtend).isTrue()
        assertThat(status.secondsUntilNextChange).isEqualTo(5 * 60)
    }

    @Test
    fun `there is a hint 15 minutes before the end after 8 hours`() {
        val active = sitzung().active(at(hours = 7, minutes = 40))
        assertThat(active.status(at(hours = 7, minutes = 44)))
            .isEqualTo(SitzungStatus("id", "", false, 60))

        val status = active.status(at(hours = 7, minutes = 45))

        assertThat(status.hint).contains("17:00 Uhr", "8 Stunden")
        assertThat(status.canExtend).isFalse()
    }

    @Test
    fun `the end of inactivity comes first if it is earlier`() {
        val inactive = sitzung().active(at(hours = 7, minutes = 25))

        val status = inactive.status(at(hours = 7, minutes = 51))

        assertThat(status.hint).contains("16:55 Uhr", "nicht aktiv")
        assertThat(status.canExtend).isTrue()

        val now = at(hours = 7, minutes = 51)
        val extended = inactive.active(now).status(now)

        assertThat(extended.hint).contains("17:00 Uhr")
        assertThat(extended.canExtend).isFalse()
        assertThat(extended.secondsUntilNextChange).isEqualTo(9 * 60)
    }

    @Test
    fun `every Sitzung has a different id, which activity does not change`() {
        val kennung = Benutzerkennung.of("kennung")!!
        val first = Sitzung(kennung, null, login)

        assertThat(first.active(at(minutes = 1)).id).isEqualTo(first.id)
        assertThat(Sitzung(kennung, null, login).id).isNotEqualTo(first.id)
    }

    private fun sitzung() = Sitzung(Benutzerkennung.of("kennung")!!, null, login, id = "id")

    private fun at(
        hours: Long = 0,
        minutes: Long = 0,
    ) = login + Duration.ofHours(hours) + Duration.ofMinutes(minutes)
}
