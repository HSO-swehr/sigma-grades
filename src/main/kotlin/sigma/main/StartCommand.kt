package sigma.main

/** What the program should do, chosen by its arguments. */
enum class StartCommand {
    SERVER,
    MIGRATE,
    ;

    companion object {
        const val USAGE = "Usage: java -jar sigma.jar [migrate]"

        /** Returns `null` if the arguments are invalid. */
        fun parse(arguments: List<String>): StartCommand? =
            when (arguments) {
                emptyList<String>() -> SERVER
                listOf("migrate") -> MIGRATE
                else -> null
            }
    }
}
