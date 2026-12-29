package sigma.main

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration
import org.springframework.boot.tomcat.ConfigurableTomcatWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import sigma.adapter.directory.TestAuthenticator
import sigma.adapter.excel.ExcelImportFileReader
import sigma.adapter.excel.ExcelUploadFileReader
import sigma.adapter.persistence.JooqPruefungsblockQueries
import sigma.adapter.persistence.JooqPruefungsblockRepository
import sigma.adapter.persistence.SchemaCheck
import sigma.adapter.persistence.UmgebungMarking
import sigma.adapter.persistence.benutzerdatenbank.JooqBenutzerDirectory
import sigma.adapter.persistence.benutzerdatenbank.UpdateBenutzerdatenbank.Result
import sigma.adapter.persistence.migrate
import sigma.adapter.web.AbschlussAufhebenController
import sigma.adapter.web.AccessLogFiles
import sigma.adapter.web.AccessLogValve
import sigma.adapter.web.BewertungUploadController
import sigma.adapter.web.BewertungenLoeschenController
import sigma.adapter.web.ErrorPageController
import sigma.adapter.web.KorrekturController
import sigma.adapter.web.LoginController
import sigma.adapter.web.NotenController
import sigma.adapter.web.PageFactory
import sigma.adapter.web.PruefungsblockAbschliessenController
import sigma.adapter.web.PruefungsblockAendernController
import sigma.adapter.web.PruefungsblockAnlegenController
import sigma.adapter.web.PruefungsblockController
import sigma.adapter.web.PruefungsblockImportController
import sigma.adapter.web.PruefungsbloeckeController
import sigma.adapter.web.SitzungController
import sigma.adapter.web.SitzungFilter
import sigma.adapter.web.StartseiteController
import sigma.adapter.web.StudentenController
import sigma.adapter.web.securityFilterChain
import sigma.adapter.web.templates.StaticTemplates
import sigma.application.Abschluss
import sigma.application.BewertungUpload
import sigma.application.Bewertungen
import sigma.application.Katalog
import sigma.application.KatalogImport
import sigma.application.Korrekturen
import sigma.application.Noten
import sigma.application.Pruefungsamt
import sigma.application.Pruefungsbloecke
import sigma.application.StammdatenRules
import sigma.application.Studenten
import sigma.application.Zugang
import sigma.domain.Authentication
import sigma.ports.Authenticator
import sigma.ports.BenutzerDirectory
import sigma.ports.ImportFileReader
import sigma.ports.PruefungsblockQueries
import sigma.ports.PruefungsblockRepository
import sigma.ports.StudiengangDirectory
import sigma.ports.UploadFileReader
import java.nio.file.Path
import java.time.Clock
import java.util.Properties
import javax.sql.DataSource
import kotlin.system.exitProcess

private const val COMMIT_LENGTH = 7

/** Creates and connects all parts of the server. */
@SpringBootApplication(
    proxyBeanMethods = false,
    // It would create a user with a random password, which nothing uses.
    exclude = [UserDetailsServiceAutoConfiguration::class],
)
class SigmaApplication {
    private val templates = StaticTemplates()

    @Bean
    fun serverSettings(environment: Environment) = ServerSettings.of(environment)

    /** Runs before the web server accepts requests, a failure prevents the start. */
    @Bean
    fun startCheck(
        dataSource: DataSource,
        settings: ServerSettings,
        directory: BenutzerDirectory,
        pruefungsamt: Pruefungsamt,
    ) = InitializingBean {
        SchemaCheck(dataSource).requireAllMigrations()
        UmgebungMarking(dataSource).require(settings.login.umgebung)
        val log = LoggerFactory.getLogger(SigmaApplication::class.java)
        pruefungsamt.errors(directory).forEach(log::error)
    }

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun accessLogFiles(
        settings: ServerSettings,
        clock: Clock,
    ) = AccessLogFiles(settings.accessLog, clock)

    @Bean
    fun accessLog(files: AccessLogFiles) =
        WebServerFactoryCustomizer<ConfigurableTomcatWebServerFactory> {
            it.addEngineValves(AccessLogValve(files))
        }

    @Bean
    fun benutzerDirectory(dataSource: DataSource): BenutzerDirectory =
        JooqBenutzerDirectory(dataSource)

