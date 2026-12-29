import org.flywaydb.core.Flyway
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jooq.codegen.GenerationTool
import org.jooq.meta.jaxb.Configuration
import org.jooq.meta.jaxb.Database
import org.jooq.meta.jaxb.Generate
import org.jooq.meta.jaxb.Generator
import org.jooq.meta.jaxb.Jdbc
import org.jooq.meta.jaxb.Target
import org.springframework.boot.gradle.plugin.SpringBootPlugin
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

buildscript {
    // Used by GenerateJooq. The versions are those that the application uses, too.
    dependencies {
        classpath(platform("org.springframework.boot:spring-boot-dependencies:4.2.1"))
        classpath("org.flywaydb:flyway-database-postgresql")
        classpath("org.jooq:jooq-codegen")
        classpath("org.postgresql:postgresql")
    }
}

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.springframework.boot") version "4.2.1"
    id("gg.jte.gradle") version "3.2.5"
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
}

val versions =
    Properties().apply {
        file("docker/versions.env").reader().use { load(it) }
    }
val jteVersion = "3.2.5"
val archunitVersion = "1.5.1"
val commonsCsvVersion = "1.14.1"
val poiVersion = "6.0.1"
val axeVersion = "4.14.1"
val playwrightVersion: String = versions.getProperty("PLAYWRIGHT_VERSION")

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.jooq:jooq")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("gg.jte:jte-kotlin:$jteVersion")
    implementation("gg.jte:jte-models-runtime:$jteVersion")
    implementation("org.apache.commons:commons-csv:$commonsCsvVersion")
    // Only single values are converted with it. Uploaded files are read without it (ADR 16).
    implementation("org.apache.poi:poi:$poiVersion")
    implementation("tools.jackson.module:jackson-module-kotlin")
    runtimeOnly("org.postgresql:postgresql")

    jteGenerate("gg.jte:jte-models:$jteVersion")

    testImplementation("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testImplementation("com.tngtech.archunit:archunit-junit6:$archunitVersion")
    // Writes the Excel files of the tests.
    testImplementation("org.apache.poi:poi-ooxml:$poiVersion")
    // Must match the browser in the image, so axe must not bring its own version.
    testImplementation("com.microsoft.playwright:playwright") {
        version { strictly(playwrightVersion) }
    }
    testImplementation("com.deque.html.axe-core:playwright:$axeVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(versions.getProperty("JAVA_VERSION").toInt())
    compilerOptions {
        allWarningsAsErrors = true
    }
}

ktlint {
    filter {
        exclude { it.file.startsWith(layout.buildDirectory.get().asFile) }
    }
}

// The generated templates are part of the source set, although they are not checked.
listOf("Check", "Format").forEach { mode ->
    tasks.named { it == "runKtlint${mode}OverMainSourceSet" }.configureEach {
        dependsOn(tasks.generateJte)
    }
}

// ---------- Templates ----------

jte {
    generate()
    packageName = "sigma.adapter.web.templates"
    jteExtension("gg.jte.models.generator.ModelExtension") {
        property("language", "Kotlin")
    }
}

// ---------- jOOQ ----------

/** Runs all migrations on an empty database and generates the jOOQ code from the result. */
abstract class GenerateJooq
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:InputDirectory
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val migrations: DirectoryProperty

        @get:InputFile
        @get:PathSensitive(PathSensitivity.NONE)
        abstract val tempPostgres: RegularFileProperty

        @get:OutputDirectory
        abstract val output: DirectoryProperty

        @TaskAction
        fun generate() {
            // Otherwise classes of removed tables would stay.
            output.get().asFile.deleteRecursively()
            val script = tempPostgres.get().asFile.path
            val parent = Files.createTempDirectory(Path.of("/tmp"), "sigma-jooq-").toFile()
            val directory = parent.resolve("postgres")
            try {
                exec.exec { commandLine(script, "start", directory.path) }
                val port = directory.resolve("port").readText().trim()
                val url = "jdbc:postgresql://127.0.0.1:$port/sigma"
                Flyway
                    .configure()
                    .dataSource(url, "sigma_migration", "")
                    .locations("filesystem:${migrations.get().asFile.path}")
                    .load()
                    .migrate()
                GenerationTool.generate(configuration(url))
            } finally {
                exec.exec { commandLine(script, "stop", directory.path) }
                parent.delete()
            }
        }

        private fun configuration(url: String) =
            Configuration()
                .withJdbc(Jdbc().withUrl(url).withUser("sigma_migration").withPassword(""))
                .withGenerator(
                    Generator()
                        .withName("org.jooq.codegen.KotlinGenerator")
                        .withDatabase(
                            Database().withInputSchema("public").withOutputSchemaToDefault(true),
                        ).withGenerate(Generate().withGeneratedAnnotation(false))
                        .withTarget(
                            Target()
                                .withPackageName("sigma.adapter.persistence.jooq")
                                .withDirectory(output.get().asFile.path),
                        ),
                )
    }

