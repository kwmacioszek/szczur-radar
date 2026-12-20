# src/components — shared UI components

Shared Vue components of the SPA. Their catalogue is `/kitchen-sink` (`src/views/KitchenSinkView.vue`, dev only, `npm run dev`).

## Before writing UI in a view

- Check this directory and the kitchen sink first: buttons, icons, messages, badges, post rows, side panels, stances, filters, the scope switch, proportion bars, option groups, figure tiles, tables and the notification list already exist (`AppButton`, `AppIcon`, `StatusMessage`, `StatusBadge`, `PostRow`, `SidePanel`, `StanceText`, `FeedFilter`, `ScopeSwitch`, `ProportionBar`, `OptionGroup`, `FigureTile`, `DataTable`, `NotificationMenu`).
- A view's loading, empty state, load error and pager are `LoadingState`, `EmptyState`, `ErrorState` and `PagerNav`, never hand-made.

## Adding a component

- A new shared component goes here as `<Name>.vue` with `<Name>.test.ts` beside it (Vitest + `@vue/test-utils`, explicit imports from `'vitest'`) and onto `KitchenSinkView.vue` in a level-2 section of its own, which `visual/` screenshots by itself. `AuthLayout` is the exception: a page layout, not on the kitchen sink.
- Keep what the kitchen sink shows props-only; a data container wraps it (`AppShell` around `AppBar`, `NotificationBell` around `NotificationMenu`).
- An icon is `AppIcon` with an `IconName`; `ICON_NAMES` in `iconNames.ts` must equal the sprite's symbols (`AppIcon.test.ts`).
- Styles take tokens only; once a file is clean, add it to `CLEANED` in `src/styleContract.test.ts`.

Run: `npm test -- src/components`.
