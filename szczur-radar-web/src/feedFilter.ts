// The feed filter in the address
// (`/?search=orlen&target=orlen&q=cdr&kind=company&direction=bullish&from=2026-10-11&to=2026-10-12&order=oldest`), so a
// refresh, a link and back/forward keep it. Read leniently: a hand-made link drops what the API would refuse with a 400
// (an unknown value, a U+0000 in the text, more words of the search than the API takes, a target's key that is empty
// once normalized or longer than the API takes, a page above the API's largest, a day that is none, a reversed range,
// an order the API does not know).
import type { LocationQuery, LocationQueryValue } from 'vue-router'
import { DIRECTIONS, MAX_PAGE, type PostFilter, type PostScope, TARGET_KINDS } from './api/posts'
import { TARGET_KEY_MAX_LENGTH } from './api/targets'
import { normalizeWhitespace, WHITE_SPACE } from './whitespace'

/** The API's limit for `q` (PostController, `@Size(max = 100)`). */
export const MAX_QUERY_LENGTH = 100

/** The most words of the feed's search, the API's (`PostFilter.MAX_SEARCH_WORDS`, `limits.feedSearchMaxWords`). */
export const MAX_SEARCH_WORDS = 10

/** The first value of a query key: `?q=a&q=b` gives `a`. Shared with targetsQuery.ts. */
export function first(value: LocationQueryValue | LocationQueryValue[] | undefined): string | undefined {
  const found = Array.isArray(value) ? value[0] : value
  return found ?? undefined
}

/** The value if it is one of `values`, else undefined (the caller's default). Shared with targetsQuery.ts. */
export function oneOf<T extends string>(values: readonly T[], value: string | undefined): T | undefined {
  return values.find((known) => known === value)
}

/**
 * White space at either end, from the set of contract-v2.md §10 that the API strips
 * (`text/Whitespace.java`). `String.trim()` is a different set: it keeps U+0085 and U+001C–U+001F and
 * drops U+FEFF, so a link with one of them would be a filter here and none in the API.
 */
const EDGE_WHITE_SPACE = new RegExp(`^[${WHITE_SPACE}]+|[${WHITE_SPACE}]+$`, 'g')

function strip(text: string): string {
  return text.replace(EDGE_WHITE_SPACE, '')
}

/**
 * The text as the API matches it: U+0000 dropped (Postgres text cannot hold it, the API answers a 400:
 * `PostController`, `@Pattern("[^\\x00]*")`), white space at both ends dropped, at most 100 characters, and
 * undefined when nothing is left (blank is no condition).
 */
export function normalizeQuery(text: string | undefined): string | undefined {
  const trimmed = text === undefined ? undefined : strip(strip(text.replaceAll('\u0000', '')).slice(0, MAX_QUERY_LENGTH))
  return trimmed ? trimmed : undefined
}

/**
 * A text the rule of a target's key (`text/AnchorText`) makes empty: only `#` and white space of §10, which it takes
 * off at the start. A check of emptiness, not the rule: NFC and lower case neither make nor take those characters.
 */
const NO_KEY = new RegExp(`^[#${WHITE_SPACE}]*$`)

/**
 * A target's key as the list sends it (`target`, a key of `/api/targets` from a card's link): as it is, never
 * normalized here — the API normalizes it by the rule of a target's key —, but undefined where the API would answer a
 * 400: empty once normalized (blank, or only `#` and the white space of §10: `#`, `# #`), with a U+0000, or longer
 * than `TARGET_KEY_MAX_LENGTH` UTF-16 units.
 */
function targetKey(text: string | undefined): string | undefined {
  if (text === undefined || text.includes('\u0000') || text.length > TARGET_KEY_MAX_LENGTH) return undefined
  return NO_KEY.test(text) ? undefined : text
}

const DAY = /^(\d{4})-(\d{2})-(\d{2})$/

/** The latest year of a day of publication, the API's (`PublicationDay.MAX_YEAR`, `limits.dayMaxYear`); the earliest is 1. */
export const DAY_MAX_YEAR = 9999

function daysInMonth(year: number, month: number): number {
  if (month === 2) return (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0 ? 29 : 28
  return [4, 6, 9, 11].includes(month) ? 30 : 31
}

/**
 * A day of the range of publication (`from`, `to`) as the API reads it (`PostController`): exactly `yyyy-MM-dd`, a real
 * day of the calendar, a year from 0001 to 9999.
 */
export function isDay(value: string | null | undefined): value is string {
  const match = value === null || value === undefined ? null : DAY.exec(value)
  if (!match) return false
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])]
  return year >= 1 && year <= DAY_MAX_YEAR && month >= 1 && month <= 12 && day >= 1 && day <= daysInMonth(year, month)
}

/**
 * What is wrong with a range of days: `reversed` when both are days and `from` comes after `to` (the API's 400), else
 * nothing; an absent bound is none. Days `yyyy-MM-dd` of four-digit years compare as text.
 */
export function dateRangeError(from: string | undefined, to: string | undefined): 'reversed' | null {
  return isDay(from) && isDay(to) && from > to ? 'reversed' : null
}

/**
 * The words of the feed's search, as the API splits them (`PostFilter.searchWords`): the text normalized by the white
 * space set of §10, split at the spaces, in the order written; no text is no word.
 */
export function searchWords(text: string): string[] {
  const normalized = normalizeWhitespace(text)
  return normalized === '' ? [] : normalized.split(' ')
}

