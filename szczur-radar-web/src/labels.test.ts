import { describe, expect, it } from 'vitest'
import {
  formatCount,
  formatDate,
  formatDateTime,
  formatDay,
  formatDuration,
  formatRelative,
  formatShare,
  formatTime,
  formatWeekdayDate,
  label,
  originalUrl,
  plural,
  postOrigin,
  postTitle,
  postType,
  publicationRangeLabel,
} from './labels'

const NOW = Date.parse('2026-10-15T08:00:00Z')
const SECOND = 1000
const MINUTE = 60 * SECOND
const HOUR = 60 * MINUTE

function ago(ms: number): string {
  return new Date(NOW - ms).toISOString()
}

describe('labels', () => {
  it('names the causes of an interruption and an interrupted step', () => {
    expect(label('interruptionCause', 'deploy')).toBe('nowe wdrożenie')
    expect(label('interruptionCause', 'restart')).toBe('restart aplikacji')
    expect(label('interruptionCause', 'shutdown')).toBe('zatrzymanie aplikacji')
    expect(label('interruptionCause', 'lost')).toBe('utracona instancja')
    expect(label('stepStatus', 'interrupted')).toBe('przerwany')
    expect(label('stepStatus', 'failed')).toBe('błąd')
  })

  it('shows an unknown value as it is', () => {
    expect(label('interruptionCause', 'meteor')).toBe('meteor')
  })
})

describe('postOrigin', () => {
  it.each([
    ['wykop', 'gielda', 'Wykop · #gielda'],
    ['reddit', 'ValueInvesting', 'Reddit · r/ValueInvesting'],
    ['x', 'y', 'x · y'],
  ])('shows %s and %s as "%s"', (source, channel, text) => {
    expect(postOrigin(source, channel)).toBe(text)
  })
})

describe('originalUrl', () => {
  it('gives an http(s) address with its host', () => {
    expect(originalUrl('https://wykop.pl/wpis/1')).toEqual({ href: 'https://wykop.pl/wpis/1', host: 'wykop.pl' })
    expect(originalUrl('http://www.reddit.com/r/stocks/')).toEqual({ href: 'http://www.reddit.com/r/stocks/', host: 'www.reddit.com' })
  })

  it.each([null, undefined, '', 'javascript:alert(1)', 'ftp://wykop.pl/wpis/1', 'not a url'])('gives nothing for %s', (address) => {
    expect(originalUrl(address)).toBeNull()
  })
})

describe('postType', () => {
  it.each([
    ['wykop', 'post', 'wpis'],
    ['wykop', 'link', 'znalezisko'],
    ['wykop', 'comment', 'komentarz'],
    ['reddit', 'post', 'post'],
    ['reddit', 'link', 'link'],
    ['reddit', 'comment', 'komentarz'],
  ])('writes %s %s as "%s"', (source, itemType, word) => {
    expect(postType(source, itemType)).toBe(word)
  })

  it.each([
    ['x', 'link'],
    [undefined, 'link'],
    ['reddit', 'poll'],
    ['wykop', 'poll'],
  ])('shows the raw type for source %s and type %s', (source, itemType) => {
    expect(postType(source, itemType)).toBe(itemType)
  })
})

describe('postTitle', () => {
  it.each([
    ['its title', { title: 'Orlen ogłasza buyback za 4 mld zł', source: 'wykop', itemType: 'link', author: 'zbyszek' }, 'Orlen ogłasza buyback za 4 mld zł'],
    ['the type and author without a title', { title: null, source: 'wykop', itemType: 'post', author: 'uzytkownik1' }, 'Wpis użytkownika uzytkownik1'],
    ['the type alone without an author', { title: null, source: 'wykop', itemType: 'comment', author: null }, 'Komentarz'],
    ["Reddit's word for a post", { title: null, source: 'reddit', itemType: 'post', author: 'kapital' }, 'Post użytkownika kapital'],
    ["Reddit's word for a link", { title: null, source: 'reddit', itemType: 'link', author: 'kapital' }, 'Link użytkownika kapital'],
  ] as const)('names a post by %s', (_, post, title) => {
    expect(postTitle(post)).toBe(title)
  })
})

describe('formatRelative', () => {
  it.each([
    [0, 'przed chwilą'],
    [59 * SECOND, 'przed chwilą'],
    [MINUTE, '1 min temu'],
    [7 * MINUTE + 30 * SECOND, '7 min temu'],
    [59 * MINUTE + 59 * SECOND, '59 min temu'],
    [HOUR, '1 h temu'],
    [23 * HOUR + 59 * MINUTE, '23 h temu'],
  ])('says %i ms ago is "%s"', (ms, text) => {
    expect(formatRelative(ago(ms), NOW)).toBe(text)
  })

  it('gives the Warsaw date and time from a day back', () => {
    expect(formatRelative(ago(24 * HOUR), NOW)).toBe('14.10.2026, 10:00')
    expect(formatRelative(ago(24 * HOUR), NOW)).toBe(formatDateTime(ago(24 * HOUR)))
  })

  it('treats a time slightly ahead of the clock as just now', () => {
    expect(formatRelative(ago(-5 * SECOND), NOW)).toBe('przed chwilą')
  })
})

