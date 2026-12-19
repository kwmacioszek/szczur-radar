# db/migration — the Flyway schema

Flyway owns the schema; Hibernate only validates it. Railway runs `java -jar … migrate` as the API's pre-deploy, so a migration reaches production with its merge.

## Adding a migration

- Name it `V<n>__<snake_case>.sql` with the next free number (see `V19__post_target_key.sql`); only `V*.sql` files are migrations.
- Flyway is fix-forward: never edit a deployed `V<n>__*.sql`, add a new migration. The last resort is a restore of the daily dump (`context/deployment/deploy-plan.md`, section F-01).
- An entity change comes with its migration: `JpaSchemaIT` validates every entity against the migrated schema.
- A new table is classified in `tools/db-backup/tables.sh` (`counted` or `present`) in the same PR, or `db-backup-test` is red.
- A column holding an enum gets a `CHECK` equal to the enum's values and an entry in the registry of `persistence/ClosedSetsIT`.
- A new source is one migration adding it to the four source `CHECK` sets: `posts.source`, `raw_payloads.source`, `pipeline_runs.sources` and `pipeline_run_sources.source`.
- A SQL function copying a Java rule must not depend on the database's locale (backups restore in `C.UTF-8`): `target_key()` uses the builtin collation `pg_unicode_fast`, and `text/TargetKeyRuleIT` compares it with `text/AnchorText`. A change of `search_fold` changes `searchFold` of `szczur-radar-web/src/contract/rules.json` too.
- `V17`'s backfill is a frozen copy of `posts/PostFacts`, compared by `persistence/V17BackfillIT`: a change of the scope rule in `PostFacts` turns it red.
