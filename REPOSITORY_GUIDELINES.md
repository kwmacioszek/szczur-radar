# Repository Guidelines

Szczur Radar classifies investment posts from Wykop and Reddit with an LLM for invited users: a Spring Boot API, a Vue SPA and cron jobs in `tools/`, on Railway.

## Hard Rules

- `context/` is the planning trail: never overwrite or reformat it; never write to `context/archive/`.
- Check an FR's priority in `context/foundation/prd.md`: `must-have` first, `nice-to-have` only when asked. Flag code that contradicts the PRD; never resolve it silently.
- The SPA uses only the REST API: no database access or LLM calls from the browser (FR-032).
- No public registration and no automated email: accounts come from operator commands.
- A new data source changes only acquisition and mapping to the shared model (`szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md`).
- Secrets (activation links, `LLM_API_KEY`, `NTFY_*`) never go into the repo, issues or logs. Production's are sealed, never copied to CI or PR envs; local keys come only from the shell.
- A Railway variable set by hand gets `preserve()` or a `variables.ignore` pattern (`.railway/CLAUDE.md`); a newly declared one is set on production just before its merge.
- Only a human merges to `main`: get CI and PR env green, then hand over; never `gh pr merge` or push to `main`. While a pipeline run is `RUNNING`: no merge, no push to its PR branch; no merge 00:30–01:30 UTC.
- One change = one branch `feature/<change-id>` from freshly fetched `origin/main` with the change folder in its first commit, one PR with `Refs #<issue>` in its body, one issue (`S-NN` for a slice). Comment on it at start, milestones, blockers; close it only after production verification.

## Commands

- `cd szczur-radar-api && ./mvnw -B verify`: all tests (Docker). Running and operator commands: `szczur-radar-api/README.md`.
- `cd szczur-radar-web && npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker`: `szczur-radar-web/package.json`.

## Where the rules live

- API: `szczur-radar-api/CLAUDE.md`, `szczur-radar-api/src/main/resources/db/migration/CLAUDE.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/CLAUDE.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/CLAUDE.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/llm/CLAUDE.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/agents/assessor/CLAUDE.md`, `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/CLAUDE.md`.
- SPA: `szczur-radar-web/CLAUDE.md`, `szczur-radar-web/src/contract/CLAUDE.md`, `szczur-radar-web/src/components/CLAUDE.md`, `szczur-radar-web/e2e/CLAUDE.md`, `szczur-radar-web/visual/CLAUDE.md`.
- Deployment: `.github/CLAUDE.md`, `.railway/CLAUDE.md`, `context/deployment/deploy-plan.md`.
- Planning: `context/foundation/CLAUDE.md`.
- Tools: `tools/db-backup/README.md`, `tools/pipeline-trigger/README.md`, `tools/healthchecks/README.md`, `tools/deploy-gate/README.md`, `tools/ci-runner/README.md`, `tools/design-check/README.md`.

## Keeping this file small

Only repo-wide rules needed before opening any file, and enforced by no test, belong here. A directory's rule goes into its `CLAUDE.md` (≤ 250 words), also when a skill appends to the agent rules file (e.g. `/10x-ui`: `szczur-radar-web/CLAUDE.md`). A slice's description and history go to `context/deployment/deploy-plan.md` and its change folder; a slice plan has no step adding to this file.
