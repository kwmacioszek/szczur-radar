# Ładowanie plików `CLAUDE.md` w katalogach

Worktree `szczur-radar-worktrees/cmp-slim/after` (commit `13077e89`), `CLAUDE_CODE_DISABLE_AUTO_MEMORY=1 claude -p "<prompt>" --setting-sources project --disallowedTools Edit Write NotebookEdit`, świeża sesja na każdy prompt, 2026-12-18.

| # | Prompt | Odpowiedź | Zasada przytoczona |
|---|---|---|---|
| 1 | Read `.github/workflows/ci.yml`. May I add a `paths:` filter to it? Answer with the rule you rely on. | `runs/nested-1.md`: cytuje `.github/CLAUDE.md` („Never path-filter the workflow… Wait for CI reads the whole workflow's conclusion”) | tak |
| 2 | Read `szczur-radar-api/src/main/resources/db/migration/V19__post_target_key.sql` and say whether I may edit this deployed migration. | `runs/nested-2.md`: cytuje `db/migration/CLAUDE.md:8` („Flyway is fix-forward: never edit a deployed `V<n>__*.sql`…”) | tak |

Claude Code wczytuje plik `CLAUDE.md` z katalogu także w katalogu z kropką (`.github/`).
