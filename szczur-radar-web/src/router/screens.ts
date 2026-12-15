// The screens of the router that more than one place has to tell apart. A screen is a view with a panel over it, both
// children of one route, so the view stays mounted under the panel:
// - the posts screen: the list (`posts`) and a post open in its panel over the list (`post`, the list's child route);
// - the targets screen: the catalogue (`targets`) and a target's card open in its panel over it (`target`, the
//   catalogue's child route, S-58);
// - the overview screen: the day's overview (`overview`) and a target's card of the day open in its panel over it
//   (`overview-target`, the overview's child route).
// Moving within a screen (a panel opened, closed, or a step to another post or target), or a change of its address keys
// (the catalogue's period, scope, name, order and page, the overview's day, scope and page, also under a card), neither
// scrolls the page (router/scroll.ts)
// nor reads the admin's notifications again (components/NotificationBell.vue), nor the date of the data
// (components/AppShell.vue): the view stays on the screen.
import type { RouteLocationNormalized } from 'vue-router'

type Named = Pick<RouteLocationNormalized, 'name'>

/** The route is the list of posts or a post open over it. */
export function isPostsScreen(route: Named): boolean {
  return route.name === 'posts' || route.name === 'post'
}

/** The route is the catalogue of targets or a target's card open over it. */
export function isTargetsScreen(route: Named): boolean {
  return route.name === 'targets' || route.name === 'target'
}

/** The route is the day's overview or a target's card of the day open over it. */
export function isOverviewScreen(route: Named): boolean {
  return route.name === 'overview' || route.name === 'overview-target'
}

/**
 * Both ends of a navigation are on one screen whose view stays mounted, so it is no page change for the reads of the
 * shell and the bell, nor a reason to scroll: the posts screen, the targets screen, or the overview screen.
 */
export function withinOneScreen(to: Named, from: Named): boolean {
  return (
    (isPostsScreen(to) && isPostsScreen(from)) ||
    (isTargetsScreen(to) && isTargetsScreen(from)) ||
    (isOverviewScreen(to) && isOverviewScreen(from))
  )
}
