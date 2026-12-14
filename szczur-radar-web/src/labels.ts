// Polish labels for the API's closed value sets; an unknown value shows as is.
import type { PostItem } from './api/posts'
import type { TargetPeriod } from './api/targets'
import { dayMonthYear, instantOfDay, weekday } from './days'

export const labels: Record<string, Record<string, string>> = {
  relevance: {
    investment_related: 'inwestycyjny',
    not_investment_related: 'nie inwestycyjny',
    unclear: 'niejasny',
  },
  direction: {
    bullish: 'wzrostowo',
    bearish: 'spadkowo',
    neutral: 'neutralnie',
    mixed: 'mieszanie',
    not_expressed: 'bez stanowiska',
    unclear: 'niejasno',
  },
  flag: {
    missing_context: 'brak kontekstu',
    possible_sarcasm: 'możliwy sarkazm',
    insufficient_content: 'za mało treści',
    extraction_limit: 'limit ekstrakcji',
  },
  modifier: { humor: 'humor', promotion: 'promocja' },
  claimKind: {
    factual_claim: 'informacja',
    opinion: 'opinia',
    investment_thesis: 'teza inwestycyjna',
    question: 'pytanie',
    trade_action: 'działanie',
  },
  attribution: { author: 'autor', reported: 'przytoczone', unclear: 'nie wiadomo czyje' },
  targetKind: {
    company: 'spółka',
    asset: 'aktywo',
    sector: 'sektor',
    macro_topic: 'makro i rynek',
    other: 'inne',
    unknown: 'nieokreślony',
  },
  reference: {
    explicit: 'nazwany wprost',
    contextual: 'z kontekstu',
    ambiguous: 'niejednoznaczny',
    unresolved: 'nierozpoznany',
  },
  runKind: { range: 'zakres dat', retry: 'ponowienie resztek', posts: 'wybrane posty' },
  runStatus: {
    queued: 'w kolejce',
    running: 'trwa',
    succeeded: 'zakończony',
    partial: 'częściowo',
    failed: 'błąd',
    interrupted: 'przerwany',
  },
  interruptionCause: {
    deploy: 'nowe wdrożenie',
    restart: 'restart aplikacji',
    shutdown: 'zatrzymanie aplikacji',
    lost: 'utracona instancja',
  },
  stepStatus: { running: 'trwa', succeeded: 'zakończony', failed: 'błąd', interrupted: 'przerwany' },
  step: { fetch: 'pobranie', store: 'zapis', select: 'wybór', assess: 'ocena', summarize: 'podsumowanie' },
  failureClass: {
    provider_error: 'błąd dostawcy',
    timeout: 'przekroczony czas',
    invalid_structured_output: 'niepoprawna struktura odpowiedzi',
    schema_violation: 'niezgodność ze schematem',
    invalid_reference: 'błędne odwołanie',
    fabricated_evidence: 'zmyślony cytat',
    domain_invariant_violation: 'naruszenie reguł kontraktu',
  },
  source: { wykop: 'Wykop', reddit: 'Reddit' },
  sourceStatus: { succeeded: 'pobrane', empty: 'bez postów', failed: 'błąd' },
  qualityStatus: { ok: 'w normie', above_threshold: 'ponad progiem', not_enough_data: 'za mało danych' },
  postScope: { investment: 'Inwestycyjne', all: 'Wszystkie' },
  postOrder: { newest: 'od najnowszych', oldest: 'od najstarszych' },
  targetPeriod: { yesterday: 'Wczoraj', '7d': '7 dni', '30d': '30 dni' },
  targetOrder: { posts: 'liczba postów', name: 'nazwa' },
}

export function label(set: keyof typeof labels, value: string): string {
  return labels[set]?.[value] ?? value
}

/**
 * The period inside a sentence („{N} celów w postach z …”, „Żaden oceniony post z … nie wskazuje celu”): the catalogue's
 * subtitle and a target's card. Not a set of `labels`: a phrase of its own, not the name of the value.
 */