describe('formatDuration', () => {
  it.each([
    [0, '0 s'],
    [-1000, '0 s'],
    [999, '0 s'],
    [45 * SECOND, '45 s'],
    [59 * SECOND + 999, '59 s'],
    [MINUTE, '1 min'],
    [3 * MINUTE + 20 * SECOND, '3 min 20 s'],
    [59 * MINUTE + 59 * SECOND, '59 min 59 s'],
    [HOUR, '1 h'],
    [HOUR + 5 * MINUTE + 59 * SECOND, '1 h 5 min'],
    [26 * HOUR, '26 h'],
  ])('shows %i ms as "%s"', (ms, text) => {
    expect(formatDuration(ms)).toBe(text)
  })
})

describe('formatDate', () => {
  it('gives the Warsaw day of an instant', () => {
    expect(formatDate('2026-10-10T22:00:00Z')).toBe('11.10.2026')
    expect(formatDate('2026-10-11T21:59:59Z')).toBe('11.10.2026')
  })
})

describe('publicationRangeLabel', () => {
  // ui-design.md, "Daty, godziny i liczby": an en dash (U+2013) without spaces between the days.
  it.each([
    ['a range within a year', '2026-10-11', '2026-10-12', '11.10\u201312.10.2026'],
    ['a range across a year', '2026-12-28', '2027-01-03', '28.12.2026\u20133.01.2027'],
    ['one day', '2026-10-11', '2026-10-11', '11.10.2026'],
    ['from alone', '2026-10-11', undefined, 'Od 11.10.2026'],
    ['to alone', undefined, '2026-10-12', 'Do 12.10.2026'],
  ])('writes %s as its text', (_, from, to, text) => {
    expect(publicationRangeLabel(from, to)).toBe(text)
  })

  it('takes the days as they are written, with no time zone', () => {
    // Midnight in UTC is still the day before in some zones; the text never moves to it.
    expect(publicationRangeLabel('2026-10-01', '2026-10-01')).toBe('1.10.2026')
    expect(publicationRangeLabel('2026-10-01', '2026-10-01')).toBe(formatDate('2026-09-30T22:00:00Z'))
  })
})

describe('formatDay', () => {
  it('writes a day as formatDate does, from its text', () => {
    expect(formatDay('2026-10-20')).toBe('20.10.2026')
    expect(formatDay('2026-10-01')).toBe('1.10.2026')
    expect(formatDay('2026-10-01')).toBe(formatDate('2026-09-30T22:00:00Z'))
  })
})

describe('formatWeekdayDate', () => {
  it('writes the subtitle of the day\'s overview: the day of the week and the date in words', () => {
    // ui-design.md, "Daty, godziny i liczby": „wtorek, 20 października 2026”.
    expect(formatWeekdayDate('2026-10-20')).toBe('wtorek, 20 października 2026')
    expect(formatWeekdayDate('2027-01-01')).toBe('piątek, 1 stycznia 2027')
  })

  it('keeps the day on the days of the clock changes in Warsaw', () => {
    // 25.10.2026 has 25 hours (CEST to CET), 29.03.2026 has 23 (CET to CEST).
    expect(formatWeekdayDate('2026-10-25')).toBe('niedziela, 25 października 2026')
    expect(formatWeekdayDate('2026-03-29')).toBe('niedziela, 29 marca 2026')
  })
})

describe('formatShare', () => {
  it('writes a whole percent, each share rounded on its own', () => {
    expect(formatShare(74, 164)).toBe('45%')
    expect(formatShare(38, 164)).toBe('23%')
    expect(formatShare(52, 164)).toBe('32%')
    expect(formatShare(1, 2)).toBe('50%')
    expect(formatShare(5, 5)).toBe('100%')
  })

  it('lets three shares of one whole add up to 99%: 1, 1 and 1 of 3 are 33% each', () => {
    expect([1, 1, 1].map((count) => formatShare(count, 3))).toEqual(['33%', '33%', '33%'])
  })

  it('writes a share above 0 that would round to 0 as "<1%", never as none', () => {
    expect(formatShare(1, 1000)).toBe('<1%')
    expect(formatShare(1, 201)).toBe('<1%')
    expect(formatShare(1, 200)).toBe('1%')
  })

  it('writes none, or nothing to share, as "0%"', () => {
    expect(formatShare(0, 164)).toBe('0%')
    expect(formatShare(0, 0)).toBe('0%')
  })
})

describe('formatTime', () => {
  it('gives the Warsaw time of day of an instant, with two-digit hours', () => {
    expect(formatTime('2026-10-20T07:41:00Z')).toBe('09:41')
    expect(formatTime('2026-10-11T22:05:00Z')).toBe('00:05')
    // Winter time: one hour ahead of UTC.
    expect(formatTime('2026-12-31T22:59:00Z')).toBe('23:59')
  })
})

describe('formatCount', () => {
  // ui-design.md, "Daty, godziny i liczby": a space every three digits only from five digits on.
  it.each([
    [0, '0'],
    [3134, '3134'],
    [12345, '12\u00a0345'],
  ])('writes %i as %s', (value, text) => {
    expect(formatCount(value)).toBe(text)
  })
})

describe('plural', () => {
  it.each([
    [1, 'post'],
    [2, 'posty'],
    [4, 'posty'],
    [5, 'postów'],
    [12, 'postów'],
    [22, 'posty'],
    [0, 'postów'],
  ])('takes the form of %i', (count, form) => {
    expect(plural(count, 'post', 'posty', 'postów')).toBe(form)
  })
})
