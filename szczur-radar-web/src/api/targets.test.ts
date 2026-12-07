import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchTargets } from './targets'

describe('targets API', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('sends the period, scope and order always, q only when given, encoded', async () => {
    const fetchMock = vi.fn().mockImplementation(
      async () => new Response(JSON.stringify({ items: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }),
    )
    vi.stubGlobal('fetch', fetchMock)
    await fetchTargets('7d', 'investment', '', 'posts', 0)
    await fetchTargets('30d', 'all', '#Łódź', 'name', 2, 10)
    expect(fetchMock.mock.calls.map((call) => call[0])).toEqual([
      '/api/targets?period=7d&scope=investment&order=posts&page=0&size=50',
      '/api/targets?period=30d&scope=all&q=%23%C5%81%C3%B3d%C5%BA&order=name&page=2&size=10',
    ])
  })
})
