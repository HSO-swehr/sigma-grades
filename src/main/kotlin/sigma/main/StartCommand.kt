package sigma.main

/** What the program should do, chosen by its arguments. */
enum class StartCommand {
    SERVER,
    MIGRATE,
    RESET_TEST_DATA,
    UPDATE_BENUTZERDATENBANK,
    ;

    companion object {
        const val USAGE =
            "Usage: java -jar sigma.jar [migrate|reset-test-data|update-benutzerdatenbank]"

        /** Returns `null` if the arguments are invalid. */
        fun parse(arguments: List<String>): StartCommand? =
            when (arguments) {
                emptyList<String>() -> SERVER
                listOf("migrate") -> MIGRATE
                listOf("reset-test-data") -> RESET_TEST_DATA
                listOf("update-benutzerdatenbank") -> UPDATE_BENUTZERDATENBANK
                else -> null
            }
    }
}
