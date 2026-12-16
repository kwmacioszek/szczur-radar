import { describe, expect, it } from 'vitest'
import {
  activeFilterKeys,
  dateRangeError,
  filterFromQuery,
  filterToQuery,
  isDay,
  isFilterActive,
  MAX_SEARCH_WORDS,
  normalizeQuery,
  pageFromQuery,
  panelFilterKeys,
  sameFilter,
  scopeFromQuery,
  scopeToQuery,
  searchWords,
  withoutFilterKey,
} from './feedFilter'
import { MAX_PAGE } from './api/posts'
import { TARGET_KEY_MAX_LENGTH } from './api/targets'

describe('feed filter in the address', () => {
  it('reads the known values', () => {
    expect(filterFromQuery({ q: 'cdr', kind: 'macro_topic', direction: 'bullish' })).toEqual({
      q: 'cdr',
      kind: 'macro_topic',
      direction: 'bullish',
    })
  })

  it('drops unknown values instead of sending them', () => {
    expect(filterFromQuery({ kind: 'xyz', direction: 'BULLISH', page: '2' })).toEqual({})
    expect(filterFromQuery({ kind: 'spolka', direction: 'bearish' })).toEqual({ direction: 'bearish' })
  })

  it('trims the text and drops a blank one', () => {
    expect(filterFromQuery({ q: '  żabka  ' })).toEqual({ q: 'żabka' })
    expect(filterFromQuery({ q: '   ' })).toEqual({})
    expect(filterFromQuery({ q: '' })).toEqual({})
    expect(filterFromQuery({ q: null })).toEqual({})
  })

  it('trims the white space the API trims (contract §10), not what String.trim() does', () => {
    expect(normalizeQuery('\u0085\u2007orlen\u001F\u3000')).toBe('orlen')
    expect(normalizeQuery('\u0085')).toBeUndefined()
    // The API keeps U+FEFF, so it is part of the text.
    expect(normalizeQuery('\uFEFForlen')).toBe('\uFEFForlen')
    expect(normalizeQuery('or len')).toBe('or len')
  })

  it('cuts the text to 100 characters', () => {
    expect(filterFromQuery({ q: 'a'.repeat(101) }).q).toBe('a'.repeat(100))
    expect(normalizeQuery(`${'a'.repeat(99)} b`)).toBe('a'.repeat(99))
  })

  it('drops U+0000, which the API refuses with a 400 (a link such as /?q=a%00b)', () => {
    expect(filterFromQuery({ q: 'a\u0000b' })).toEqual({ q: 'ab' })
    expect(normalizeQuery('\u0000orlen\u0000')).toBe('orlen')
    expect(normalizeQuery('\u0000')).toBeUndefined()
    expect(normalizeQuery(' \u0000 ')).toBeUndefined()
    // The 100 characters count what is left, and what is left has no U+0000 and no edge white space.
    expect(normalizeQuery(`${'a'.repeat(99)}\u0000bc`)).toBe(`${'a'.repeat(99)}b`)
    expect(normalizeQuery(`a\u0000 ${'b'.repeat(98)}\u0000 c`)).toBe(`a ${'b'.repeat(98)}`)
  })

  it('takes the first value of a repeated key', () => {
    expect(filterFromQuery({ q: ['a', 'b'], kind: ['asset', 'sector'] })).toEqual({ q: 'a', kind: 'asset' })
    expect(filterFromQuery({ q: [null, 'b'] })).toEqual({})
  })

  it('writes only the keys with a value', () => {
    expect(filterToQuery({ q: 'cdr', direction: 'bullish' })).toEqual({ q: 'cdr', direction: 'bullish' })
    expect(filterToQuery({ q: '', kind: undefined })).toEqual({})
  })

  it('reads back what it writes', () => {
    const filter = { q: 'orlen', kind: 'company', direction: 'mixed' } as const
    expect(filterFromQuery(filterToQuery(filter))).toEqual(filter)
  })

  it('is active with any condition', () => {
    expect(isFilterActive({})).toBe(false)
    expect(isFilterActive({ q: '' })).toBe(false)
    expect(isFilterActive({ q: 'cdr' })).toBe(true)
    expect(isFilterActive({ kind: 'asset' })).toBe(true)
    expect(isFilterActive({ direction: 'unclear' })).toBe(true)
  })

  it('lists the keys with a value in a fixed order, never an empty one', () => {
    expect(activeFilterKeys({})).toEqual([])
    expect(activeFilterKeys({ q: '' })).toEqual([])
    expect(activeFilterKeys({ direction: 'bullish', q: 'cdr' })).toEqual(['q', 'direction'])
    expect(activeFilterKeys({ direction: 'mixed', kind: 'asset', q: 'xtb' })).toEqual(['q', 'kind', 'direction'])
  })

  it('drops one key and keeps the others', () => {
    expect(withoutFilterKey({ q: 'cdr', kind: 'company', direction: 'bullish' }, 'kind')).toEqual({
      q: 'cdr',
      direction: 'bullish',
    })
    expect(withoutFilterKey({ q: 'cdr' }, 'q')).toEqual({})
  })

  it('compares filters by their conditions', () => {
    expect(sameFilter({}, { q: '' })).toBe(true)
    expect(sameFilter({ q: 'cdr', kind: 'company' }, { kind: 'company', q: 'cdr' })).toBe(true)
    expect(sameFilter({ q: 'cdr' }, { q: 'xtb' })).toBe(false)
    expect(sameFilter({ direction: 'bullish' }, {})).toBe(false)
  })
})

