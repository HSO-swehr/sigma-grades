package sigma.domain

/** How the database is marked. Test users can only log in with a database for tests. */
enum class Umgebung {
    TEST,
    PRODUKTION,
}