    @Bean
    fun pruefungsamt(settings: ServerSettings) = Pruefungsamt(settings.pruefungsamt)

    @Bean
    fun authenticator(
        settings: ServerSettings,
        directory: BenutzerDirectory,
    ): Authenticator =
        when (settings.login) {
            LoginMode.TEST ->
                TestAuthenticator(checkNotNull(settings.testPassword), directory)
            // The login with LDAP follows with user story U12.
            LoginMode.LDAP -> Authenticator { _, _ -> Authentication.Unavailable }
        }

    @Bean
    fun zugang(
        authenticator: Authenticator,
        directory: BenutzerDirectory,
        pruefungsamt: Pruefungsamt,
    ) = Zugang(authenticator, directory, pruefungsamt)

    @Bean
    fun pruefungsblockRepository(
        dataSource: DataSource,
        clock: Clock,
    ): PruefungsblockRepository = JooqPruefungsblockRepository(dataSource, clock)

    @Bean
    fun pruefungsblockQueries(dataSource: DataSource): PruefungsblockQueries =
        JooqPruefungsblockQueries(dataSource)

    @Bean
    fun studiengangDirectory(): StudiengangDirectory = studiengaenge()

    @Bean
    fun stammdatenRules(
        directory: BenutzerDirectory,
        studiengaenge: StudiengangDirectory,
    ) = StammdatenRules(directory, studiengaenge)

    @Bean
    fun katalog(
        repository: PruefungsblockRepository,
        directory: BenutzerDirectory,
        studiengaenge: StudiengangDirectory,
        rules: StammdatenRules,
    ) = Katalog(repository, directory, studiengaenge, rules)

    @Bean
    fun importFileReader(): ImportFileReader = ExcelImportFileReader()

    @Bean
    fun katalogImport(
        files: ImportFileReader,
        repository: PruefungsblockRepository,
        directory: BenutzerDirectory,
        studiengaenge: StudiengangDirectory,
        rules: StammdatenRules,
    ) = KatalogImport(files, repository, directory, studiengaenge, rules)

    @Bean
    fun uploadFileReader(): UploadFileReader = ExcelUploadFileReader()

    @Bean
    fun bewertungUpload(
        files: UploadFileReader,
        repository: PruefungsblockRepository,
        directory: BenutzerDirectory,
    ) = BewertungUpload(files, repository, directory)

    @Bean
    fun bewertungen(repository: PruefungsblockRepository) = Bewertungen(repository)

    @Bean
    fun pruefungsbloecke(
        repository: PruefungsblockRepository,
        queries: PruefungsblockQueries,
        directory: BenutzerDirectory,
        studiengaenge: StudiengangDirectory,
        settings: ServerSettings,
    ) = Pruefungsbloecke(repository, queries, directory, studiengaenge, settings.semester)

    @Bean
    fun abschluss(
        repository: PruefungsblockRepository,
        pruefungsbloecke: Pruefungsbloecke,
    ) = Abschluss(repository, pruefungsbloecke)

    @Bean
    fun korrekturen(
        repository: PruefungsblockRepository,
        directory: BenutzerDirectory,
    ) = Korrekturen(repository, directory)

    @Bean
    fun noten(queries: PruefungsblockQueries) = Noten(queries)

    @Bean
    fun studenten(
        queries: PruefungsblockQueries,
        directory: BenutzerDirectory,
        studiengaenge: StudiengangDirectory,
    ) = Studenten(queries, directory, studiengaenge)

    @Bean
    fun pageFactory(settings: ServerSettings) =
        PageFactory(commit(), testsystem = settings.login == LoginMode.TEST)