describe('range of days of publication in the address', () => {
  it('takes a day exactly as yyyy-MM-dd of a real day of a year 0001–9999, as the API does', () => {
    for (const day of ['2026-10-11', '2028-02-29', '2000-02-29', '0001-01-01', '9999-12-31']) expect(isDay(day), day).toBe(true)
    for (const value of [
      '2026-13-01',
      '2026-02-29',
      '1900-02-29',
      '2026-02-31',
      '2026-04-31',
      '2026-10-00',
      '0000-12-31',
      '+10000-01-01',
      '2026-2-01',
      '2026-10-11Z',
      '11.10.2026',
      '2026-10-11T00:00',
      '',
      null,
      undefined,
    ]) {
      expect(isDay(value), String(value)).toBe(false)
    }
  })

  it('says a range is reversed only when both are days and from comes after to', () => {
    expect(dateRangeError('2026-10-12', '2026-10-11')).toBe('reversed')
    expect(dateRangeError('2026-12-31', '2027-01-01')).toBeNull()
    expect(dateRangeError('2026-10-11', '2026-10-11')).toBeNull()
    expect(dateRangeError('2026-10-12', undefined)).toBeNull()
    expect(dateRangeError(undefined, '2026-10-11')).toBeNull()
    expect(dateRangeError('2026-10-12', '2026-13-01')).toBeNull()
  })

  it('reads and writes from and to', () => {
    expect(filterFromQuery({ from: '2026-10-11', to: '2026-10-12' })).toEqual({ from: '2026-10-11', to: '2026-10-12' })
    expect(filterFromQuery({ to: '2026-10-10' })).toEqual({ to: '2026-10-10' })
    expect(filterToQuery({ q: 'orlen', from: '2026-10-11', to: '2026-10-12' })).toEqual({
      q: 'orlen',
      from: '2026-10-11',
      to: '2026-10-12',
    })
    expect(filterToQuery({ from: '2026-10-11', to: '' })).toEqual({ from: '2026-10-11' })
    const filter = { q: 'orlen', kind: 'company', from: '2026-10-11', to: '2026-10-12' } as const
    expect(filterFromQuery(filterToQuery(filter))).toEqual(filter)
  })

  it('never writes the filter key date into the address', () => {
    expect(Object.keys(filterToQuery({ from: '2026-10-11', to: '2026-10-12' }))).toEqual(['from', 'to'])
    expect(filterFromQuery({ date: '2026-10-11' })).toEqual({})
  })

  it('drops a day that is none, and keeps the other bound', () => {
    expect(filterFromQuery({ from: '2026-13-01', to: '2026-10-12' })).toEqual({ to: '2026-10-12' })
    expect(filterFromQuery({ from: '2026-02-31' })).toEqual({})
    expect(filterFromQuery({ to: '0000-12-31' })).toEqual({})
    expect(filterFromQuery({ from: '11.10.2026', q: 'cdr' })).toEqual({ q: 'cdr' })
    expect(filterFromQuery({ from: '', to: null })).toEqual({})
  })

  it('drops a reversed range as a whole', () => {
    expect(filterFromQuery({ q: 'cdr', from: '2026-10-12', to: '2026-10-11' })).toEqual({ q: 'cdr' })
  })

  it('takes the first value of a repeated key', () => {
    expect(filterFromQuery({ from: ['2026-10-11', '2026-10-01'], to: ['2026-10-12', 'x'] })).toEqual({
      from: '2026-10-11',
      to: '2026-10-12',
    })
  })

  it('is active with either bound', () => {
    expect(isFilterActive({ from: '2026-10-11' })).toBe(true)
    expect(isFilterActive({ to: '2026-10-11' })).toBe(true)
    expect(isFilterActive({ from: '', to: '' })).toBe(false)
  })

  it('tells filters apart by their days', () => {
    expect(sameFilter({ from: '2026-10-11', to: '2026-10-12' }, { to: '2026-10-12', from: '2026-10-11' })).toBe(true)
    expect(sameFilter({ from: '2026-10-11' }, { from: '2026-10-12' })).toBe(false)
    expect(sameFilter({ to: '2026-10-11' }, { to: '2026-10-12' })).toBe(false)
    expect(sameFilter({ q: 'cdr', from: '2026-10-11' }, { q: 'cdr' })).toBe(false)
    expect(sameFilter({ to: '2026-10-11' }, { from: '2026-10-11' })).toBe(false)
    expect(sameFilter({ from: '' }, {})).toBe(true)
  })

  it('counts the range once, after the other keys, with either bound', () => {
    expect(activeFilterKeys({ from: '2026-10-11', to: '2026-10-12' })).toEqual(['date'])
    expect(activeFilterKeys({ to: '2026-10-12', q: 'orlen' })).toEqual(['q', 'date'])
    expect(activeFilterKeys({ from: '2026-10-11', direction: 'bullish', kind: 'asset', q: 'xtb' })).toEqual([
      'q',
      'kind',
      'direction',
      'date',
    ])
    expect(activeFilterKeys({ from: '', to: '' })).toEqual([])
  })

  it('takes both days off with the key date, and keeps them when another key goes', () => {
    expect(withoutFilterKey({ q: 'orlen', from: '2026-10-11', to: '2026-10-12' }, 'date')).toEqual({ q: 'orlen' })
    expect(withoutFilterKey({ to: '2026-10-12' }, 'date')).toEqual({})
    expect(withoutFilterKey({ q: 'orlen', from: '2026-10-11', to: '2026-10-12' }, 'q')).toEqual({
      from: '2026-10-11',
      to: '2026-10-12',
    })
  })
})

