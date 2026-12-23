# sigma

**Simple Grade Management: einfache Notenverwaltung für Hochschulen**

sigma is under development. The documentation is in German. [CONTRIBUTING.md](CONTRIBUTING.md)
explains which document contains what and how we work.

The commands run in the [devcontainer](.devcontainer/README.md) without further setup:

- `./gradlew check` builds everything and runs all automatic checks.
- `./gradlew ktlintFormat` formats the Kotlin code.
- `tools/run-local start` runs the current state at <http://localhost:8080/>, with an empty database.
  `tools/run-local stop` ends it.