    /** The filter is no bean, otherwise Spring Boot would apply it a second time. */
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        zugang: Zugang,
        clock: Clock,
    ): SecurityFilterChain = securityFilterChain(http, SitzungFilter(zugang, clock))

    @Bean
    fun startseiteController() = StartseiteController()

    @Bean
    fun pruefungsblockAnlegenController(
        pages: PageFactory,
        katalog: Katalog,
    ) = PruefungsblockAnlegenController(templates, pages, katalog)

    @Bean
    fun pruefungsblockAendernController(
        pages: PageFactory,
        katalog: Katalog,
        pruefungsbloecke: Pruefungsbloecke,
    ) = PruefungsblockAendernController(templates, pages, katalog, pruefungsbloecke)

    @Bean
    fun pruefungsblockImportController(
        pages: PageFactory,
        katalogImport: KatalogImport,
    ) = PruefungsblockImportController(templates, pages, katalogImport)

    @Bean
    fun bewertungUploadController(
        pages: PageFactory,
        upload: BewertungUpload,
    ) = BewertungUploadController(templates, pages, upload)

    @Bean
    fun bewertungenLoeschenController(
        pages: PageFactory,
        bewertungen: Bewertungen,
    ) = BewertungenLoeschenController(templates, pages, bewertungen)

    @Bean
    fun pruefungsblockAbschliessenController(
        pages: PageFactory,
        abschluss: Abschluss,
    ) = PruefungsblockAbschliessenController(templates, pages, abschluss)

    @Bean
    fun abschlussAufhebenController(
        pages: PageFactory,
        abschluss: Abschluss,
    ) = AbschlussAufhebenController(templates, pages, abschluss)

    @Bean
    fun korrekturController(
        pages: PageFactory,
        korrekturen: Korrekturen,
    ) = KorrekturController(templates, pages, korrekturen)

    @Bean
    fun pruefungsblockController(
        pages: PageFactory,
        pruefungsbloecke: Pruefungsbloecke,
    ) = PruefungsblockController(templates, pages, pruefungsbloecke)

    @Bean
    fun pruefungsbloeckeController(
        pages: PageFactory,
        pruefungsbloecke: Pruefungsbloecke,
    ) = PruefungsbloeckeController(templates, pages, pruefungsbloecke)

    @Bean
    fun notenController(
        pages: PageFactory,
        noten: Noten,
    ) = NotenController(templates, pages, noten)

    @Bean
    fun studentenController(
        pages: PageFactory,
        studenten: Studenten,
    ) = StudentenController(templates, pages, studenten)

    @Bean
    fun loginController(
        pages: PageFactory,
        zugang: Zugang,
        clock: Clock,
    ) = LoginController(templates, pages, zugang, clock)

    @Bean
    fun sitzungController(clock: Clock) = SitzungController(clock)

    @Bean
    fun errorPageController(pages: PageFactory) = ErrorPageController(templates, pages)
}

/** The short commit from the build, with the suffix "-dirty" if there were uncommitted changes. */
fun commit(): String {
    val properties = Properties()
    SigmaApplication::class.java.getResourceAsStream("/sigma/build.properties").use {
        properties.load(checkNotNull(it) { "build.properties is missing" })
    }
    val commit = properties.getProperty("commit")
    val dirty = if (commit.endsWith("-dirty")) "-dirty" else ""
    return commit.take(COMMIT_LENGTH) + dirty
}

fun main(arguments: Array<String>) {
    when (StartCommand.parse(arguments.toList())) {
        StartCommand.SERVER -> runApplication<SigmaApplication>()
        StartCommand.MIGRATE -> database().run { migrate(url, user, password) }
        StartCommand.MARK_DATABASE -> {
            val umgebung = loginMode().umgebung
            markDatabase(umgebung, database())
            println("The database is marked as $umgebung")
        }
        StartCommand.RESET_TEST_DATA -> {
            check(loginMode() == LoginMode.TEST) { "The data can only be reset with test users" }
            resetToTestdaten(database())
        }
        StartCommand.UPDATE_BENUTZERDATENBANK -> {
            val file = Path.of(setting("SIGMA_BENUTZERDATENBANK_FILE"))
            when (val result = updateBenutzerdatenbank(file, database())) {
                is Result.Updated -> println("Added or updated ${result.people} people")
                is Result.Rejected -> {
                    System.err.println("The file was rejected, nothing has changed:")
                    result.errors.forEach(System.err::println)
                    exitProcess(1)
                }
            }
        }
        null -> {
            System.err.println(StartCommand.USAGE)
            exitProcess(2)
        }
    }
}

private fun database() =
    MaintenanceDatabase(
        url = setting("SIGMA_DB_URL"),
        user = setting("SIGMA_DB_USER"),
        password = setting("SIGMA_DB_PASSWORD"),
    )

private fun loginMode() = LoginMode.parse(setting("SIGMA_LOGIN"))

private fun setting(name: String): String = checkNotNull(System.getenv(name)) { "$name is not set" }
