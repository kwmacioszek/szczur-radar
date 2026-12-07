// /api/targets — the contract of szczur-radar-api posts/api/TargetController (the catalogue of targets, S-57).
import { apiFetch } from './client'
import type { Page, PostScope, ScopeCounts, TargetKind } from './posts'

/**
 * The period of the catalogue — posts/TargetPeriod: whole Warsaw days ending yesterday, both included: `yesterday`
 * D-1, `7d` D-7…D-1, `30d` D-30…D-1. A post is in it by its `publishedAt`.
 */
export type TargetPeriod = 'yesterday' | '7d' | '30d'

/** The order of the catalogue — posts/TargetOrder: `posts` the most posts first, `name` by name; both Polish. */
export type TargetOrder = 'posts' | 'name'

/** The `size` the catalogue asks for. */
export const TARGETS_PAGE_SIZE = 50

/**
 * One target of the catalogue: its anchor text grouped without case and without a leading `#` (`key`, also the `q`
 * of the list of its posts), its most frequent form (`name`) and kind, and the posts naming it, each once in one of
 * three stances, so `posts = bullish + bearish + other`.
 */
export interface TargetItem {
  key: string
  name: string
  kind: TargetKind
  posts: number
  bullish: number
  bearish: number
  /** The posts with any other stance on it, or with targets of it in different stances. */
  other: number
}

/**
 * A page of the catalogue: `total` counts the targets after `q`; `from` and `to` are the period's first and last
 * Warsaw days (`YYYY-MM-DD`); `scopeCounts` the posts of the period in each scope — with `q`, the posts with a
 * matching target, equal in both. The rows are the same in both scopes.
 */
export interface TargetPage extends Page<TargetItem> {
  period: TargetPeriod
  from: string
  to: string
  order: TargetOrder
  scope: PostScope
  scopeCounts: ScopeCounts
}

/**
 * The catalogue of `period` in `scope`, its targets whose key contains `q` (normalized as a key; blank is no
 * condition), in `order`; `page` from 0. Period, scope and order are always sent, `q` only when not empty.
 */
export function fetchTargets(
  period: TargetPeriod,
  scope: PostScope,
  q: string,
  order: TargetOrder,
  page: number,
  size = TARGETS_PAGE_SIZE,
): Promise<TargetPage> {
  const params = new URLSearchParams({ period, scope })
  if (q) params.set('q', q)
  params.set('order', order)
  params.set('page', String(page))
  params.set('size', String(size))
  return apiFetch<TargetPage>(`/api/targets?${params}`)
}