describe('the page in the address', () => {
  it('reads a page from 0 up to the API\'s largest', () => {
    expect(pageFromQuery({})).toBe(0)
    expect(pageFromQuery({ page: '0' })).toBe(0)
    expect(pageFromQuery({ page: '2' })).toBe(2)
    expect(pageFromQuery({ page: String(MAX_PAGE) })).toBe(MAX_PAGE)
  })

  it('takes a page above the API\'s largest as no page, so the feed opens instead of failing with a 400', () => {
    expect(pageFromQuery({ page: String(MAX_PAGE + 1) })).toBe(0)
    expect(pageFromQuery({ page: '99999999999' })).toBe(0)
    // parseInt reads the digits up to the first other character: '1e9' is page 1, as before.
    expect(pageFromQuery({ page: '1e9' })).toBe(1)
  })

  it('takes what is not a page as the first one', () => {
    expect(pageFromQuery({ page: '-1' })).toBe(0)
    expect(pageFromQuery({ page: 'x' })).toBe(0)
    expect(pageFromQuery({ page: '' })).toBe(0)
    expect(pageFromQuery({ page: null })).toBe(0)
  })

  it('takes the first value of a repeated key', () => {
    expect(pageFromQuery({ page: ['3', '4'] })).toBe(3)
  })
})

