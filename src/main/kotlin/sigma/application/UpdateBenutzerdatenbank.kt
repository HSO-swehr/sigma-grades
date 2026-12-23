package sigma.application

import sigma.domain.BenutzerSourceResult
import sigma.ports.BenutzerRepository
import sigma.ports.BenutzerSource

/** Takes over all Benutzer from the source, or none of them if there is an error. */
class UpdateBenutzerdatenbank(
    private val source: BenutzerSource,
    private val repository: BenutzerRepository,
) {
    fun run(): Result =
        when (val delivered = source.read()) {
            is BenutzerSourceResult.Invalid -> Result.Rejected(delivered.errors)
            is BenutzerSourceResult.Valid -> {
                val taken = repository.addOrUpdate(delivered.benutzer)
                if (taken.isEmpty()) {
                    Result.Updated(delivered.benutzer.size)
                } else {
                    Result.Rejected(
                        taken.map {
                            "Kennung ${it.kennung.value}: the Matrikelnummer already belongs to " +
                                "the Kennung ${it.owner.value}, which is not in the file"
                        },
                    )
                }
            }
        }

    sealed interface Result {
        data class Updated(
            val people: Int,
        ) : Result

        /** Nothing has changed. The errors contain no personal data except Kennungen. */
        data class Rejected(
            val errors: List<String>,
        ) : Result
    }
}
