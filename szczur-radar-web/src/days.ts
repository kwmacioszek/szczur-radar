// Days of the Warsaw calendar, the days of every date of the application (ui-design.md, "Daty, godziny i liczby"): the
// day of an instant, a day before or after another, yesterday, and the Intl parts that write a day in words. One place
// for the list's days (postDays.ts), the day's subtitle (labels.ts) and the day's overview (overviewQuery.ts).

export const TIME_ZONE = 'Europe/Warsaw'

/** `en-CA` writes a day as `YYYY-MM-DD`. */
const dayKey = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: TIME_ZONE })

/** „20 października”: a day and its month in words. */
export const dayMonth = new Intl.DateTimeFormat('pl-PL', { day: 'numeric', month: 'long', timeZone: TIME_ZONE })
/** „20 października 2026”. */
export const dayMonthYear = new Intl.DateTimeFormat('pl-PL', {
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  timeZone: TIME_ZONE,
})
/** „wtorek”: the day of the week, lower case. */
export const weekday = new Intl.DateTimeFormat('pl-PL', { weekday: 'long', timeZone: TIME_ZONE })

const DAY_MS = 24 * 60 * 60 * 1000

/** The Warsaw day of an instant, `YYYY-MM-DD`. */
export function warsawDay(instant: Date): string {
  return dayKey.format(instant)
}

/**
 * The day `days` calendar days after `day` (`YYYY-MM-DD`; before it when negative): counted on the calendar, so a 23- or
 * 25-hour day of a clock change shifts nothing.
 */
export function shiftDay(day: string, days: number): string {
  return new Date(Date.parse(`${day}T00:00:00Z`) + days * DAY_MS).toISOString().slice(0, 10)
}

/** The Warsaw day before the one of `now`: the latest day the overview and the catalogue's periods show. */
export function warsawYesterday(now: Date): string {
  return shiftDay(warsawDay(now), -1)
}

/**
 * An instant inside the Warsaw day `day` (`YYYY-MM-DD`): its noon in UTC, 13:00 or 14:00 in Warsaw, so the Intl parts
 * above write that day whatever the clock change.
 */
export function instantOfDay(day: string): Date {
  return new Date(`${day}T12:00:00Z`)
}