/** A filter without the absent keys, so two equal filters have the same keys. */
function compact(filter: PostFilter): PostFilter {
  const result: PostFilter = {}
  if (filter.search) result.search = filter.search
  if (filter.target) result.target = filter.target
  if (filter.q) result.q = filter.q
  if (filter.kind) result.kind = filter.kind
  if (filter.direction) result.direction = filter.direction
  if (filter.from) result.from = filter.from
  if (filter.to) result.to = filter.to
  if (filter.order) result.order = filter.order
  return result
}

/**
 * The filter in the address; unknown values are dropped, never sent. A day that is none is dropped, and a reversed
 * range as a whole: half of it would be a range nobody asked for. Only `oldest` is another order: `newest`, an empty and
 * an unknown one are the default, no key, as the scope's (`scopeFromQuery`).
 */
export function filterFromQuery(query: LocationQuery): PostFilter {
  const search = normalizeQuery(first(query.search))
  const from = first(query.from)
  const to = first(query.to)
  const range = dateRangeError(from, to) === null
  return compact({
    // More words than the API takes are dropped whole, as it would answer a 400.
    search: search !== undefined && searchWords(search).length <= MAX_SEARCH_WORDS ? search : undefined,
    target: targetKey(first(query.target)),
    q: normalizeQuery(first(query.q)),
    kind: oneOf(TARGET_KINDS, first(query.kind)),
    direction: oneOf(DIRECTIONS, first(query.direction)),
    from: range && isDay(from) ? from : undefined,
    to: range && isDay(to) ? to : undefined,
    order: first(query.order) === 'oldest' ? 'oldest' : undefined,
  })
}

/**
 * The page in the address (`?page=`, from 0), so a refresh keeps it. What is not a page, and a page above the
 * API's largest (`MAX_PAGE`, which answers a 400), is the first page.
 */
export function pageFromQuery(query: LocationQuery): number {
  const value = Number.parseInt(first(query.page) ?? '0', 10)
  return Number.isFinite(value) && value > 0 && value <= MAX_PAGE ? value : 0
}

/** The address keys of the filter, only those with a value. */
export function filterToQuery(filter: PostFilter): Record<string, string> {
  const query: Record<string, string> = {}
  for (const [key, value] of Object.entries(compact(filter))) query[key] = value
  return query
}

/**
 * The filter has a condition, so its empty result is "Brak postów dla tych filtrów" and its count "Pasujące do filtra".
 * The order is none: it narrows nothing, so a list only in another order is the list without a filter.
 */
export function isFilterActive(filter: PostFilter): boolean {
  return Boolean(filter.search || filter.target || filter.q || filter.kind || filter.direction || filter.from || filter.to)
}

/**
 * The filter's keys in the order of the markers over the list. `search` is the words of the search over the list, no
 * field of the filter's panel: it has a marker and "Wyczyść filtry" takes it off, but "Filtry: N" counts only the keys
 * of `panelFilterKeys`. `target` is a target's key, exactly, from a target's card ("Wszystkie posty o …"), after the
 * words and before the rest: no field of the panel either, so not counted, but its marker "Cel: orlen" and "Wyczyść
 * filtry" take it off. `date` is the range of publication, its two address keys `from` and `to` as one filter: counted
 * once in "Filtry: N", one marker, taken off whole. It is no key of `PostFilter`, of the address or of the API.
 * `order` is the order of the list (S-54), last: a field of the panel with its marker, which "Wyczyść filtry" takes off
 * back to the default, but "Filtry: N" does not count it, as it narrows nothing.
 */
export const FILTER_KEYS = ['search', 'target', 'q', 'kind', 'direction', 'date', 'order'] as const

export type FilterKey = (typeof FILTER_KEYS)[number]

/** The keys with a value, in the order of `FILTER_KEYS`: an empty key is no filter, and is not counted. */
export function activeFilterKeys(filter: PostFilter): FilterKey[] {
  return FILTER_KEYS.filter((key) => (key === 'date' ? Boolean(filter.from || filter.to) : Boolean(filter[key])))
}

/**
 * The keys of the filter's panel that narrow the list: `activeFilterKeys` without `search` and `target` (no fields of
 * the panel) and `order` (it narrows nothing), the number in "Filtry: N".
 */
export function panelFilterKeys(filter: PostFilter): FilterKey[] {
  return activeFilterKeys(filter).filter((key) => key !== 'search' && key !== 'target' && key !== 'order')
}

/**
 * The filter without one of its keys; the others stay as they are. `date` takes off both days of the range, `order` gives
 * the default order back.
 */
export function withoutFilterKey(filter: PostFilter, key: FilterKey): PostFilter {
  const rest = compact(filter)
  if (key === 'date') {
    delete rest.from
    delete rest.to
  } else {
    delete rest[key]
  }
  return rest
}

export function sameFilter(a: PostFilter, b: PostFilter): boolean {
  return (
    (a.search ?? '') === (b.search ?? '') &&
    (a.target ?? '') === (b.target ?? '') &&
    (a.q ?? '') === (b.q ?? '') &&
    a.kind === b.kind &&
    a.direction === b.direction &&
    (a.from ?? '') === (b.from ?? '') &&
    (a.to ?? '') === (b.to ?? '') &&
    a.order === b.order
  )
}

/**
 * The scope of the list in the address (`?scope=all`, FR-007), read and written like the filter but not part of it: it
 * is no key of `PostFilter`, never counted in "Filtry: N", has no marker, and "Wyczyść filtry" leaves it as it is. Only
 * `all` is another scope: no key, `investment` and an unknown value are the default.
 */
export function scopeFromQuery(query: LocationQuery): PostScope {
  return first(query.scope) === 'all' ? 'all' : 'investment'
}

/** The address key of the scope: none for the default, as the filter has no key without a value. */
export function scopeToQuery(scope: PostScope): Record<string, string> {
  return scope === 'all' ? { scope: 'all' } : {}
}
