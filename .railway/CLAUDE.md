# .railway — infrastructure as code

`railway.ts` declares every service, variable and bucket of the project. CI (`railway-config`) plans it, gates the plan with `tools/deploy-gate/gate.sh` and applies exactly that plan on the PR env or production; check a change locally with `railway config plan` first (`npm install` at the repo root for the SDK).

## Rules for a change of `railway.ts`

- The gate refuses anything destructive (`resource.delete`, `variable.delete`, `domain.delete`) and every source change of an existing service except `source.checkSuites → true`. Keep `checkSuites: true` on every GitHub source, the crons included.
- A variable the operator sets by hand is declared with `preserve()` (secrets) or matched by a pattern in `variables.ignore`; otherwise the plan on `main` proposes `variable.delete` and deploys stop. Never ignore a key the file declares (a plan error).
- A new declared variable is set on production just before its PR merges, while nothing else merges; a removed declaration's variable is deleted from production before the merge.
- A field the SDK does not know disappears silently with an empty plan: check it against `IntentServiceConfig` in `node_modules/railway/dist/*.d.ts`, and after apply in the live service config on production (Railway MCP `get-service-config` or the dashboard).
- In CI select the environment with a workspace token plus `RAILWAY_PROJECT_ID` / `RAILWAY_ENVIRONMENT_ID`, never `railway link`.

Runbooks: `context/deployment/deploy-plan.md`, sections S-14 and S-21; the lessons behind these rules: `context/foundation/lessons.md`.
