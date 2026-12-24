package sigma.main

import sigma.adapter.directory.CsvStudiengangDirectory
import sigma.ports.StudiengangDirectory
import java.io.InputStream

/**
 * The same list for all systems, also for production until user story U29. A change of the file takes
 * effect with the next release.
 */
fun studiengaenge(): StudiengangDirectory =
    CsvStudiengangDirectory { resource("/sigma/test_studiengaenge.csv") }

internal fun resource(path: String): InputStream =
    checkNotNull(SigmaApplication::class.java.getResourceAsStream(path)) { "$path is missing" }
