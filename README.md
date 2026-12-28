# sigma

**Simple Grade Management: einfache Notenverwaltung für Hochschulen**

sigma is a simple grade management system.

- [Requirements](spec/requirements.md)
- [User stories](spec/user-stories.md)
- [Testplan](spec/testplan.md)

For a quick start, follow the steps in the testplan. Contact the main developer Stefan Wehr
for access to the test system.

## Development

sigma is under development. The documentation is in German. [CONTRIBUTING.md](CONTRIBUTING.md)
explains which document contains what and how we work.

The commands run in the [devcontainer](.devcontainer/README.md) without further setup:

- `./gradlew check` builds everything and runs all automatic checks.
- `./gradlew ktlintFormat` formats the Kotlin code.
- `tools/run-local start` runs the current state at <http://localhost:8080/>, with
  invented people and Prüfungsblöcke as test data. `tools/run-local stop` ends it. Log in with a
  Kennung from [test_users.csv](src/main/resources/sigma/test_users.csv), for example `aahorn`
  (Student), `sfink` (Prüfer) or `bbutterblume` (Prüfungsamt), and the password `test`.
  [test-data](test-data/README.md) contains Excel files to upload, with the expected results.

Every push to `main` that passes all checks is deployed to the test system.
[deploy/README.md](deploy/README.md) explains how it is set up and used.