export const PERIOD_SINCE: Record<TargetPeriod, string> = {
  yesterday: 'wczoraj',
  '7d': 'ostatnich 7 dni',
  '30d': 'ostatnich 30 dni',
}

/** The period as a name, after a comma („…, ostatnie 7 dni”): the catalogue's table caption and a target's card. */
export const PERIOD_NAME: Record<TargetPeriod, string> = {
  yesterday: 'wczoraj',
  '7d': 'ostatnie 7 dni',
  '30d': 'ostatnie 30 dni',
}

/** How each source writes a channel's name; the API gives the name without the prefix. Not a label of `labels`. */
export const CHANNEL_PREFIXES: Record<string, string> = { wykop: '#', reddit: 'r/' }

/** Where a post came from, e.g. `Wykop · #gielda`; an unknown source shows as it came, its channel bare. */
export function postOrigin(source: string, channel: string): string {
  return `${label('source', source)} · ${CHANNEL_PREFIXES[source] ?? ''}${channel}`
}

/**
 * A post's original on its source's site: its `href` and host. Only an http(s) address becomes a link, so an address
 * like `javascript:` never reaches an `href`; anything else, or no address, is `null`.
 */
export function originalUrl(address: string | null | undefined): { href: string; host: string } | null {
  if (!address) return null
  try {
    const url = new URL(address)
    return url.protocol === 'https:' || url.protocol === 'http:' ? { href: url.href, host: url.hostname } : null
  } catch {
    return null
  }
}

/**
 * The word for a post's item type in each source's own vocabulary (source → item type → word). Wykop's words never
 * go to Reddit (PRD FR-023, Q-13). Not a set of `labels`: it is the product of two sets of values.
 */
export const ITEM_TYPE_WORDS: Record<string, Record<string, string>> = {
  wykop: { post: 'wpis', link: 'znalezisko', comment: 'komentarz' },
  reddit: { post: 'post', link: 'link', comment: 'komentarz' },
}

/** A post's type in its source's words, e.g. `znalezisko` on Wykop, `link` on Reddit; an unknown source or type shows as it came. */
export function postType(source: string | undefined, itemType: string): string {
  return (source === undefined ? undefined : ITEM_TYPE_WORDS[source]?.[itemType]) ?? itemType
}

/**
 * A post's title; without one (a Wykop entry, a comment), "{Type} użytkownika {author}" in its source's words, or the
 * type alone without an author. The heading of the post's panel and the name of its dialog.
 */
export function postTitle(post: Pick<PostItem, 'title' | 'source' | 'itemType' | 'author'>): string {
  if (post.title) return post.title
  const type = postType(post.source, post.itemType)
  const capitalized = type.charAt(0).toUpperCase() + type.slice(1)
  return post.author ? `${capitalized} użytkownika ${post.author}` : capitalized
}

const dateTime = new Intl.DateTimeFormat('pl-PL', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'Europe/Warsaw',
})

/** An instant as Warsaw date and time, e.g. `1.10.2026, 09:15`. */
export function formatDateTime(iso: string): string {
  return dateTime.format(new Date(iso))
}

