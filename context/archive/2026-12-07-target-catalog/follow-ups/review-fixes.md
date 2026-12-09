# Follow-ups from the implementation review (S-57)

Source: `context/changes/target-catalog/reviews/impl-review.md`.

## F7: one pill look, not two copies (for S-58)

- **Where:** `szczur-radar-web/src/components/OptionGroup.vue:44-78` and `ScopeSwitch.vue:50-83` define the same styles for the pill, the options and `aria-pressed`. S-57 left `ScopeSwitch` unchanged on purpose, to keep its baselines.
- **What to do:** rebuild `ScopeSwitch` on top of `OptionGroup`. Give each option an optional count ("Inwestycyjne N"), or use a slot. Then only one component holds the styles. Do it in S-58, which uses both components.
- **Done when:**
  - `ScopeSwitch` no longer has its own pill styles;
  - the `ScopeSwitch` and `OptionGroup` tests pass unchanged, together with E2E;
  - the baselines change only where the look really changes, and the PR body says which ones.
