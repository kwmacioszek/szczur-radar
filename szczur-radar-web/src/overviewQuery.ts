// The day's overview in the address (`/?day=2026-10-12&scope=all&page=1`), so a refresh, a link and back/forward keep
// it. Read leniently, like the catalogue's keys (targetsQuery.ts): a day that is none (`isDay`, the API's rule) or one
// after yesterday is yesterday, the latest day the overview shows; the scope and the page of the table of the day's
// targets as the other lists read them. The defaults (yesterday, `investment`, the first page) write no key, so the
// overview of yesterday has the address `/`.
import { type Ref, readonly, ref } from 'vue'
import type { LocationQuery } from 'vue-router'
import type { PostScope } from './api/posts'
import type { TargetRange } from './api/targets'
import { warsawYesterday } from './days'
import { first, isDay, pageFromQuery, scopeFromQuery, scopeToQuery } from './feedFilter'

/** What the overview shows: every key of its address, read. */
export interface OverviewQuery {
  /** A Warsaw day `YYYY-MM-DD`, at the latest yesterday. */
  day: string
  scope: PostScope
  /** The page of the table of the day's targets, from 0. */
  page: number
}

/**
 * The overview in the address at `yesterday` (the Warsaw day before today, `YYYY-MM-DD`): a day that is none, or one
 * after yesterday, is yesterday; days `YYYY-MM-DD` of four-digit years compare as text.
 */
export function overviewFromQuery(query: LocationQuery, yesterday: string): OverviewQuery {
  const day = first(query.day)
  return {
    day: isDay(day) && day <= yesterday ? day : yesterday,
    scope: scopeFromQuery(query),
    page: pageFromQuery(query),
  }
}

/** The address keys of the overview at `yesterday`, only those that are not the default, in a fixed order. */
export function overviewToQuery(state: OverviewQuery, yesterday: string): Record<string, string> {
  const query: Record<string, string> = {}
  if (state.day !== yesterday) query.day = state.day
  Object.assign(query, scopeToQuery(state.scope))
  if (state.page > 0) query.page = String(state.page)
  return query
}

const yesterday = ref(warsawYesterday(new Date()))

/**
 * Yesterday in Warsaw for the overview and a target's card over it: one value for both, so the card counts the day of
 * the table under it also after midnight. The overview reads it anew when it opens and when its tab becomes visible
 * again (`refreshOverviewYesterday`), never on a navigation inside the screen, which keeps the day the user sees.
 */
export const overviewYesterday: Readonly<Ref<string>> = readonly(yesterday)

/** Yesterday in Warsaw at `now`, for the overview and a target's card over it. */
export function refreshOverviewYesterday(now: Date = new Date()): void {
  yesterday.value = warsawYesterday(now)
}

/**
 * The day the overview in the address shows, as the days a target's card over it counts (the props of the route
 * `overview-target`, views/TargetPanel.vue): at the overview's own yesterday, `overviewYesterday`.
 */
export function overviewRange(query: LocationQuery): TargetRange {
  return { day: overviewFromQuery(query, yesterday.value).day }
}
