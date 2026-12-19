# szczur-radar-api — Spring Boot backend

Packages, commands and settings: `README.md`. Each package with its own rules has a `CLAUDE.md`, as has `src/main/resources/db/migration/`.

## Local rules

- Every route needs a session (deny-by-default, `config/SecurityConfig`). A public route is permitted there and listed, with its reason, in `PUBLIC_ROUTES` of `AuthorizationCompletenessIT`; routes are `@RequestMapping` only (a `RouterFunction` bean is red).
- Admin-only routes live under `/api/admin/` (`AdminRoleIT`: 403 for a user). A `/internal/**` route takes only the cron's token (`InternalPipelineRunWithoutTokenIT`).
- Closed value sets are enums; a stored one has a `CHECK` equal to its values and an entry in the registry of `ClosedSetsIT`.
- Hibernate never touches the schema (`ddl-auto=none`): an entity change needs a Flyway migration, validated by `JpaSchemaIT`.
- A new error path nothing else reports gets its own `AlertEvent`, raised through `OperatorAlertQueue`.
- Parallel code takes its own executor: in a container `availableProcessors()` may return 1.

## Tests

- `./mvnw -B verify`: `*Test` without Spring or Docker, `*IT` with Testcontainers Postgres 18 (needs Docker).
- External answers are real payloads in `src/test/resources/fixtures/<service>/`.
- A PR-env check the fakes can replay is a scenario in `scenario/PrEnvScenariosIT`, not a click. Record its days with the key only from the shell (`source ~/.config/szczur-radar/openrouter.env`), never in a file (`fixtures/llm/scenario-days/README.md`).
- A new test that waits on threads or time goes into PIT's `excludedTestClasses` in `pom.xml`. A surviving mutant is killed or registered in `mutation/AcceptedMutants`.
- With IntelliJ's MCP available, use it for inspections and unit tests; the gates stay `./mvnw`.
