# Contributing

How we work in this repository. The rules apply to developers and coding agents alike.

## Documents

Every document answers one question. State a fact in one place only and link to it from elsewhere.
The only exception are ADRs, whose context may briefly repeat requirements. When an ADR may be
changed is defined in [architecture, section 9](spec/architecture.md#9-architekturentscheidungen).

- [spec/requirements.md](spec/requirements.md): What should the system do for its users?
- [spec/architecture.md](spec/architecture.md): How is it built and operated? Only structure,
  principles and decisions. States a decision in one sentence and links to its ADR.
- [spec/ADR/](spec/ADR/): Why is it built this way and not another?
- [spec/user-stories.md](spec/user-stories.md): What is built in which order? Contains the details
  of each feature, for example file formats, thresholds, messages, special cases and tests.
  Does not repeat rules, but links to them.
- [spec/review.md](spec/review.md): How is a change reviewed?
- [spec/testplan.md](spec/testplan.md): How does the developer test the core functions by hand?
- [deploy/RELEASES.md](deploy/RELEASES.md): What changes with a version, and can the operators
  return to the previous one?
- This file: How do we work?

If documents contradict each other, the requirements and the architecture take precedence over the
user stories.

## Workflow

- The developer, and agents working for the developer, commit directly to `main`. A rule on GitHub
  protects `main`: everyone else needs a pull request with one approval and a successful `check`.
  Its branch has to be in this repository, because `check` does not run for forks.
- Tasks and their order are defined in the [user stories](spec/user-stories.md).
- [tools/impl-review-test](tools/impl-review-test) lets agents implement a task, review it and start
  the result locally: `tools/impl-review-test "Implement user story U5"`. The developer answers
  questions at the start and tests at the end. With `--multi`, several goals are implemented one
  after the other, until one needs the developer. `--help` explains the details.
- The developer takes responsibility for everything a coding agent writes.
- Only the developer publishes images and updates the test system, by hand
  ([deploy/README.md](deploy/README.md)). GitHub only runs the checks.
- A version only goes to production after the developer has released it.

## Production and credentials

- Coding agents have no access to the production system, its data or its credentials. This includes
  real data from the pilot. They use the test system only through the browser.
- Only the developer or the operators carry out steps on the production VM, never an agent.
- Credentials are stored only on the VM, never in the repository.
- Development, tests and the test system use invented data only.

## Database

The database is PostgreSQL. The user `sigma_migration` owns the database `sigma`, the user
`sigma_app` runs the application.

- **Local instance** (`tools/run-local start`): reachable only from this machine, without password.
  The port changes with every start, so read it from the file:
  `psql -h 127.0.0.1 -p "$(cat /tmp/sigma-local/postgres/port)" -U sigma_migration sigma`
- **Test system:** only the developer accesses this database directly. Agents use the test system
  only through the browser. The database runs in the container `sigma-db-1`. Run this on the host,
  not in the devcontainer: `docker exec -it sigma-db-1 psql -U sigma_migration -d sigma`
- **Passwords** of the test system are in `deploy/settings.env` on the server, never in the
  repository.
- Changes with `UPDATE` or `DELETE` on a running instance spoil a manual test. Read only, unless
  the developer asks otherwise.

## Definition of Done

A user story is done when all points that apply to it are met.

- **Criteria:** Every acceptance criterion is met and has at least one automated test, unless it is
  marked *(von Hand)*. Open manual checks are listed in `notes/manual-checks.md`, never in the
  user stories. The directory `notes` is local to the developer and not under version control.
- **Check command:** `./gradlew check` succeeds. For changes that affect only the deployment, the
  tests in `sigma.deploy` without the browser are enough, GitHub runs all of them after the push.
- **Permissions:** New actions are listed in the table of permissions
  ([requirements, section 2.2](spec/requirements.md#22-rechte)) and have tests for all roles,
  including the forbidden ones.
- **Writing actions:** A test checks the resulting events completely: type, old and new values,
  user, role used, Begründung and number.
- **Rejected actions:** A test checks that no event is created and that the stored data stays the
  same.
- **Event formats:** For each combination of event type and version, the repository contains an
  example file that is never changed or deleted. A test reads all examples and compares them with
  the expected object. New combinations are listed in [deploy/RELEASES.md](deploy/RELEASES.md).
  Until the first event in production, which is written in the pilot, a format and its example file
  may be changed in place. The test system is reset after such a change.
- **User interface:** New pages pass the axe check and can be operated with the keyboard.
- **Privacy:** Tests and test data contain only invented people. The rule for logs in
  [architecture, section 8.11](spec/architecture.md#811-logs-überwachung-und-benachrichtigung) also
  applies when errors occur, the rule for URLs in
  [section 8.7](spec/architecture.md#87-oberfläche-und-barrierefreiheit) also to redirects and
  downloads.
- **Documentation:** The conventions below are followed, and the documentation matches the new
  state.
- **Review:** The change has been reviewed according to [spec/review.md](spec/review.md). If it
  affects login, permissions, the event log, migrations, the assignment to a Matrikelnummer or
  existing tests, the commit message says so. The developer checks these commits before the release
  to production at the latest.

## Language

Domain terms are German everywhere, so that the university, the documentation and the code use the
same words (ubiquitous language). Everything else in the code is English.

- **German:** requirements, architecture documentation, ADRs, user stories, the Betriebsanleitung
  and the texts of the user interface.
- **English:** technical identifiers, comments, test names, log messages, script output, commit
  messages, technical documentation such as READMEs and this file, and instructions for coding
  agents (`CLAUDE.md`).
- **Domain terms** are not translated in English text either:
  `// A Bewertung may only be changed after the Abschluss.`
- A domain term is whatever the Prüfungsamt would say as well. The
  [glossary](spec/architecture.md#12-glossar) is authoritative, and new domain terms are added there
  first. If a term has a different name in the code, the glossary says so.
- **Identifiers** contain domain terms without umlauts, and without a linking "s" before a technical
  suffix: `Pruefungsblock`, `PruefungsblockRepository`, `BewertungController`. The "s" in
  `Pruefungsblock` is part of the German word.
- **Events and domain commands** have entirely German names: `BewertungGeaendert`, not
  `BewertungChanged`.
- **Terms for people:** Internal documentation and code use the masculine form. The user interface
  uses gender-neutral terms ("Studierende") or, where that is not possible, the Genderstern
  ("Prüfer*innen"). This applies to all texts that users see, including error messages, the Excel
  template and exports.

## Kotlin

[ktlint](https://pinterest.github.io/ktlint/) defines the formatting, `./gradlew check` fails if the
code deviates from it. `./gradlew ktlintFormat` corrects most deviations. The settings are in
[.editorconfig](.editorconfig).

Lines have at most 100 characters. `./gradlew check` also checks this for comments and strings,
which ktlint accepts at any length. They have to be wrapped by hand.

## Markdown

All Markdown files must be easy to read as plain text, without a preview.

- Lines have at most 100 characters, which `./gradlew check` checks. Exceptions are long links and
  code examples.
- Use tables only for short cells. Align the columns with spaces, and keep table rows within 100
  characters too.
- If the content does not fit into such a table, write a list, for example with the bold term at the
  start of each item.
- No HTML for formatting.

## Versions

The versions of images and tools are defined in [docker/versions.env](docker/versions.env), those of
libraries and Gradle plugins in [build.gradle.kts](build.gradle.kts).
