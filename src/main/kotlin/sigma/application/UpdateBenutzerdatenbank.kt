package sigma.application

import sigma.domain.PersonSourceResult
import sigma.ports.PersonRepository
import sigma.ports.PersonSource

/** Takes over all people from the source, or none of them if there is an error. */
class UpdateBenutzerdatenbank(
    private val source: PersonSource,
    private val repository: PersonRepository,
) {
    fun run(): Result =
        when (val delivered = source.read()) {
            is PersonSourceResult.Invalid -> Result.Rejected(delivered.errors)
            is PersonSourceResult.Valid -> {
                val taken = repository.addOrUpdate(delivered.people)
                if (taken.isEmpty()) {
                    Result.Updated(delivered.people.size)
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
