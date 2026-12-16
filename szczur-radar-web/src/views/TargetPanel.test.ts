import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { type LocationQuery, type Router, type RouterHistory, createMemoryHistory, createRouter } from 'vue-router'
import { fetchMe } from '../api/auth'
import { ApiError } from '../api/client'
import { type TargetCard, type TargetItem, type TargetStatement, fetchTargetCard } from '../api/targets'
import { resetSession } from '../auth/session'
import { first } from '../feedFilter'
import { createAppRouter } from '../router'
import type { TargetCardRouteProps } from '../targetCardRoutes'
import TargetPanel from './TargetPanel.vue'

vi.mock('../api/auth', () => ({ fetchMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
vi.mock('../api/targets', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/targets')>()),
  fetchTargets: vi.fn(),
  fetchTargetCard: vi.fn(),
}))

function statement(postId: string, overrides: Partial<TargetStatement> = {}): TargetStatement {
  return {
    postId,
    source: 'wykop',
    channel: 'gielda',
    itemType: 'post',
    publishedAt: '2026-10-19T07:41:00Z',
    title: `Post ${postId} o Orlenie`,
    author: 'uzytkownik1',
    stances: [{ direction: 'bullish', hedged: false }],
    ...overrides,
  }
}

function card(key: string, overrides: Partial<TargetCard> = {}): TargetCard {
  return {
    key,
    name: key.charAt(0).toUpperCase() + key.slice(1),
    kind: 'company',
    period: '7d',
    from: '2026-10-13',
    to: '2026-10-19',
    scope: 'investment',
    scopeCounts: { investment: 61, all: 61 },
    posts: 61,
    bullish: 33,
    bearish: 17,
    other: 11,
    statements: [statement('p1')],
    ...overrides,
  }
}

function row(key: string, name: string): TargetItem {
  return { key, name, kind: 'company', posts: 6, bullish: 3, bearish: 2, other: 1 }
}

function deferred<T>() {
  let resolve: (value: T) => void = () => {}
  let reject: (reason: unknown) => void = () => {}
  const promise = new Promise<T>((onResolve, onReject) => {
    resolve = onResolve
    reject = onReject
  })
  return { promise, resolve, reject }
}

/** A memory history whose entries say `back` is the entry before them, as the browser's history does. */
function historyWithBack(back: string | null): RouterHistory {
  const history = createMemoryHistory()
  return new Proxy(history, {
    get: (target, key) => (key === 'state' ? { ...target.state, back } : Reflect.get(target, key)),
  })
}

type CardRouteProps = Pick<InstanceType<typeof TargetPanel>['$props'], 'listRoute' | 'cardRoute' | 'rangeFromQuery'>

/** The props the route of the address gives the card (router/index.ts), as RouterView passes them to it. */
function cardRouteProps(router: Router): CardRouteProps {
  const props = router.currentRoute.value.matched.at(-1)?.props.default
  if (typeof props !== 'object' || props === null) throw new Error("the card's route gives it no props")
  return props as CardRouteProps
}

/**
 * The panel on `path` with the rows `items`, in the document (it moves itself to the body), with #app to make inert;
 * the app's routes by default, with the props of the address's route.
 */
async function mountPanel(
  path: string,
  { items = [] as TargetItem[], history = createMemoryHistory(), router = createAppRouter(history) } = {},
) {
  const app = document.createElement('div')
  app.id = 'app'
  document.body.append(app)
  await router.push(path)
  const wrapper = mount(TargetPanel, {
    props: { ...cardRouteProps(router), items },
    global: { plugins: [router] },
    attachTo: app,
  })
  await flushPromises()
  return { wrapper, router }
}

function dialog(): HTMLElement {
  const found = document.querySelector<HTMLElement>('[role="dialog"]')
  if (!found) throw new Error('no dialog')
  return found
}

/** The dialog's name: the text of the element its aria-labelledby points at. */
function dialogName(): string | undefined {
  return document.getElementById(dialog().getAttribute('aria-labelledby') ?? '')?.textContent?.trim()
}

function button(name: string): HTMLButtonElement {
  const found = [...dialog().querySelectorAll('button')].find(
    (candidate) => (candidate.getAttribute('aria-label') ?? candidate.textContent?.trim()) === name,
  )
  if (!found) throw new Error(`no button "${name}"`)
  return found
}

function link(text: string): HTMLAnchorElement {
  const found = [...dialog().querySelectorAll('a')].find((candidate) => candidate.textContent?.trim() === text)
  if (!found) throw new Error(`no link "${text}"`)
  return found
}

function content(): HTMLElement {
  return dialog().querySelector<HTMLElement>('.target-panel')!
}

enableAutoUnmount(afterEach)

describe('TargetPanel', () => {
  beforeEach(() => {
    resetSession()
    vi.mocked(fetchMe).mockReset().mockResolvedValue({ id: '1', email: 'user@example.com', role: 'user' })
    vi.mocked(fetchTargetCard).mockReset()
    // The router scrolls to the top on a path change (router/scroll.ts); jsdom does not implement scrolling.
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.mocked(window.scrollTo).mockRestore()
    document.body.innerHTML = ''
    document.body.removeAttribute('style')
  })

  it("reads the card of the address's key in the catalogue's period and scope, named and focused by its name", async () => {
    vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen', { period: '30d', scope: 'all' }))
    await mountPanel('/targets/orlen?period=30d&scope=all&order=name&page=1')
    expect(fetchTargetCard).toHaveBeenCalledExactlyOnceWith('orlen', { period: '30d' }, 'all')
    expect(dialogName()).toBe('Orlen')
    expect(dialog().getAttribute('aria-modal')).toBe('true')
    expect(document.activeElement).toBe(dialog().querySelector('h2'))
    // A part of the catalogue's screen: no main and no heading of the first level of its own.
    expect(dialog().querySelector('main, h1')).toBeNull()
  })

  it('reads the card of a key with a slash, which the router keeps in one parameter', async () => {
    vi.mocked(fetchTargetCard).mockResolvedValue(card('usd/pln'))
    await mountPanel('/targets/usd%2Fpln')
    expect(fetchTargetCard).toHaveBeenCalledExactlyOnceWith('usd/pln', { period: '7d' }, 'investment')
  })

  it("is named by the row's name while the card loads, busy, with the row's kind in its bar", async () => {
    vi.mocked(fetchTargetCard).mockReturnValue(new Promise(() => {}))
    await mountPanel('/targets/orlen', { items: [row('pge', 'PGE'), row('orlen', 'Orlen')] })
    expect(dialogName()).toBe('Orlen')
    expect(content().getAttribute('aria-busy')).toBe('true')
    expect(content().querySelector('.loading-state')?.textContent).toBe('Wczytywanie…')
    expect(dialog().querySelector('.meta')?.textContent).toContain('spółka')
    expect(document.activeElement).toBe(dialog().querySelector('h2'))
  })

  it('is named by the key while a card off the page on screen loads, without a kind in its bar', async () => {
    vi.mocked(fetchTargetCard).mockReturnValue(new Promise(() => {}))
    await mountPanel('/targets/orlen?period=30d')
    expect(dialogName()).toBe('orlen')
    expect([...dialog().querySelectorAll('.meta span')].map((part) => part.textContent)).toEqual([
      'Cel',
      'ostatnie 30 dni',
    ])
  })

  it('offers a retry after an error, named by its target, busy until the answer, and shows the card when it succeeds', async () => {
    const retried = deferred<TargetCard>()
    vi.mocked(fetchTargetCard).mockRejectedValueOnce(new TypeError('Failed to fetch')).mockReturnValueOnce(retried.promise)
    await mountPanel('/targets/orlen', { items: [row('orlen', 'Orlen')] })
    expect(dialog().querySelector('[role="alert"]')?.textContent).toContain('Nie udało się wczytać celu')
    expect(dialogName()).toBe('Orlen')

    button('Spróbuj ponownie').click()
    await flushPromises()
    expect(fetchTargetCard).toHaveBeenCalledTimes(2)
    expect(content().getAttribute('aria-busy')).toBe('true')
    expect(dialog().querySelector('.state-error')?.getAttribute('role')).toBeNull()

    retried.resolve(card('orlen'))
    await flushPromises()
    expect(dialog().querySelector('.state-error')).toBeNull()
    expect(dialog().querySelector('[role="img"]')).not.toBeNull()
    expect(document.activeElement).toBe(dialog().querySelector('h2'))
  })

  it('says a key that is no target (a 400) is not there, without a retry, named by the key', async () => {
    vi.mocked(fetchTargetCard).mockRejectedValue(new ApiError(400, 'invalid_request'))
    await mountPanel('/targets/%23')

    expect(dialogName()).toBe('#')
    expect(dialog().textContent).toContain('Nie ma takiego celu')
    expect(dialog().querySelector('[role="alert"]')).toBeNull()
    expect([...dialog().querySelectorAll('button')].map((element) => element.textContent?.trim())).not.toContain(
      'Spróbuj ponownie',
    )
    expect(content().getAttribute('aria-busy')).toBeNull()
  })

  it('gives the focus back to "Spróbuj ponownie" after another failed retry', async () => {
    vi.mocked(fetchTargetCard).mockRejectedValue(new TypeError('Failed to fetch'))
    await mountPanel('/targets/orlen')

    button('Spróbuj ponownie').click()
    await flushPromises()

    expect(document.activeElement).toBe(button('Spróbuj ponownie'))
  })

  describe('the card', () => {
    it('shows the share of the stances in the large bar with its numbers, and the scope of its posts', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen', { scopeCounts: { investment: 61, all: 61 } }))
      await mountPanel('/targets/orlen')
      const bar = dialog().querySelector('[role="img"]')!
      expect(bar.getAttribute('aria-label')).toBe('Stanowiska wobec Orlen: 33 wzrostowe, 17 spadkowych, 11 pozostałych')
      expect(bar.classList).toContain('lg')
      expect([...dialog().querySelectorAll('.legend span')].map((share) => share.textContent)).toEqual([
        '33 wzrostowe',
        '17 spadkowych',
        '11 pozostałych',
      ])
      const scope = dialog().querySelector('[role="group"][aria-label="Zakres postów o celu"]')!
      expect([...scope.querySelectorAll('button')].map((option) => option.textContent?.trim())).toEqual([
        'Inwestycyjne 61',
        'Wszystkie 61',
      ])
      expect([...dialog().querySelectorAll('.meta span')].map((part) => part.textContent)).toEqual([
        'Cel',
        'spółka',
        'ostatnie 7 dni',
      ])
    })

    it('lists the statements, newest first, each with its origin, time, every stance and its title', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(
        card('orlen', {
          posts: 3,
          statements: [
            statement('p1', {
              source: 'reddit',
              channel: 'stocks',
              stances: [
                { direction: 'bullish', hedged: true },
                { direction: 'bearish', hedged: false },
              ],
            }),
            statement('p2', { title: null, author: 'kowalski', publishedAt: '2026-10-18T20:05:00Z' }),
          ],
        }),
      )
      await mountPanel('/targets/orlen')
      const section = dialog().querySelector('section[aria-labelledby]')!
      expect(section.querySelector('h3')?.textContent).toBe('Wypowiedzi')
      expect(section.querySelector('.statements-meta')?.textContent).toBe('od najnowszych')

      const items = [...section.querySelectorAll('li')]
      expect(items.map((item) => item.querySelector('.origin')?.textContent)).toEqual([
        'Reddit · r/stocks',
        'Wykop · #gielda',
      ])
      expect(items.map((item) => item.querySelector('time')?.textContent)).toEqual([
        '19.10.2026, 09:41',
        '18.10.2026, 22:05',
      ])
      expect(items[0]!.querySelector('time')?.getAttribute('datetime')).toBe('2026-10-19T07:41:00Z')
      expect([...items[0]!.querySelectorAll('.stance')].map((stance) => stance.textContent)).toEqual([
        'wzrostowo (ostrożnie)',
        'spadkowo',
      ])
      expect(items.map((item) => item.querySelector('a')?.textContent)).toEqual([
        'Post p1 o Orlenie',
        'Wpis użytkownika kowalski',
      ])
    })

    it("links each title and „Wszystkie posty o …” to the list of posts with the target, the card's days and its scope", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('usd/pln', { name: 'USD/PLN', posts: 61, scope: 'all' }))
      await mountPanel('/targets/usd%2Fpln?scope=all')

      expect(link('Post p1 o Orlenie').getAttribute('href')).toBe(
        '/posts/p1?target=usd/pln&from=2026-10-13&to=2026-10-19&scope=all',
      )
      expect(link('Wszystkie posty o USD/PLN').getAttribute('href')).toBe(
        '/posts?target=usd/pln&from=2026-10-13&to=2026-10-19&scope=all',
      )
      expect(dialog().querySelector('.statements-foot')?.textContent).toContain('Pokazano 1 z 61')
    })

    it('has an empty bar, „Brak stanowisk” and an empty list for a target no post of the period names', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(
        card('stary', {
          name: 'stary',
          kind: null,
          posts: 0,
          bullish: 0,
          bearish: 0,
          other: 0,
          scopeCounts: { investment: 0, all: 0 },
          statements: [],
        }),
      )
      await mountPanel('/targets/stary')
      expect(dialogName()).toBe('stary')
      expect(dialog().querySelector('[role="img"]')?.getAttribute('aria-label')).toBe('Brak stanowisk wobec stary')
      expect(dialog().textContent).toContain('Brak stanowisk')
      expect(dialog().querySelector('.state-title')?.textContent).toBe('Brak wypowiedzi o tym celu w tym okresie')
      expect(dialog().querySelector('.said')).toBeNull()
      expect(dialog().querySelector('.statements-foot')).toBeNull()
      expect([...dialog().querySelectorAll('.meta span')].map((part) => part.textContent)).toEqual([
        'Cel',
        'ostatnie 7 dni',
      ])
    })
  })

  describe('the scope', () => {
    it('writes another scope into the address, the page kept, and keeps the card while it loads', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('orlen', { period: '30d' }))
      const { router } = await mountPanel('/targets/orlen?period=30d&page=1')
      const later = deferred<TargetCard>()
      vi.mocked(fetchTargetCard).mockReturnValueOnce(later.promise)
      const push = vi.spyOn(router, 'push')
      const replace = vi.spyOn(router, 'replace')

      const all = [...dialog().querySelectorAll('[aria-label="Zakres postów o celu"] button')].find((option) =>
        option.textContent?.startsWith('Wszystkie'),
      ) as HTMLButtonElement
      all.focus()
      all.click()
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/targets/orlen?period=30d&page=1&scope=all')
      // In place of the card's entry, so "back" still closes the card.
      expect(replace).toHaveBeenCalledTimes(1)
      expect(push).not.toHaveBeenCalled()
      expect(fetchTargetCard).toHaveBeenLastCalledWith('orlen', { period: '30d' }, 'all')
      // The card stays, busy; the switch marks the scope asked for and keeps the focus.
      expect(content().getAttribute('aria-busy')).toBe('true')
      expect(dialog().querySelector('[role="img"]')).not.toBeNull()
      expect(all.getAttribute('aria-pressed')).toBe('true')
      expect(document.activeElement).toBe(all)

      later.resolve(card('orlen', { period: '30d', scope: 'all', bullish: 30 }))
      await flushPromises()
      expect(content().getAttribute('aria-busy')).toBeNull()
      expect(dialog().querySelector('[role="img"]')?.getAttribute('aria-label')).toContain('30 wzrostowych')
      expect(document.activeElement).toBe(all)

      const investment = [...dialog().querySelectorAll('[aria-label="Zakres postów o celu"] button')][0] as HTMLButtonElement
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('orlen', { period: '30d' }))
      investment.click()
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets/orlen?period=30d&page=1')
    })

    it('puts the focus on the name when the card of another scope fails', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('orlen')).mockRejectedValueOnce(new TypeError('Failed'))
      const { router } = await mountPanel('/targets/orlen')
      await router.push('/targets/orlen?scope=all')
      await flushPromises()
      expect(dialog().querySelector('[role="alert"]')?.textContent).toContain('Nie udało się wczytać celu')
      expect(document.activeElement).toBe(dialog().querySelector('h2'))
    })
  })

  it("moves an address with a key that is not normalized to the card's key, keeping the card without reading it again", async () => {
    vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen', { period: '30d' }))
    const { router } = await mountPanel('/targets/%23ORLEN?period=30d&page=1')

    expect(router.currentRoute.value.fullPath).toBe('/targets/orlen?period=30d&page=1')
    expect(fetchTargetCard).toHaveBeenCalledTimes(1)
    expect(fetchTargetCard).toHaveBeenCalledWith('#ORLEN', { period: '30d' }, 'investment')
    expect(dialogName()).toBe('Orlen')
    expect(dialog().querySelector('[role="img"]')).not.toBeNull()
  })

  it('opens another target when the key changes and drops the late answer of the previous one', async () => {
    const answers = new Map<string, (value: TargetCard) => void>()
    vi.mocked(fetchTargetCard).mockImplementation((key) => new Promise((resolve) => answers.set(key, resolve)))
    const { router } = await mountPanel('/targets/orlen')

    await router.replace('/targets/pge')
    await flushPromises()
    answers.get('pge')!(card('pge', { name: 'PGE' }))
    await flushPromises()
    answers.get('orlen')!(card('orlen'))
    await flushPromises()

    expect(dialogName()).toBe('PGE')
  })

  describe('steps to the previous and the next target', () => {
    const at = (number: number, total: number) => ({ number, total, hasPrevious: number > 1, hasNext: number < total })

    function status(): HTMLElement {
      const found = dialog().querySelector<HTMLElement>('[role="status"]')
      if (!found) throw new Error('no status region')
      return found
    }

    it('shows the place in the catalogue and asks TargetsView for a step, with an empty status region', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen'))
      const { wrapper } = await mountPanel('/targets/orlen', { items: [row('orlen', 'Orlen'), row('pge', 'PGE')] })
      await wrapper.setProps({ position: at(7, 11) })
      expect(dialog().querySelector('.position')?.textContent).toBe('Cel 7 z 11')
      expect(status().textContent).toBe('')

      button('Następny cel').click()

      expect(wrapper.emitted('step')).toEqual([['next']])
    })

    it("keeps the focus on the pressed button after a step and announces the target it came to by its row's name", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('orlen')).mockReturnValueOnce(new Promise(() => {}))
      const items = [row('orlen', 'Orlen'), row('pge', 'PGE'), row('pko', 'PKO')]
      const { wrapper, router } = await mountPanel('/targets/orlen', { items })
      await wrapper.setProps({ position: at(7, 11) })
      button('Następny cel').focus()
      button('Następny cel').click()

      void wrapper.setProps({ position: at(8, 11) })
      await router.replace('/targets/pge')
      await flushPromises()

      expect(fetchTargetCard).toHaveBeenLastCalledWith('pge', { period: '7d' }, 'investment')
      expect(dialogName()).toBe('PGE')
      expect(document.activeElement).toBe(button('Następny cel'))
      expect(status().textContent).toBe('Cel 8 z 11: PGE')
    })

    it('puts the focus on the name when the pressed button is off after the step, at the end of the catalogue', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('orlen')).mockReturnValueOnce(new Promise(() => {}))
      const { wrapper, router } = await mountPanel('/targets/orlen', { items: [row('orlen', 'Orlen'), row('pge', 'PGE')] })
      await wrapper.setProps({ position: at(1, 2) })
      button('Następny cel').click()

      void wrapper.setProps({ position: at(2, 2) })
      await router.replace('/targets/pge')
      await flushPromises()

      expect(button('Następny cel').disabled).toBe(true)
      expect(document.activeElement).toBe(dialog().querySelector('h2'))
      expect(status().textContent).toBe('Cel 2 z 2: PGE')
    })

    it('gives the focus to the pressed button once a crossing step ends, when its target opened while it was busy', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValueOnce(card('cel49')).mockReturnValueOnce(new Promise(() => {}))
      const { wrapper, router } = await mountPanel('/targets/cel49', { items: [row('cel49', 'cel49')] })
      await wrapper.setProps({ position: at(50, 120) })
      button('Następny cel').click()
      await wrapper.setProps({ stepping: 'next' })

      // TargetsView moves the address first and ends the step after it: the button is still busy when the target opens.
      await wrapper.setProps({ items: [row('cel50', 'Pierwszy cel strony')], position: at(51, 120) })
      await router.replace('/targets/cel50?page=1')
      await flushPromises()
      expect(document.activeElement).not.toBe(button('Następny cel'))

      await wrapper.setProps({ stepping: null })
      await flushPromises()

      expect(document.activeElement).toBe(button('Następny cel'))
      expect(status().textContent).toBe('Cel 51 z 120: Pierwszy cel strony')
    })

    it("says a step's page failed and gives the focus back to the pressed button, on the same target", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen'))
      const { wrapper } = await mountPanel('/targets/orlen', { items: [row('orlen', 'Orlen')] })
      await wrapper.setProps({ position: at(50, 120) })
      button('Następny cel').click()
      await wrapper.setProps({ stepping: 'next' })

      await wrapper.setProps({ stepping: null, stepError: 'next' })
      await flushPromises()

      expect(dialog().querySelector('.step-error')?.textContent?.trim()).toBe(
        'Nie udało się wczytać następnej strony katalogu.',
      )
      expect(dialogName()).toBe('Orlen')
      expect(document.activeElement).toBe(button('Następny cel'))
      expect(status().textContent).toBe('')
      expect(fetchTargetCard).toHaveBeenCalledTimes(1)
    })
  })

  describe('closing', () => {
    it('goes back in history when the entry before is the same catalogue', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen'))
      const { router } = await mountPanel('/targets/orlen?period=30d&page=1', {
        history: historyWithBack('/targets?period=30d&page=1'),
      })
      const back = vi.spyOn(router, 'back').mockImplementation(() => {})
      const replace = vi.spyOn(router, 'replace')

      button('Zamknij cel').click()
      button('Zamknij cel').click()

      expect(back).toHaveBeenCalledTimes(1)
      expect(replace).not.toHaveBeenCalled()
    })

    it.each([
      ['after a link to the card', null],
      ['when the entry before is another page', '/posts'],
      ['when the entry before is the catalogue with other keys', '/targets?period=7d'],
    ])('replaces the address with the catalogue and its keys %s', async (_, previous) => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen'))
      const { router } = await mountPanel('/targets/orlen?period=30d', { history: historyWithBack(previous) })
      const back = vi.spyOn(router, 'back')

      button('Zamknij cel').click()
      await flushPromises()

      expect(back).not.toHaveBeenCalled()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d')
    })

    it('closes on Escape and on the scrim as on its button', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('orlen'))
      const { router } = await mountPanel('/targets/orlen')
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets')

      await router.push('/targets/orlen')
      await flushPromises()
      document.querySelector<HTMLElement>('.scrim')?.click()
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets')
    })

    it('says which target it showed when it goes', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(card('usd/pln'))
      const { wrapper } = await mountPanel('/targets/usd%2Fpln')
      wrapper.unmount()
      expect(wrapper.emitted('closed')).toEqual([['usd/pln']])
    })
  })
  describe('over a list of one day', () => {
    const YESTERDAY = '2026-10-19'
    /**
     * A list of the targets of one day with the card as its child, under the overview's route names: no route of the
     * catalogue, and a range of its own (no clock).
     */
    function dayRouter(): Router {
      const List = { template: '<div />' }
      return createRouter({
        history: createMemoryHistory(),
        routes: [
          // The card's links lead to the list of posts and a post over it, as in the app.
          { path: '/posts', name: 'posts', component: List, children: [{ path: ':id', name: 'post', component: List }] },
          {
            path: '/',
            name: 'overview',
            component: List,
            children: [
              {
                path: 'day/:name',
                name: 'overview-target',
                component: TargetPanel,
                props: {
                  listRoute: 'overview',
                  cardRoute: 'overview-target',
                  rangeFromQuery: (query: LocationQuery) => ({ day: first(query.day) ?? YESTERDAY }),
                } satisfies TargetCardRouteProps,
              },
            ],
          },
        ],
      })
    }

    function dayCard(key: string, overrides: Partial<TargetCard> = {}): TargetCard {
      return card(key, { period: null, from: '2026-10-12', to: '2026-10-12', posts: 12, ...overrides })
    }

    it("reads the card of the list's day and says the day in its bar", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('orlen'))
      await mountPanel('/day/orlen?day=2026-10-12&scope=all&page=1', { router: dayRouter() })
      expect(fetchTargetCard).toHaveBeenCalledExactlyOnceWith('orlen', { day: '2026-10-12' }, 'all')
      expect(dialog().querySelector('.meta')?.textContent).toContain('12.10.2026')
      expect(dialogName()).toBe('Orlen')
    })

    it('says the day in its bar before the card is there', async () => {
      vi.mocked(fetchTargetCard).mockReturnValue(new Promise(() => {}))
      await mountPanel('/day/orlen', { router: dayRouter() })
      expect(fetchTargetCard).toHaveBeenCalledExactlyOnceWith('orlen', { day: YESTERDAY }, 'investment')
      expect(dialog().querySelector('.meta')?.textContent).toContain('19.10.2026')
    })

    it("says „Pokazano N z M” in the day's words, its links with the card's day", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('orlen'))
      await mountPanel('/day/orlen?day=2026-10-12', { router: dayRouter() })
      expect(dialog().textContent).toContain('Pokazano 1 z 12 z tego dnia')
      expect(link('Wszystkie posty o Orlen').getAttribute('href')).toBe('/posts?target=orlen&from=2026-10-12&to=2026-10-12')
      expect(link('Post p1 o Orlenie').getAttribute('href')).toBe('/posts/p1?target=orlen&from=2026-10-12&to=2026-10-12')
    })

    it("says its empty state in the day's words", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('pge', { posts: 0, statements: [] }))
      await mountPanel('/day/pge?day=2026-10-12', { router: dayRouter() })
      expect(dialog().textContent).toContain('Brak wypowiedzi o tym celu z tego dnia')
      expect(dialog().textContent).toContain('Żaden oceniony post z tego dnia nie wskazuje tego celu.')
    })

    it('reads the card again for another day, and writes another scope into its own route', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('orlen'))
      const { router } = await mountPanel('/day/orlen?day=2026-10-12', { router: dayRouter() })
      await router.replace('/day/orlen?day=2026-10-11')
      await flushPromises()
      expect(fetchTargetCard).toHaveBeenLastCalledWith('orlen', { day: '2026-10-11' }, 'investment')

      const all = [...dialog().querySelectorAll('[aria-label="Zakres postów o celu"] button')].find((option) =>
        option.textContent?.startsWith('Wszystkie'),
      ) as HTMLButtonElement
      all.click()
      await flushPromises()
      expect(router.currentRoute.value.name).toBe('overview-target')
      expect(router.currentRoute.value.fullPath).toBe('/day/orlen?day=2026-10-11&scope=all')
    })

    it("over the app's day overview (`overview-target`): reads the day of the address and closes to the overview", async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('orlen'))
      const { wrapper, router } = await mountPanel('/day/orlen?day=2026-10-12&scope=all&page=1')
      expect(fetchTargetCard).toHaveBeenCalledExactlyOnceWith('orlen', { day: '2026-10-12' }, 'all')
      expect(dialog().querySelector('.meta')?.textContent).toContain('12.10.2026')

      button('Zamknij cel').click()
      await flushPromises()
      expect(router.currentRoute.value.name).toBe('overview')
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&scope=all&page=1')
      wrapper.unmount()
      expect(wrapper.emitted('closed')).toEqual([['orlen']])
    })

    it('closes to its own list, with the list\'s keys', async () => {
      vi.mocked(fetchTargetCard).mockResolvedValue(dayCard('orlen'))
      const { wrapper, router } = await mountPanel('/day/orlen?day=2026-10-12&page=1', { router: dayRouter() })
      button('Zamknij cel').click()
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&page=1')
      // The list's view unmounts the card as the address leaves it; then the card says which target it showed.
      wrapper.unmount()
      expect(wrapper.emitted('closed')).toEqual([['orlen']])
    })
  })
})
