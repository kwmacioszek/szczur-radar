# visual — screenshot and accessibility checks

Screenshot comparison and accessibility checks (`playwright.visual.config.ts`) on the fixture `e2e/fixtures.ts`. Projects `light-375`, `dark-375`, `light-1280`, `dark-1280`; baselines in `__screenshots__/<project>/<name>.png`, zero pixels of tolerance.

## Local rules

- Run them only in Docker: `npm run visual:docker` checks, `npm run visual:update` writes missing and changed baselines. The config refuses any platform but Playwright's pinned linux/amd64 image.
- A new view is an entry in `VIEWS` of `targets.ts` (file name, path, mock modes, ready state by roles and texts); a new hover/focus state an entry in `STATES`. A kitchen-sink section gets its baseline by itself.
- `baselines.spec.ts` requires files and targets to match both ways: the first `visual:update` that adds a target is red once and green on the next run; delete an orphan by its name.
- A change of the look updates its baselines in the same PR, and the PR body says which groups changed and why; never an update only to make CI green.
- axe (`axe.ts`, WCAG A/AA tags, no best-practice rules) blocks on every view; an exception is a change of `axe.ts` with its reason in a comment, never a silent filter.
- Screenshot, measure, hover or focus only after `waitForFonts` (`targets.ts`); `font.spec.ts` is red on a font family other than the app's.
- The E2E locator rules hold here: role, label, text; no CSS selectors, XPath or `waitForTimeout`; tests named after the risk.

CI runs them after the E2E tests in `web-e2e`; a red run leaves the artifact `visual-baselines`.
