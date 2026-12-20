# szczur-radar-web — Vue SPA

Vue 3 + TypeScript SPA; repo-wide rules in the root `REPOSITORY_GUIDELINES.md`, nested guides in `src/contract/`, `src/components/`, `e2e/`, `visual/`.

## Local rules

- A new logged-in view is a child of the `AppShell` route in `src/router/index.ts` with `meta.section` and `meta.column` (`narrow` / `wide`). It renders only content: no own `<main>`, bar or width container.
- Shared state lives in plain modules (`src/auth/session.ts`, `src/notificationsStore.ts`): no store library.
- Look and layout follow `context/foundation/ui-design.md`. A screen uses `src/style.css` tokens and `src/components/`, never prototype values. A design change edits `ui-design.md` first, accepted by the owner on screenshots; no silent deviation.
- A new colour role: its pair goes into `context/foundation/ui-design/pairs.json` first, then `src/contrastPairs.json` (4.5:1 text, 3.0:1 interface, both themes).
- Run `design-check app` (`tools/design-check/`) after changing the design, `src/style.css`, `src/contrastPairs.json`, the icon sprite or `public/fonts/`; no CI job runs it.
- Form fields (`input` text/email/password/search/date, `select`, checkbox) share one global style in `src/style.css`; views add none, a new field type joins its explicit list.
- No colour literals, palette classes or arbitrary values; font sizes, spacing and radii from `--font-size-*`, `--space-*`, `--radius*`. `src/styleContract.test.ts` enforces it for its `CLEANED` files.

## Workflow

- UI work on an existing view goes through `/10x-ui`; a new SPA flow gets an E2E test through `/10x-e2e`.
- Manual screenshots (`dev/mock-api.js`, both themes, 375 px) cover what baselines miss: each of the 7 states (default, hover, focus-visible, disabled, error, empty, loading) gets a shot or N/A with a reason.