describe('scope of the list in the address', () => {
  it('reads "all" and takes no key, "investment" and an unknown value as the default', () => {
    expect(scopeFromQuery({ scope: 'all' })).toBe('all')
    expect(scopeFromQuery({})).toBe('investment')
    expect(scopeFromQuery({ scope: 'investment' })).toBe('investment')
    expect(scopeFromQuery({ scope: 'ALL' })).toBe('investment')
    expect(scopeFromQuery({ scope: '' })).toBe('investment')
    expect(scopeFromQuery({ scope: null })).toBe('investment')
  })

  it('takes the first value of a repeated key', () => {
    expect(scopeFromQuery({ scope: ['all', 'investment'] })).toBe('all')
  })

  it('writes a key only for the scope that is not the default', () => {
    expect(scopeToQuery('all')).toEqual({ scope: 'all' })
    expect(scopeToQuery('investment')).toEqual({})
  })

  it('reads back what it writes', () => {
    expect(scopeFromQuery(scopeToQuery('all'))).toBe('all')
    expect(scopeFromQuery(scopeToQuery('investment'))).toBe('investment')
  })

  it('is no filter: it is neither read into the filter nor counted as one of its keys', () => {
    const filter = filterFromQuery({ scope: 'all' })
    expect(filter).toEqual({})
    expect(isFilterActive(filter)).toBe(false)
    expect(activeFilterKeys(filterFromQuery({ q: 'cdr', scope: 'all' }))).toEqual(['q'])
  })
})

describe('words of the search in the address (FR-036)', () => {
  const words = (count: number) => Array.from({ length: count }, (_, i) => `słowo${i}`).join(' ')

  it('reads the key search like the text of q, and writes it back', () => {
    expect(filterFromQuery({ search: 'orlen buyback' })).toEqual({ search: 'orlen buyback' })
    expect(filterFromQuery({ search: ['orlen', 'cdr'] })).toEqual({ search: 'orlen' })
    expect(filterToQuery({ search: 'orlen buyback', q: 'cdr' })).toEqual({ search: 'orlen buyback', q: 'cdr' })
    const filter = { search: 'żabka  promocje', q: 'cdr' }
    expect(filterFromQuery(filterToQuery(filter))).toEqual({ search: 'żabka  promocje', q: 'cdr' })
  })

  it('drops U+0000, the white space of the ends (contract §10) and a blank text', () => {
    expect(filterFromQuery({ search: 'ab\u0000c orlen' })).toEqual({ search: 'abc orlen' })
    expect(filterFromQuery({ search: '\u00A0\u00A0orlen\u3000' })).toEqual({ search: 'orlen' })
    expect(filterFromQuery({ search: '\u00A0 \u0000 ' })).toEqual({})
    expect(filterFromQuery({ search: '' })).toEqual({})
  })

  it('cuts the text to 100 characters, as q', () => {
    expect(filterFromQuery({ search: 'a'.repeat(101) }).search).toBe('a'.repeat(100))
  })

  it('keeps up to the API\'s ten words and drops a text of more, which the API would refuse with a 400', () => {
    expect(MAX_SEARCH_WORDS).toBe(10)
    expect(filterFromQuery({ search: words(10) })).toEqual({ search: words(10) })
    expect(filterFromQuery({ search: words(11) })).toEqual({})
    expect(filterFromQuery({ search: words(11), q: 'orlen' })).toEqual({ q: 'orlen' })
    // The white space between words is one separator, however long and of whatever character.
    expect(filterFromQuery({ search: `${words(9)}\u00A0\n\u00A0x` })).toEqual({ search: `${words(9)}\u00A0\n\u00A0x` })
    expect(filterFromQuery({ search: `${words(10)}\u00A0x` })).toEqual({})
  })

  it('splits the words as the API does: §10 white space is one separator, no text is no word', () => {
    expect(searchWords('orlen buyback')).toEqual(['orlen', 'buyback'])
    expect(searchWords('\u00A0orlen\n\u3000  buyback \u0085')).toEqual(['orlen', 'buyback'])
    expect(searchWords('s&p c++')).toEqual(['s&p', 'c++'])
    expect(searchWords('')).toEqual([])
    expect(searchWords(' \u00A0\n')).toEqual([])
  })

  it('is a condition: active, listed first among the keys, and the filters differ by it alone', () => {
    expect(isFilterActive({ search: 'orlen' })).toBe(true)
    expect(activeFilterKeys({ search: 'orlen', q: 'cdr', from: '2026-10-11' })).toEqual(['search', 'q', 'date'])
    expect(sameFilter({ search: 'orlen' }, {})).toBe(false)
    expect(sameFilter({ search: 'orlen' }, { search: 'cdr' })).toBe(false)
    expect(sameFilter({ search: 'orlen', q: 'cdr' }, { q: 'cdr', search: 'orlen' })).toBe(true)
    expect(sameFilter({ search: '' }, {})).toBe(true)
  })

  it('is no key of the panel: "Filtry: N" counts the other keys only', () => {
    expect(panelFilterKeys({ search: 'orlen' })).toEqual([])
    expect(panelFilterKeys({ search: 'orlen', q: 'cdr', kind: 'asset', from: '2026-10-11' })).toEqual(['q', 'kind', 'date'])
    expect(panelFilterKeys({})).toEqual([])
  })

  it('is taken off alone, and the other keys go on with the search', () => {
    expect(withoutFilterKey({ search: 'orlen', q: 'cdr' }, 'search')).toEqual({ q: 'cdr' })
    expect(withoutFilterKey({ search: 'orlen' }, 'search')).toEqual({})
    expect(withoutFilterKey({ search: 'orlen', q: 'cdr', from: '2026-10-11' }, 'q')).toEqual({
      search: 'orlen',
      from: '2026-10-11',
    })
  })
})

