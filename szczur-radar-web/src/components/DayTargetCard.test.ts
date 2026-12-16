import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import type { DayTarget } from '../api/overview'
import type { TargetStatement } from '../api/targets'
import { routes } from '../router'
import DayTargetCard from './DayTargetCard.vue'

enableAutoUnmount(afterEach)

function statement(postId: string, overrides: Partial<TargetStatement> = {}): TargetStatement {
  return {
    postId,
    source: 'wykop',
    channel: 'gielda',
    itemType: 'post',
    publishedAt: '2026-10-12T07:41:00Z',
    title: `Post ${postId} o Orlenie`,
    author: 'uzytkownik1',
    stances: [{ direction: 'bullish', hedged: false }],
    ...overrides,
  }
}

function dayTarget(overrides: Partial<DayTarget> = {}): DayTarget {
  return {
    key: 'orlen',
    name: 'Orlen',
    kind: 'company',
    posts: 20,
    bullish: 12,
    bearish: 3,
    other: 5,
    statements: [statement('p1')],
    ...overrides,
  }
}

/** The card with the app's routes: its name leads to the target's card, a post to the post over the list of the target. */
async function mountCard(target: DayTarget) {
  const router = createRouter({ history: createMemoryHistory(), routes })
  await router.push('/targets')
  const wrapper = mount(DayTargetCard, {
    props: {
      target,
      to: { name: 'target', params: { name: target.key }, query: { period: '30d' } },
      postTo: (said: TargetStatement) => ({
        name: 'post',
        params: { id: said.postId },
        query: { target: target.key, from: '2026-10-12', to: '2026-10-12' },
      }),
    },
    global: { plugins: [router] },
    attachTo: document.body,
  })
  await flushPromises()
  return wrapper
}

describe('DayTargetCard', () => {
  it("is an article headed by the target's name on the third level, a link to its card", async () => {
    const card = await mountCard(dayTarget({ key: 'usd/pln', name: 'USD/PLN' }))
    expect(card.element.tagName).toBe('ARTICLE')
    const name = card.get('h3 a')
    expect(name.text()).toBe('USD/PLN')
    expect(name.attributes('href')).toBe('/targets/usd%2Fpln?period=30d')
  })

  it.each([
    [1, '1 post'],
    [3, '3 posty'],
    [5, '5 postów'],
    [22, '22 posty'],
    [12345, '12 345 postów'],
  ])('counts %i posts in their Polish form', async (posts, text) => {
    const card = await mountCard(dayTarget({ posts, bullish: posts, bearish: 0, other: 0 }))
    expect(card.get('.count').text()).toBe(text)
  })

  it('shows the share of the stances in the large bar with its numbers', async () => {
    const card = await mountCard(dayTarget())
    expect(card.get('[role="img"]').attributes('aria-label')).toBe(
      'Stanowiska wobec Orlen: 12 wzrostowych, 3 spadkowe, 5 pozostałych',
    )
    expect(card.get('.legend').text()).toBe('12 wzrostowych3 spadkowe5 pozostałych')
  })

  it('says „Brak stanowisk” for a target whose posts take no stance', async () => {
    const card = await mountCard(
      dayTarget({ posts: 1, bullish: 0, bearish: 0, other: 0, statements: [statement('p1', { stances: [] })] }),
    )
    expect(card.get('[role="img"]').attributes('aria-label')).toBe('Brak stanowisk wobec Orlen')
    expect(card.text()).toContain('Brak stanowisk')
  })

  it("lists its newest posts, each one link to the post: the hour, the title and every stance of its author", async () => {
    const card = await mountCard(
      dayTarget({
        statements: [
          statement('p1', { publishedAt: '2026-10-12T07:41:00Z', title: 'Orlen ogłasza buyback' }),
          statement('p2', {
            publishedAt: '2026-10-12T06:02:00Z',
            title: null,
            author: 'inwestor',
            stances: [
              { direction: 'mixed', hedged: false },
              { direction: 'bullish', hedged: true },
            ],
          }),
        ],
      }),
    )
    const entries = card.findAll('ul > li')
    expect(entries).toHaveLength(2)
    const [first, second] = entries.map((entry) => entry.get('a'))
    expect(first.attributes('href')).toBe('/posts/p1?target=orlen&from=2026-10-12&to=2026-10-12')
    expect(first.get('time').attributes('datetime')).toBe('2026-10-12T07:41:00Z')
    // 07:41 UTC is 09:41 in Warsaw.
    expect(first.get('time').text()).toBe('09:41')
    expect(first.get('.title').text()).toBe('Orlen ogłasza buyback')
    expect(first.findAll('.stance').map((stance) => stance.text())).toEqual(['wzrostowo'])
    // A post without a title is named by its type and author, in its source's words.
    expect(second.get('.title').text()).toBe('Wpis użytkownika inwestor')
    expect(second.findAll('.stance').map((stance) => stance.text())).toEqual(['mieszanie', 'wzrostowo (ostrożnie)'])
  })

  it('has no list without posts', async () => {
    const card = await mountCard(dayTarget({ statements: [] }))
    expect(card.find('ul').exists()).toBe(false)
  })

  it('says `open` for a click on its name, not on a post', async () => {
    const card = await mountCard(dayTarget())
    await card.get('li a').trigger('click')
    expect(card.emitted('open')).toBeUndefined()
    await card.get('h3 a').trigger('click')
    expect(card.emitted('open')).toEqual([[]])
  })

  it("puts the focus on the name's link", async () => {
    const card = await mountCard(dayTarget())
    card.vm.focus()
    expect(document.activeElement).toBe(card.get('h3 a').element)
  })
})
