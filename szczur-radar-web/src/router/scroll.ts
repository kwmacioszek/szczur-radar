// The router's scroll behaviour. Defining one makes vue-router set `history.scrollRestoration =
// 'manual'` for the whole app, so the browser restores nothing and every case is decided here:
// - the same path (the list's `?page`, the catalogue's keys, the overview's day): nothing, the view scrolls and moves
//   the focus itself;
// - both ends on one screen (a post opened in its panel over the list, or closed; a target's card opened over the
//   catalogue or the day's overview, closed, or a step to another target): nothing, the view stays mounted under the
//   panel, where it was
//   (router/screens.ts);
// - another path: the top of the page.
import type { RouterScrollBehavior } from 'vue-router'
import { withinOneScreen } from './screens'

export const scrollBehavior: RouterScrollBehavior = (to, from) => {
  if (to.path === from.path || withinOneScreen(to, from)) return false
  return { top: 0 }
}