describe('order of the list in the address (S-54)', () => {
  it('reads only oldest as another order: newest, an empty and an unknown one are no key', () => {
    expect(filterFromQuery({ order: 'oldest' })).toEqual({ order: 'oldest' })
    expect(filterFromQuery({ order: 'oldest', q: 'cdr' })).toEqual({ q: 'cdr', order: 'oldest' })
    for (const order of ['newest', '', 'zzz', 'OLDEST', 'Oldest', null]) {
      expect(filterFromQuery({ order }), String(order)).toEqual({})
    }
    expect(filterFromQuery({ order: ['oldest', 'newest'] })).toEqual({ order: 'oldest' })
  })

  it('writes order=oldest, and nothing for the default order', () => {
    expect(filterToQuery({ order: 'oldest' })).toEqual({ order: 'oldest' })
    expect(filterToQuery({ q: 'cdr', order: 'oldest' })).toEqual({ q: 'cdr', order: 'oldest' })
    expect(filterToQuery({ q: 'cdr' })).toEqual({ q: 'cdr' })
    const filter = { search: 'orlen', q: 'cdr', from: '2026-10-11', order: 'oldest' } as const
    expect(filterFromQuery(filterToQuery(filter))).toEqual(filter)
  })

  it('narrows nothing: a list only in another order is no filter, for its empty state, its count and its error', () => {
    expect(isFilterActive({ order: 'oldest' })).toBe(false)
    expect(isFilterActive({ q: 'cdr', order: 'oldest' })).toBe(true)
  })

  it('is the last marker, but no key of "Filtry: N"', () => {
    expect(activeFilterKeys({ order: 'oldest' })).toEqual(['order'])
    expect(activeFilterKeys({ order: 'oldest', to: '2026-10-12', search: 'orlen', q: 'cdr' })).toEqual([
      'search',
      'q',
      'date',
      'order',
    ])
    expect(panelFilterKeys({ order: 'oldest' })).toEqual([])
    expect(panelFilterKeys({ order: 'oldest', q: 'cdr', kind: 'asset' })).toEqual(['q', 'kind'])
  })

  it('tells lists apart by their order', () => {
    expect(sameFilter({ order: 'oldest' }, {})).toBe(false)
    expect(sameFilter({}, { order: 'oldest' })).toBe(false)
    expect(sameFilter({ q: 'cdr', order: 'oldest' }, { q: 'cdr' })).toBe(false)
    expect(sameFilter({ q: 'cdr', order: 'oldest' }, { order: 'oldest', q: 'cdr' })).toBe(true)
  })

  it('gives the default order back when its key goes, and keeps it when another key goes', () => {
    expect(withoutFilterKey({ q: 'cdr', order: 'oldest' }, 'order')).toEqual({ q: 'cdr' })
    expect(withoutFilterKey({ order: 'oldest' }, 'order')).toEqual({})
    expect(withoutFilterKey({ q: 'cdr', order: 'oldest' }, 'q')).toEqual({ order: 'oldest' })
    expect(withoutFilterKey({ from: '2026-10-11', order: 'oldest' }, 'date')).toEqual({ order: 'oldest' })
  })
})

