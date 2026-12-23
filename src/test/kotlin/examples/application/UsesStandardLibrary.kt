package examples.application

import java.math.BigDecimal
import java.time.LocalDate

data class UsesStandardLibrary(
    val datum: LocalDate,
    val note: BigDecimal,
    val namen: List<String>,
    val bytes: ByteArray,
) {
    fun sorted() = namen.map { it.trim() }.sortedBy { it.lowercase() }
}

sealed interface Beispiel {
    data object Eins : Beispiel

    enum class Zwei : Beispiel { A, B }
}
