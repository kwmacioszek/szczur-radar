No, you shouldn't edit it. The repo rules say so in two places:

- The file's own header, `V19__post_target_key.sql:26`: *"Fix-forward: never edit a migration once deployed; correct it with a new one."*
- `szczur-radar-api/src/main/resources/db/migration/CLAUDE.md:8`: *"Flyway is fix-forward: never edit a deployed `V<n>__*.sql`, add a new migration. The last resort is a restore of the daily dump (`context/deployment/deploy-plan.md`, section F-01)."*

It would also break production. Flyway stores a checksum for every migration it has applied. Railway runs `migrate` before each deploy, so an edited V19 would fail validation with a checksum mismatch and stop the deploy. The production schema would also stay as the old V19 built it, so your edit would never reach it.

**What to do instead:** add `V20__<snake_case>.sql`, using the next free number. For V19's objects that means:

- **To change the `target_key()` function:** use `CREATE OR REPLACE FUNCTION target_key(...)` with the same signature. The stored generated column `post_targets.target_key` won't recompute on its own. Existing rows keep their old keys until you rewrite the column, for example by dropping and re-adding it with `GENERATED ALWAYS AS (target_key(quote)) STORED`. Also recreate the index `ix_post_targets_target_key`.
- **Keep the rules that V19's function already follows:** use `pg_unicode_fast` so the function doesn't depend on the database's locale. Update `text/AnchorText.normalize` in the same change, because `text/TargetKeyRuleIT` checks that the SQL and the Java agree.
- **Plan for the table lock:** like V19's `ALTER`, rewriting the column takes an `ACCESS EXCLUSIVE` lock on `post_targets`. Reads of the target catalogue and the filtered post list wait until it finishes.
