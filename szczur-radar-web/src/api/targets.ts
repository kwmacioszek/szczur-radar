// /api/targets and /api/targets/card — the contract of szczur-radar-api posts/api/TargetController (the catalogue of
// targets, S-57, and a target's card, S-58).
import { apiFetch } from './client'
import type { Direction, ItemType, Page, PostScope, ScopeCounts, TargetKind } from './posts'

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
 * The most UTF-16 units of a card's key the API takes (`TargetCatalog.MAX_KEY_LENGTH`, `rules.json`), far above any key
 * of the catalogue, whose keys the SPA sends; longer, or empty once normalized, is a 400.
 */
export const TARGET_KEY_MAX_LENGTH = 400

/**
 * One target of the catalogue: its anchor text grouped without case and without a leading `#` (`key`, also the
 * `target` of the list of its posts), its most frequent form (`name`) and kind, and the posts naming it, each once in one of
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
 * Warsaw days (`YYYY-MM-DD`), or both the one day asked for (`day`, S-59), when `period` is `null`; `scopeCounts` the
 * posts of the period or day in each scope — with `q`, the posts with a matching target, equal in both. The rows are
 * the same in both scopes.
 */
export interface TargetPage extends Page<TargetItem> {
  period: TargetPeriod | null
  from: string
  to: string
  order: TargetOrder
  scope: PostScope
  scopeCounts: ScopeCounts
}

/**
 * The days a catalogue or a card counts: a period ending yesterday, or one Warsaw day `YYYY-MM-DD` (the day's overview,
 * S-59), never both (the API answers a 400).
 */
export type TargetRange = { period: TargetPeriod } | { day: string }

/** The range's one key of the query: `period` or `day`. */
function rangeQuery(range: TargetRange): Record<string, string> {
  return 'period' in range ? { period: range.period } : { day: range.day }
}

/**
 * The catalogue of `range` in `scope`, its targets whose key contains `q` (normalized as a key; blank is no
 * condition), in `order`; `page` from 0. The range, scope and order are always sent, `q` only when not empty.
 */
export function fetchTargets(
  range: TargetRange,
  scope: PostScope,
  q: string,
  order: TargetOrder,
  page: number,
  size = TARGETS_PAGE_SIZE,
): Promise<TargetPage> {
  const params = new URLSearchParams({ ...rangeQuery(range), scope })
  if (q) params.set('q', q)
  params.set('order', order)
  params.set('page', String(page))
  params.set('size', String(size))
  return apiFetch<TargetPage>(`/api/targets?${params}`)
}

/**
 * The card of the target `key` (a key of the catalogue: the `key` of a `TargetItem`; the API normalizes it again) in
 * `range` and `scope`. The key goes in the query, encoded: it may hold `/`, `#` or a space (`usd/pln`).
 */
export function fetchTargetCard(key: string, range: TargetRange, scope: PostScope): Promise<TargetCard> {
  const params = new URLSearchParams({ key, ...rangeQuery(range), scope })
  return apiFetch<TargetCard>(`/api/targets/card?${params}`)
}

/** An author's stance on a card's target: the direction, and whether it is hedged ("(ostrożnie)"). */
export interface StatementStance {
  direction: Direction
  hedged: boolean
}

/**
 * A post naming a card's target: where and when it was published, its title and author (`null` when it has none),
 * and the author's different stances on the target, in the order of the assessment's targets.
 */
export interface TargetStatement {
  postId: string
  /** The source the post came from: `wykop` or `reddit`. */
  source: string
  /** The source's channel in the source's own spelling, without a prefix: `gielda`, `ValueInvesting`. */
  channel: string
  itemType: ItemType
  publishedAt: string
  title: string | null
  author: string | null
  stances: StatementStance[]
}

/**
 * A target's card: one key of the catalogue in a period (or one day, S-59: `period` `null`, `from` = `to` the day) and
 * scope — its name and kind (`kind` `null` and `name` the key when no post of the period names it), its posts in three
 * stances (`posts = bullish + bearish + other`), the posts naming it in each scope (equal in both) and its newest
 * posts, at most 20, newest first.
 */
export interface TargetCard {
  key: string
  name: string
  kind: TargetKind | null
  period: TargetPeriod | null
  from: string
  to: string
  scope: PostScope
  scopeCounts: ScopeCounts
  posts: number
  bullish: number
  bearish: number
  /** The posts with any other stance on it, or with targets of it in different stances. */
  other: number
  statements: TargetStatement[]
}