const time = new Intl.DateTimeFormat('pl-PL', { hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Warsaw' })

/** An instant's Warsaw time of day, e.g. `09:41`: a post's time in the list of its day. */
export function formatTime(iso: string): string {
  return time.format(new Date(iso))
}

const date = new Intl.DateTimeFormat('pl-PL', { dateStyle: 'short', timeZone: 'Europe/Warsaw' })

/** The Warsaw calendar day of an instant, e.g. `1.10.2026`. */
export function formatDate(iso: string): string {
  return date.format(new Date(iso))
}

/** A day `yyyy-MM-dd` as `formatDate` writes it, e.g. `1.10.2026`, and without its year, e.g. `1.10`. */
function dayParts(day: string): { short: string; full: string; year: string } {
  const [year = '', month = '', dayOfMonth = ''] = day.split('-')
  const short = `${Number(dayOfMonth)}.${month}`
  return { short, full: `${short}.${year}`, year }
}

/** A day `yyyy-MM-dd` of the Warsaw calendar as `formatDate` writes it, from its text: `20.10.2026`, `1.10.2026`. */
export function formatDay(day: string): string {
  return dayParts(day).full
}

/**
 * The subtitle of the day's overview: the day `yyyy-MM-dd` of the Warsaw calendar with its day of the week and its date in
 * words, e.g. `wtorek, 20 października 2026` (ui-design.md, "Daty, godziny i liczby").
 */
export function formatWeekdayDate(day: string): string {
  const instant = instantOfDay(day)
  return `${weekday.format(instant)}, ${dayMonthYear.format(instant)}`
}

/**
 * The range of days of publication of the feed filter (`from`, `to`: days `yyyy-MM-dd` of the Warsaw calendar), in the
 * style of `formatDate` and from the text of the days, with no time zone: `11.10–12.10.2026`, across a year
 * `28.12.2026–3.01.2027`, one day `11.10.2026`, one bound `Od 11.10.2026` or `Do 12.10.2026`; nothing without either.
 * An en dash without spaces between the days (ui-design.md, "Daty, godziny i liczby").
 */
export function publicationRangeLabel(from?: string, to?: string): string {
  if (from && to) {
    const start = dayParts(from)
    const end = dayParts(to)
    if (from === to) return start.full
    return start.year === end.year ? `${start.short}–${end.full}` : `${start.full}–${end.full}`
  }
  if (from) return `Od ${dayParts(from).full}`
  if (to) return `Do ${dayParts(to).full}`
  return ''
}

const count = new Intl.NumberFormat('pl-PL')

/** A count as Polish text: a space every three digits from five digits on, e.g. `3134`, `12 345`. */
export function formatCount(value: number): string {
  return count.format(value)
}

/**
 * A share of `count` in `total` as the design writes a share of the stances: a whole percent, `45%` (ui-design.md, "Daty,
 * godziny i liczby"). Each share is rounded on its own (`Math.round`), so three shares of one whole may add up to 99% or
 * 101% (1, 1 and 1 of 3 are 33% each); a share above 0 that would round to 0 is `<1%`, so a stance that is there never
 * reads as none; none, or nothing to share, is `0%`.
 */
export function formatShare(count: number, total: number): string {
  if (count <= 0 || total <= 0) return '0%'
  const percent = Math.round((count * 100) / total)
  return percent === 0 ? '<1%' : `${percent}%`
}

const pluralRules = new Intl.PluralRules('pl-PL')

/** The Polish form for `count`: `one` (1), `few` (2–4, 22–24, …) or `many` (0, 5–21, …). */
export function plural(count: number, one: string, few: string, many: string): string {
  switch (pluralRules.select(count)) {
    case 'one':
      return one
    case 'few':
      return few
    default:
      return many
  }
}

const MINUTE = 60 * 1000
const HOUR = 60 * MINUTE
const DAY = 24 * HOUR

/**
 * How long ago `iso` was at `now` (ms since the epoch): `przed chwilą` under a minute (also for a time slightly
 * ahead of the browser's clock), `N min temu` under an hour, `N h temu` under a day, then the date and time.
 */
export function formatRelative(iso: string, now: number = Date.now()): string {
  const ago = now - new Date(iso).getTime()
  if (ago < MINUTE) return 'przed chwilą'
  if (ago < HOUR) return `${Math.floor(ago / MINUTE)} min temu`
  if (ago < DAY) return `${Math.floor(ago / HOUR)} h temu`
  return formatDateTime(iso)
}

/** A duration in ms, whole seconds down: `45 s`, `3 min 20 s`, `3 min`, `1 h 5 min`, `2 h`; below zero is `0 s`. */
export function formatDuration(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000))
  if (seconds < 60) return `${seconds} s`
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return seconds % 60 === 0 ? `${minutes} min` : `${minutes} min ${seconds % 60} s`
  const hours = Math.floor(minutes / 60)
  return minutes % 60 === 0 ? `${hours} h` : `${hours} h ${minutes % 60} min`
}
