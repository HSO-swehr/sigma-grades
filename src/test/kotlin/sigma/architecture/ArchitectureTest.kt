package sigma.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PACKAGES =
    listOf(
        "domain",
        "ports",
        "application",
        "adapter.persistence",
        "adapter.directory",
        "adapter.excel",
        "adapter.web",
        "main",
    )

class ArchitectureTest {
    private val examples = ClassFileImporter().importPackages("examples")
    private val exampleRules = ArchitectureRules("examples")

    @Test
    fun `the application follows all rules`() {
        val classes =
            ClassFileImporter()
                .withImportOption(ImportOption.DoNotIncludeTests())
                .importPackages("sigma")

        assertThat(classes).isNotEmpty()
        ArchitectureRules("sigma").all().forEach { it.check(classes) }
    }

    /** Each example package has a class that uses the class `Target` of all packages. */
    @Test
    fun `imports are restricted`() {
        val forbidden =
            mapOf(
                "domain" to PACKAGES - "domain",
                "ports" to PACKAGES - "domain" - "ports",
                "application" to PACKAGES - "domain" - "ports" - "application",
                "adapter.persistence" to PACKAGES - "domain" - "ports" - "adapter.persistence",
                "adapter.directory" to PACKAGES - "domain" - "ports" - "adapter.directory",
                "adapter.excel" to PACKAGES - "domain" - "ports" - "adapter.excel",
                "adapter.web" to PACKAGES - "domain" - "application" - "adapter.web",
            )

        forbidden.forEach { (from, targets) ->
            val violations = violations(exampleRules.imports(from))
            val reported = PACKAGES.filter { "of type <examples.$it.Target>" in violations }
            assertThat(reported).describedAs(from).isEqualTo(targets)
        }
    }

    @Test
    fun `classes outside of the known packages are found`() {
        assertThat(violations(exampleRules.knownPackages))
            .contains("examples.other.Misplaced")
            .doesNotContain("Target")
    }

    @Test
    fun `ports are interfaces`() {
        assertThat(violations(exampleRules.portsAreInterfaces))
            .contains("examples.ports.Target")
            .doesNotContain("examples.ports.ExamplePort", "examples.domain")
    }

    @Test
    fun `jOOQ is only allowed in the persistence adapter`() {
        assertThat(violations(exampleRules.jooqOnlyInPersistence))
            .contains("examples.main.UsesJooq", "examples.adapter.web.UsesGeneratedJooq")
            .doesNotContain("examples.adapter.persistence.UsesJooq")
    }

    @Test
    fun `Excel files are only read in the Excel adapter`() {
        assertThat(violations(exampleRules.poiOnlyInExcel))
            .contains("examples.main.UsesPoi", "examples.adapter.web.UsesPoi")
            .doesNotContain("examples.adapter.excel.UsesPoi")
    }

    @Test
    fun `libraries are forbidden in the inner packages`() {
        listOf("domain", "ports", "application").forEach { from ->
            assertThat(violations(exampleRules.libraries(from)))
                .contains("org.springframework.util.StringUtils", "java.sql.Connection")
                .doesNotContain("examples.$from.UsesStandardLibrary")
        }
    }

    private fun violations(rule: ArchRule): String =
        rule.evaluate(examples).failureReport.toString()
}
