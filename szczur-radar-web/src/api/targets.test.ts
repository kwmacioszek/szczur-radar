import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchTargetCard, fetchTargets } from './targets'

describe('targets API', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('sends the period or the day, scope and order always, q only when given, encoded', async () => {
    const fetchMock = vi.fn().mockImplementation(
      async () => new Response(JSON.stringify({ items: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
    )
    vi.stubGlobal('fetch', fetchMock)
    await fetchTargets({ period: '7d' }, 'investment', '', 'posts', 0)
    await fetchTargets({ period: '30d' }, 'all', '#Łódź', 'name', 2, 10)
    await fetchTargets({ day: '2026-10-12' }, 'investment', '', 'posts', 1)
    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/targets?period=7d&scope=investment&order=posts&page=0&size=50',
      '/api/targets?period=30d&scope=all&q=%23%C5%81%C3%B3d%C5%BA&order=name&page=2&size=10',
      '/api/targets?day=2026-10-12&scope=investment&order=posts&page=1&size=50',
    ])
  })

  it('sends the card\'s key, period or day and scope in the query, the key encoded whole', async () => {
    const fetchMock = vi.fn().mockImplementation(
      async () => new Response(JSON.stringify({ key: 'usd/pln' }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
    )
    vi.stubGlobal('fetch', fetchMock)
    await fetchTargetCard('usd/pln', { period: '7d' }, 'investment')
    await fetchTargetCard('#orlen & pkn/pln?', { period: '30d' }, 'all')
    await fetchTargetCard('orlen', { day: '2026-10-12' }, 'all')
    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/targets/card?key=usd%2Fpln&period=7d&scope=investment',
      '/api/targets/card?key=%23orlen+%26+pkn%2Fpln%3F&period=30d&scope=all',
      '/api/targets/card?key=orlen&day=2026-10-12&scope=all',
    ])
  })
})
