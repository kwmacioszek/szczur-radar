// The catalogue of targets in the address (`/targets?period=30d&scope=all&q=orlen&order=name&page=1`), so a refresh, a
// link and back/forward keep it. Read leniently, like the list's filter (feedFilter.ts): an unknown value is the
// default, a text the API would refuse is cut to what it takes, a page above the API's largest is the first. The
// defaults (`7d`, `investment`, `posts`, the first page, no text) write no key.
import type { LocationQuery, LocationQueryValue } from 'vue-router'
import type { PostScope } from './api/posts'
import type { TargetOrder, TargetPeriod } from './api/targets'
import { normalizeQuery, pageFromQuery, scopeFromQuery, scopeToQuery } from './feedFilter'

/** The periods in the order of the group „Okres” (posts/TargetPeriod). */
export const TARGET_PERIODS = ['yesterday', '7d', '30d'] as const satisfies readonly TargetPeriod[]

/** The orders the button „Kolejność: …” switches between (posts/TargetOrder). */
export const TARGET_ORDERS = ['posts', 'name'] as const satisfies readonly TargetOrder[]

/** The API's default period (TargetController): the address has no key for it. */
export const DEFAULT_PERIOD: TargetPeriod = '7d'

/** The API's default order: the most posts first. */
export const DEFAULT_ORDER: TargetOrder = 'posts'

/** What the catalogue shows: every key of its address, read. */
export interface TargetsQuery {
  period: TargetPeriod
  scope: PostScope
  /** The name searched for, as the API matches it; undefined is none. */
  q: string | undefined
  order: TargetOrder
  /** From 0. */
  page: number
}

/** The first value of a query key: `?q=a&q=b` gives `a`. */
function first(value: LocationQueryValue | LocationQueryValue[] | undefined): string | undefined {
  const found = Array.isArray(value) ? value[0] : value
  return found ?? undefined
}

function oneOf<T extends string>(values: readonly T[], value: string | undefined, fallback: T): T {
  return values.find((known) => known === value) ?? fallback
}

/** The catalogue in the address; an unknown period or order is the default, never sent. */
export function targetsFromQuery(query: LocationQuery): TargetsQuery {
  return {
    period: oneOf(TARGET_PERIODS, first(query.period), DEFAULT_PERIOD),
    scope: scopeFromQuery(query),
    q: normalizeQuery(first(query.q)),
    order: oneOf(TARGET_ORDERS, first(query.order), DEFAULT_ORDER),
    page: pageFromQuery(query),
  }
}

/** The address keys of the catalogue, only those that are not the default, in a fixed order. */
export function targetsToQuery(state: TargetsQuery): Record<string, string> {
  const query: Record<string, string> = {}
  if (state.period !== DEFAULT_PERIOD) query.period = state.period
  Object.assign(query, scopeToQuery(state.scope))
  const q = normalizeQuery(state.q)
  if (q) query.q = q
  if (state.order !== DEFAULT_ORDER) query.order = state.order
  if (state.page > 0) query.page = String(state.page)
  return query
}

/**
 * The catalogue with some keys changed. Another period, scope, name or order is another list, so it starts at its first
 * page; only a change of the page alone keeps the page asked for.
 */
export function withTargets(state: TargetsQuery, change: Partial<TargetsQuery>): TargetsQuery {
  const next = { ...state, ...change }
  const listChanged =
    next.period !== state.period ||
    next.scope !== state.scope ||
    normalizeQuery(next.q) !== normalizeQuery(state.q) ||
    next.order !== state.order
  return { ...next, q: normalizeQuery(next.q), page: listChanged ? 0 : next.page }
}

/** The same list: period, scope, name and order (not the page). */
export function sameTargetsList(a: TargetsQuery, b: TargetsQuery): boolean {
  return a.period === b.period && a.scope === b.scope && (a.q ?? '') === (b.q ?? '') && a.order === b.order
}