val generateJooq =
    tasks.register<GenerateJooq>("generateJooq") {
        description = "Generates the jOOQ code from the migrations."
        migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
        tempPostgres = layout.projectDirectory.file("tools/temp-postgres")
        output = layout.buildDirectory.dir("generated-sources/jooq")
    }

// ---------- Commit ----------

/** The commit of the working tree, from SIGMA_COMMIT or git. Fails if neither is available. */
abstract class Commit : ValueSource<String, ValueSourceParameters.None> {
    @get:Inject
    abstract val exec: ExecOperations

    override fun obtain(): String {
        System.getenv("SIGMA_COMMIT")?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        val changed = git("status", "--porcelain").isNotEmpty()
        return git("rev-parse", "HEAD") + if (changed) "-dirty" else ""
    }

    private fun git(vararg arguments: String): String {
        val output = ByteArrayOutputStream()
        try {
            exec.exec {
                commandLine("git", *arguments)
                standardOutput = output
            }
        } catch (e: Exception) {
            throw GradleException("Unknown commit: git failed and SIGMA_COMMIT is not set", e)
        }
        return output.toString().trim()
    }
}

val generateCommit =
    tasks.register<WriteProperties>("generateCommit") {
        description = "Writes the commit that the application shows."
        destinationFile =
            layout.buildDirectory.file("generated-resources/commit/sigma/build.properties")
        property("commit", providers.of(Commit::class) {})
    }

sourceSets.main {
    java.srcDir(generateJooq)
    resources.srcDir(generateCommit.map { layout.buildDirectory.dir("generated-resources/commit") })
}

// ---------- Line length ----------

/** ktlint accepts long comments and strings, and nothing else checks Markdown. */
abstract class CheckLineLength : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val files: ConfigurableFileCollection

    @get:Internal
    abstract val root: DirectoryProperty

    @TaskAction
    fun check() {
        val tooLong = files.files.sorted().flatMap(::tooLong)
        if (tooLong.isNotEmpty()) {
            throw GradleException("Longer than $MAX characters:\n${tooLong.joinToString("\n")}")
        }
    }

    private fun tooLong(file: File): List<String> {
        val markdown = file.extension == "md"
        var code = false
        return file.readLines().mapIndexedNotNull { index, line ->
            if (markdown && line.trimStart().startsWith("```")) code = !code
            // The exceptions for Markdown in CONTRIBUTING.md: code examples and long links.
            val text = if (markdown) line.replace(LINK_TARGET, "]()") else line
            val length = text.codePointCount(0, text.length)
            if (code || length <= MAX) return@mapIndexedNotNull null
            "${file.relativeTo(root.get().asFile)}:${index + 1}: $length"
        }
    }

    private companion object {
        const val MAX = 100
        val LINK_TARGET = Regex("""]\([^)]*\)""")
    }
}

val checkLineLength =
    tasks.register<CheckLineLength>("checkLineLength") {
        group = "verification"
        description = "Checks that Kotlin and Markdown lines have at most 100 characters."
        root = layout.projectDirectory
        files.from(
            fileTree(layout.projectDirectory) {
                include("*.kts", "src/**/*.kt", "**/*.md")
                exclude("build", "notes", ".gradle", ".kotlin", ".claude")
            },
        )
    }

tasks.check { dependsOn(checkLineLength) }

// ---------- Application and tests ----------

tasks.jar { enabled = false }

tasks.bootJar {
    archiveFileName = "sigma.jar"
}

tasks.test {
    useJUnitPlatform()
    // Three are not faster on 4 cores, and leave less than 500 MB of the 8 GB in the devcontainer.
    maxParallelForks = 2
    maxHeapSize = "512m"
    // Used by RunLocalTest, MaintenanceCommandTest, TestDatabase, DeployTest and MoveMainTagTest.
    val jar = tasks.bootJar.flatMap { it.archiveFile }
    inputs.file(jar).withPathSensitivity(PathSensitivity.NONE)
    inputs.files(
        "tools/run-local",
        "tools/temp-postgres",
        "tools/move-main-tag",
        "docker/versions.env",
    )
    inputs.dir("deploy")
    // Read by ImportExamples and UploadExamples.
    inputs.dir("test-data/pruefungsbloecke")
    inputs.dir("test-data/bewertungen/4-beispiele")
    doFirst { systemProperty("sigma.jar", jar.get().asFile.path) }
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}
