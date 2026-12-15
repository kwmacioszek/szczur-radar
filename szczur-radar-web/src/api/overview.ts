// /api/overview — the contract of szczur-radar-api posts/api/OverviewController (the day's overview, S-59).
import { apiFetch } from './client'
import type { PostScope, ScopeCounts, TargetKind } from './posts'
import type { TargetStatement } from './targets'

/** A source's posts of the day in the overview's scope: a source with at least one, in the API's order. */
export interface SourcePosts {
  /** The source's value: `wykop` or `reddit`. */
  source: string
  posts: number
}

/**
 * One of the day's first targets: its row of the day's catalogue (`/api/targets?day=`, order `posts`) — its key, most
 * frequent form and kind, and its posts in three stances, `posts = bullish + bearish + other` — and its newest posts,
 * at most 3, newest first, as a target's card shows them.
 */
export interface DayTarget {
  key: string
  name: string
  kind: TargetKind
  posts: number
  bullish: number
  bearish: number
  /** The posts with any other stance on it, or with targets of it in different stances. */
  other: number
  statements: TargetStatement[]
}

/**
 * The overview of one Warsaw day (`YYYY-MM-DD`): the day's posts in both scopes and of each source in `scope` (they add
 * up to the scope's count), the targets of the day's catalogue and their stances — each pair (post, target) once in
 * one of three, so `stances = bullish + bearish + other` —, its first three targets as cards, and for a day without a
 * post of either scope the latest earlier day with one (`null` otherwise, or without such a day).
 */
export interface DayOverview {
  day: string
  scope: PostScope
  scopeCounts: ScopeCounts
  sources: SourcePosts[]
  targets: number
  stances: number
  bullish: number
  bearish: number
  other: number
  top: DayTarget[]
  earlierDay: string | null
}

/** The overview of the Warsaw day `day` (`YYYY-MM-DD`) in `scope`; both always sent. */
export function fetchOverview(day: string, scope: PostScope): Promise<DayOverview> {
  const params = new URLSearchParams({ day, scope })
  return apiFetch<DayOverview>(`/api/overview?${params}`)
}
