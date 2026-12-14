import { describe, expect, it } from 'vitest'
import { MAX_PAGE } from './api/posts'
import {
  type OverviewQuery,
  overviewFromQuery,
  overviewRange,
  overviewToQuery,
  overviewYesterday,
  refreshOverviewYesterday,
} from './overviewQuery'

/** Yesterday at the tests' moment (FIXED_NOW, 20.10.2026). */
const YESTERDAY = '2026-10-19'

const DEFAULTS: OverviewQuery = { day: YESTERDAY, scope: 'investment', page: 0 }

describe('the day\'s overview in the address', () => {
  it('reads every key', () => {
    expect(overviewFromQuery({ day: '2026-10-12', scope: 'all', page: '2' }, YESTERDAY)).toEqual({
      day: '2026-10-12',
      scope: 'all',
      page: 2,
    })
  })

  it('reads an empty address as yesterday, the investment posts and the first page', () => {
    expect(overviewFromQuery({}, YESTERDAY)).toEqual(DEFAULTS)
  })

  it('takes yesterday itself and any earlier day', () => {
    expect(overviewFromQuery({ day: YESTERDAY }, YESTERDAY).day).toBe(YESTERDAY)
    expect(overviewFromQuery({ day: '2025-12-31' }, YESTERDAY).day).toBe('2025-12-31')
    expect(overviewFromQuery({ day: '0001-01-01' }, YESTERDAY).day).toBe('0001-01-01')
  })

  it('reads a day after yesterday as yesterday: today and later are no day of the overview', () => {
    for (const day of ['2026-10-20', '2026-10-21', '2027-01-01', '9999-12-31']) {
      expect(overviewFromQuery({ day }, YESTERDAY).day, day).toBe(YESTERDAY)
    }
  })

  it('reads a day that is none as yesterday, by the API\'s rule of a day', () => {
    // Another format, no such day, a year outside 0001–9999, a time or an offset: the API would answer a 400.
    for (const day of ['2026-10-1', '12.10.2026', '2026-02-30', '2026-13-01', '0000-10-12', '10000-01-01', '2026-10-12Z',
      '2026-10-12T00:00', '', 'wczoraj']) {
      expect(overviewFromQuery({ day }, YESTERDAY).day, day).toBe(YESTERDAY)
    }
  })

  it('reads the first value of a repeated key, and a null one as none', () => {
    expect(overviewFromQuery({ day: ['2026-10-12', '2026-10-11'] }, YESTERDAY).day).toBe('2026-10-12')
    expect(overviewFromQuery({ day: null }, YESTERDAY).day).toBe(YESTERDAY)
  })

  it('reads the scope and the page as the other lists do', () => {
    expect(overviewFromQuery({ scope: 'all' }, YESTERDAY).scope).toBe('all')
    for (const scope of ['investment', 'ALL', 'zzz', '']) expect(overviewFromQuery({ scope }, YESTERDAY).scope).toBe('investment')
    for (const page of ['-1', 'x', String(MAX_PAGE + 1), '']) expect(overviewFromQuery({ page }, YESTERDAY).page).toBe(0)
    expect(overviewFromQuery({ page: String(MAX_PAGE) }, YESTERDAY).page).toBe(MAX_PAGE)
  })

  it('writes no key for the defaults: the overview of yesterday is the address /', () => {
    expect(overviewToQuery(DEFAULTS, YESTERDAY)).toEqual({})
  })

  it('writes every key that is not its default, in a fixed order', () => {
    const query = overviewToQuery({ day: '2026-10-12', scope: 'all', page: 3 }, YESTERDAY)
    expect(query).toEqual({ day: '2026-10-12', scope: 'all', page: '3' })
    expect(Object.keys(query)).toEqual(['day', 'scope', 'page'])
  })

  it('reads back what it writes', () => {
    for (const state of [DEFAULTS, { day: '2026-10-12', scope: 'all', page: 1 }, { ...DEFAULTS, page: 4 }] as const) {
      expect(overviewFromQuery(overviewToQuery(state, YESTERDAY), YESTERDAY)).toEqual(state)
    }
  })
})

describe("the days of a target's card over the overview", () => {
  const NOW = new Date('2026-10-20T08:00:00Z')

  it('is the day in the address', () => {
    refreshOverviewYesterday(NOW)
    expect(overviewRange({ day: '2026-10-12', scope: 'all', page: '1' })).toEqual({ day: '2026-10-12' })
  })

  it("is the overview's yesterday without a day, or with one the overview does not show", () => {
    refreshOverviewYesterday(NOW)
    expect(overviewYesterday.value).toBe(YESTERDAY)
    expect(overviewRange({})).toEqual({ day: YESTERDAY })
    expect(overviewRange({ day: '2026-10-20' })).toEqual({ day: YESTERDAY })
    // 23:30 UTC on 19.10 is already 20.10 in Warsaw.
    refreshOverviewYesterday(new Date('2026-10-19T23:30:00Z'))
    expect(overviewRange({})).toEqual({ day: YESTERDAY })
  })

  it('keeps the yesterday it was given until it is read again, as the overview under the card does', () => {
    refreshOverviewYesterday(NOW)
    // A day later in the same tab: the card still counts the overview's day.
    expect(overviewRange({})).toEqual({ day: YESTERDAY })
    refreshOverviewYesterday(new Date('2026-10-21T08:00:00Z'))
    expect(overviewRange({})).toEqual({ day: '2026-10-20' })
    expect(overviewRange({ day: '2026-10-20' })).toEqual({ day: '2026-10-20' })
  })
})
