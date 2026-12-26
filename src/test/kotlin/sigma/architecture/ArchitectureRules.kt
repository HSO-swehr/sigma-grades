package sigma.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/** The packages of architecture.md, section 5.1, with the packages that each of them may import. */
private val ALLOWED_IMPORTS =
    mapOf(
        "domain" to emptySet(),
        "ports" to setOf("domain"),
        "application" to setOf("domain", "ports"),
        "adapter.persistence" to setOf("domain", "ports"),
        "adapter.directory" to setOf("domain", "ports"),
        "adapter.excel" to setOf("domain", "ports"),
        "adapter.web" to setOf("domain", "application"),
    )

/** The packages without a framework or library (ADR 4). */
private val PURE = listOf("domain", "ports", "application")

private val PURE_LIBRARIES =
    arrayOf(
        "kotlin..",
        "java.lang..",
        "java.math",
        "java.text",
        "java.time..",
        "java.util",
        "java.util.function",
        "java.util.regex",
        "java.util.stream",
        // Annotations for nullability that the Kotlin compiler generates.
        "org.jetbrains.annotations",
    )

/** The rules for the code below [root]. The test applies them to classes that violate them, too. */
class ArchitectureRules(
    private val root: String,
) {
    val knownPackages: ArchRule =
        classes()
            .that()
            .resideInAPackage("$root..")
            .should()
            .resideInAnyPackage("$root.main..", *ALLOWED_IMPORTS.keys.map(::inside).toTypedArray())

    fun imports(from: String): ArchRule {
        val allowed = (ALLOWED_IMPORTS.getValue(from) + from).map(::inside).toTypedArray()
        return noClasses()
            .that()
            .resideInAPackage(inside(from))
            .should()
            .dependOnClassesThat(resideInAPackage("$root..").and(resideOutsideOfPackages(*allowed)))
            .allowEmptyShould(true)
    }

    val portsAreInterfaces: ArchRule =
        classes()
            .that()
            .resideInAPackage(inside("ports"))
            .should()
            .beInterfaces()
            .allowEmptyShould(true)

    val jooqOnlyInPersistence: ArchRule =
        noClasses()
            .that()
            .resideOutsideOfPackage(inside("adapter.persistence"))
            .should()
            .dependOnClassesThat(
                resideInAnyPackage("org.jooq..", "$root.adapter.persistence.jooq.."),
            )

    /** Only one place opens uploaded Excel files (architecture, section 8.6). */
    val poiOnlyInExcel: ArchRule =
        noClasses()
            .that()
            .resideOutsideOfPackage(inside("adapter.excel"))
            .should()
            .dependOnClassesThat(resideInAnyPackage("org.apache.poi..", "org.apache.xmlbeans.."))

    fun libraries(from: String): ArchRule =
        noClasses()
            .that()
            .resideInAPackage(inside(from))
            .should()
            .dependOnClassesThat(foreignLibrary())
            .allowEmptyShould(true)

    fun all(): List<ArchRule> =
        listOf(knownPackages, portsAreInterfaces, jooqOnlyInPersistence, poiOnlyInExcel) +
            ALLOWED_IMPORTS.keys.map(::imports) +
            PURE.map(::libraries)

    private fun foreignLibrary(): DescribedPredicate<JavaClass> =
        DescribedPredicate.describe("belong to a foreign library") { type ->
            val element = type.baseComponentType
            !element.isPrimitive && !resideInAnyPackage("$root..", *PURE_LIBRARIES).test(element)
        }

    private fun inside(name: String) = "$root.$name.."
}
