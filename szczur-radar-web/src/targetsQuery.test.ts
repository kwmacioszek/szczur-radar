import { describe, expect, it } from 'vitest'
import { MAX_PAGE } from './api/posts'
import {
  type TargetsQuery,
  sameTargetsList,
  targetsFromQuery,
  targetsRange,
  targetsToQuery,
  withTargets,
} from './targetsQuery'

const DEFAULTS: TargetsQuery = { period: '7d', scope: 'investment', q: undefined, order: 'posts', page: 0 }

describe('the catalogue of targets in the address', () => {
  it('reads every key', () => {
    expect(targetsFromQuery({ period: '30d', scope: 'all', q: 'orlen', order: 'name', page: '2' })).toEqual({
      period: '30d',
      scope: 'all',
      q: 'orlen',
      order: 'name',
      page: 2,
    })
  })

  it('reads an empty address as the defaults: 7 days, investment posts, the most posts first, the first page', () => {
    expect(targetsFromQuery({})).toEqual(DEFAULTS)
  })

  it.each(['yesterday', '7d', '30d'] as const)('reads the period %s', (period) => {
    expect(targetsFromQuery({ period }).period).toBe(period)
  })

  it("gives a target's card the catalogue's period: its default too, and never a day", () => {
    expect(targetsRange({ period: '30d', scope: 'all', page: '2' })).toEqual({ period: '30d' })
    expect(targetsRange({})).toEqual({ period: '7d' })
    expect(targetsRange({ day: '2026-10-12' })).toEqual({ period: '7d' })
  })

  it('reads an unknown period or order as the default instead of sending it', () => {
    // A Java constant's name, another case and a period the catalogue has not: the API would answer a 400.
    for (const period of ['today', 'LAST_7_DAYS', '30D', '']) expect(targetsFromQuery({ period }).period).toBe('7d')
    for (const order of ['POSTS', 'bullish', '']) expect(targetsFromQuery({ order }).order).toBe('posts')
  })

  it('reads an unknown scope as the investment posts', () => {
    expect(targetsFromQuery({ scope: 'zzz' }).scope).toBe('investment')
  })

  it('takes the first value of a repeated key', () => {
    expect(targetsFromQuery({ period: ['30d', 'yesterday'], q: ['orlen', 'pko'] })).toMatchObject({ period: '30d', q: 'orlen' })
  })

  it('reads the name as the API matches it: trimmed, without NUL, at most 100 characters, blank is none', () => {
    expect(targetsFromQuery({ q: '  #Orlen  ' }).q).toBe('#Orlen')
    expect(targetsFromQuery({ q: 'or\u0000len' }).q).toBe('orlen')
    expect(targetsFromQuery({ q: 'x'.repeat(150) }).q).toHaveLength(100)
    expect(targetsFromQuery({ q: '   ' }).q).toBeUndefined()
  })

  it('reads a page that is not one, or is above the API largest, as the first page', () => {
    expect(targetsFromQuery({ page: 'abc' }).page).toBe(0)
    expect(targetsFromQuery({ page: '-1' }).page).toBe(0)
    expect(targetsFromQuery({ page: String(MAX_PAGE + 1) }).page).toBe(0)
  })

  it('writes no key for a default', () => {
    expect(targetsToQuery(DEFAULTS)).toEqual({})
  })

  it('writes each key that is not the default', () => {
    expect(targetsToQuery({ period: '30d', scope: 'all', q: 'orlen', order: 'name', page: 1 })).toEqual({
      period: '30d',
      scope: 'all',
      q: 'orlen',
      order: 'name',
      page: '1',
    })
    expect(targetsToQuery({ ...DEFAULTS, period: 'yesterday' })).toEqual({ period: 'yesterday' })
  })

  it('writes no blank name', () => {
    expect(targetsToQuery({ ...DEFAULTS, q: '  ' })).toEqual({})
  })

  it('reads back what it writes', () => {
    const state: TargetsQuery = { period: 'yesterday', scope: 'all', q: 'pko', order: 'name', page: 3 }
    expect(targetsFromQuery(targetsToQuery(state))).toEqual(state)
  })
})

describe('a change of the catalogue', () => {
  const ON_PAGE_2: TargetsQuery = { ...DEFAULTS, period: '30d', page: 2 }

  it.each([
    ['the period', { period: 'yesterday' }],
    ['the scope', { scope: 'all' }],
    ['the name', { q: 'orlen' }],
    ['the order', { order: 'name' }],
  ] as const)('starts at the first page when it changes %s', (_, change) => {
    expect(withTargets(ON_PAGE_2, change)).toEqual({ ...ON_PAGE_2, ...change, page: 0 })
  })

  it('starts at the first page even when the page is given with another key', () => {
    expect(withTargets(ON_PAGE_2, { order: 'name', page: 4 }).page).toBe(0)
  })

  it('keeps the page asked for when only the page changes', () => {
    expect(withTargets(ON_PAGE_2, { page: 3 })).toEqual({ ...ON_PAGE_2, page: 3 })
  })

  it('keeps the page when a key is set to the value it has', () => {
    expect(withTargets(ON_PAGE_2, { period: '30d', q: undefined })).toEqual(ON_PAGE_2)
  })

  it('normalizes the name, so a blank one or one with white space around is the same list', () => {
    expect(withTargets({ ...ON_PAGE_2, q: 'orlen' }, { q: ' orlen ' })).toEqual({ ...ON_PAGE_2, q: 'orlen' })
    expect(withTargets(ON_PAGE_2, { q: '   ' })).toEqual(ON_PAGE_2)
  })

  it('tells the same list apart from another one, whatever the page', () => {
    expect(sameTargetsList(ON_PAGE_2, { ...ON_PAGE_2, page: 0 })).toBe(true)
    expect(sameTargetsList(ON_PAGE_2, { ...ON_PAGE_2, q: 'orlen' })).toBe(false)
    expect(sameTargetsList(ON_PAGE_2, { ...ON_PAGE_2, order: 'name' })).toBe(false)
    expect(sameTargetsList(ON_PAGE_2, { ...ON_PAGE_2, scope: 'all' })).toBe(false)
    expect(sameTargetsList(ON_PAGE_2, { ...ON_PAGE_2, period: 'yesterday' })).toBe(false)
  })
})
