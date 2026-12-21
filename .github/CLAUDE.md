# .github — the CI workflow

`workflows/ci.yml` is the only workflow. Railway's Wait for CI deploys a push to `main` only after its whole conclusion is green.

## Rules for a change of `ci.yml`

- Never path-filter the workflow (no `paths:` or `paths-ignore:` under `on:`): Wait for CI reads the whole workflow's conclusion, and a skipped workflow never blocks a deploy.
- A new test job goes into the `needs:` list of `railway-config`, so a red test skips the IaC apply and, through Wait for CI, the code deploy.
- A new job copies the shared `runs-on` expression verbatim (`CI_RUNNER_PR` / `CI_RUNNER_MAIN` / `CI_RUNNER` / `ubuntu-latest`). The repository is public and runs on GitHub's hosted `ubuntu-latest`: no `CI_RUNNER*` variable is set, on purpose. The self-hosted fallback pool is `tools/ci-runner/README.md`.
- A step that starts a named container removes it with `docker rm -f <name>` before and after: self-hosted runners are persistent.
- `railway-config`'s `timeout-minutes` stays under Railway's 2 h Wait for CI window.
- The `web-e2e` image tag equals the exact `@playwright/test` version in `szczur-radar-web/package.json`; bump both in one PR, or the step "Check Playwright version against the image" is red.
- CI never writes a visual baseline: a missing one is red, so run `npm run visual:update` locally.

## Where the rest lives

The plan gate, the deploy guard and the check after apply: `tools/deploy-gate/README.md`. Runbooks: `context/deployment/deploy-plan.md`, sections S-14 and S-21. Only a human merges to `main`.