describe('a target\'s key in the address (target, exactly)', () => {
  it('reads the key target as it is, not normalized (the API does that), and writes it back', () => {
    expect(filterFromQuery({ target: 'orlen' })).toEqual({ target: 'orlen' })
    expect(filterFromQuery({ target: '#ORLEN' })).toEqual({ target: '#ORLEN' })
    expect(filterFromQuery({ target: ' pkn  orlen ' })).toEqual({ target: ' pkn  orlen ' })
    expect(filterFromQuery({ target: ['usd/pln', 'cdr'] })).toEqual({ target: 'usd/pln' })
    expect(filterToQuery({ target: 'usd/pln', q: 'usd' })).toEqual({ target: 'usd/pln', q: 'usd' })
    const filter = { search: 'kurs', target: 'usd/pln', q: 'usd', from: '2026-10-11', to: '2026-10-12' }
    expect(filterFromQuery(filterToQuery(filter))).toEqual(filter)
  })

  it('drops a key the API would refuse with a 400: empty once normalized (blank, or only `#` and §10 white space), with a NUL, or too long', () => {
    expect(filterFromQuery({ target: '' })).toEqual({})
    expect(filterFromQuery({ target: null })).toEqual({})
    expect(filterFromQuery({ target: ' \u00A0\u3000\u0085' })).toEqual({})
    expect(filterFromQuery({ target: 'or\u0000len', q: 'cdr' })).toEqual({ q: 'cdr' })
    expect(filterFromQuery({ target: 'a'.repeat(TARGET_KEY_MAX_LENGTH) })).toEqual({ target: 'a'.repeat(TARGET_KEY_MAX_LENGTH) })
    expect(filterFromQuery({ target: 'a'.repeat(TARGET_KEY_MAX_LENGTH + 1) })).toEqual({})
    // Only `#` and §10 white space: the rule of a key takes them off at the start, the API's 400.
    expect(filterFromQuery({ target: '#', q: 'cdr' })).toEqual({ q: 'cdr' })
    expect(filterFromQuery({ target: '# #' })).toEqual({})
    expect(filterFromQuery({ target: ' #\u3000#\u0085' })).toEqual({})
    // A `#` before a key is the API's to take off: sent as it is.
    expect(filterFromQuery({ target: '#orlen' })).toEqual({ target: '#orlen' })
    // U+FEFF is no white space of §10: the API keeps it, a key of its own.
    expect(filterFromQuery({ target: '\uFEFF' })).toEqual({ target: '\uFEFF' })
    expect(filterFromQuery({ target: '#\uFEFF' })).toEqual({ target: '#\uFEFF' })
  })

  it('is a condition: active, its marker after the words and before the rest, and the filters differ by it alone', () => {
    expect(isFilterActive({ target: 'orlen' })).toBe(true)
    expect(isFilterActive({ target: '' })).toBe(false)
    expect(activeFilterKeys({ order: 'oldest', to: '2026-10-12', direction: 'bullish', q: 'orl', target: 'orlen', search: 'zabka' }))
      .toEqual(['search', 'target', 'q', 'direction', 'date', 'order'])
    expect(sameFilter({ target: 'orlen' }, {})).toBe(false)
    expect(sameFilter({ target: 'orlen' }, { target: 'pkn orlen' })).toBe(false)
    expect(sameFilter({ target: 'orlen' }, { q: 'orlen' })).toBe(false)
    expect(sameFilter({ target: 'orlen', q: 'orl' }, { q: 'orl', target: 'orlen' })).toBe(true)
    expect(sameFilter({ target: '' }, {})).toBe(true)
  })

  it('is no key of the panel: "Filtry: N" counts the other keys only', () => {
    expect(panelFilterKeys({ target: 'orlen' })).toEqual([])
    expect(panelFilterKeys({ target: 'orlen', q: 'orl', from: '2026-10-11', order: 'oldest' })).toEqual(['q', 'date'])
  })

  it('goes alone when its marker goes, and stays when another key goes', () => {
    expect(withoutFilterKey({ target: 'orlen', q: 'orl', from: '2026-10-11' }, 'target')).toEqual({ q: 'orl', from: '2026-10-11' })
    expect(withoutFilterKey({ target: 'orlen', q: 'orl' }, 'q')).toEqual({ target: 'orlen' })
    expect(withoutFilterKey({ target: 'orlen', from: '2026-10-11', to: '2026-10-11' }, 'date')).toEqual({ target: 'orlen' })
  })
})
