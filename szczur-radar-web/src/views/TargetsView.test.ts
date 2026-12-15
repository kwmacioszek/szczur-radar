import { type VueWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, viewDepthKey } from 'vue-router'
import { fetchMe } from '../api/auth'
import { type TargetItem, type TargetPage, type TargetPeriod, fetchTargets } from '../api/targets'
import { resetSession } from '../auth/session'
import type { PanelPosition } from '../panelSteps'
import { createAppRouter } from '../router'
import TargetsView from './TargetsView.vue'

vi.mock('../api/auth', () => ({ fetchMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
vi.mock('../api/targets', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/targets')>()),
  fetchTargets: vi.fn(),
}))
// The card of a target over the catalogue is not under test here (TargetPanel.test.ts): it shows the keys of the rows it
// was given, the target's place in the catalogue and the state of a step, asks for a step as its bar does (`step`), and,
// as the real one, says which target it showed when it goes.
vi.mock('./TargetPanel.vue', async () => {
  const { defineComponent, h, onBeforeUnmount } = await import('vue')
  const { useRoute } = await import('vue-router')
  return {
    default: defineComponent({
      name: 'TargetPanel',
      props: {
        items: { type: Array as () => TargetItem[], default: () => [] },
        position: { type: Object as () => PanelPosition | null, default: null },
        stepping: { type: String, default: null },
        stepError: { type: String, default: null },
      },
      emits: ['closed', 'step'],
      setup(props, { emit }) {
        const key = String(useRoute().params.name)
        onBeforeUnmount(() => emit('closed', key))
        return () =>
          h('div', {
            class: 'panel-stub',
            'data-items': props.items.map((item) => item.key).join(','),
            'data-position': props.position
              ? `${props.position.number} z ${props.position.total}, ${props.position.hasPrevious}, ${props.position.hasNext}`
              : '',
            'data-stepping': props.stepping ?? '',
            'data-step-error': props.stepError ?? '',
          })
      },
    }),
  }
})

const DAYS: Record<TargetPeriod, { from: string; to: string }> = {
  yesterday: { from: '2026-10-19', to: '2026-10-19' },
  '7d': { from: '2026-10-13', to: '2026-10-19' },
  '30d': { from: '2026-09-20', to: '2026-10-19' },
}

function target(key: string, overrides: Partial<TargetItem> = {}): TargetItem {
  return { key, name: key.toUpperCase(), kind: 'company', posts: 6, bullish: 3, bearish: 2, other: 1, ...overrides }
}

/** An answer of `total` targets with these items, in `period` (7 days by default), with the scope counts given. */
function answer(
  items: TargetItem[],
  total = items.length,
  { period = '7d', page = 0, counts = { investment: 40, all: 52 } }: Partial<{
    period: TargetPeriod
    page: number
    counts: { investment: number; all: number }
  }> = {},
): TargetPage {
  return {
    items,
    page,
    size: 50,
    total,
    period,
    ...DAYS[period],
    order: 'posts',
    scope: 'investment',
    scopeCounts: counts,
  }
}

function never<T>(): Promise<T> {
  return new Promise(() => {})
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

/** `attachTo`: in the document, for focus. */
async function mountTargets(path = '/targets', attachTo?: HTMLElement) {
  const history = createMemoryHistory()
  const router = createAppRouter(history)
  await router.push(path)
  // The first navigation leaves the memory history's start for another path: the router's own scroll to the top.
  await flushPromises()
  vi.mocked(window.scrollTo).mockClear()
  // Under the shell's RouterView, as in the app: the view's own RouterView renders a target's card, its child.
  const wrapper = mount(TargetsView, { global: { plugins: [router], provide: { [viewDepthKey as symbol]: 2 } }, attachTo })
  await flushPromises()
  return { wrapper, router, history }
}

function button(wrapper: VueWrapper, text: string) {
  const found = wrapper.findAll('button').find((candidate) => candidate.text() === text)
  if (!found) throw new Error(`no button "${text}"`)
  return found
}

function group(wrapper: VueWrapper, name: string) {
  return wrapper.get(`[role="group"][aria-label="${name}"]`)
}

/** The arguments of the last request: period, scope, name, order, page; the catalogue always asks for a period. */
function lastRequest() {
  const call = vi.mocked(fetchTargets).mock.lastCall
  if (!call) return undefined
  const [range, scope, q, order, page] = call
  expect(range).toHaveProperty('period')
  return ['period' in range ? range.period : range.day, scope, q, order, page]
}

function heading(wrapper: VueWrapper) {
  return wrapper.get('h1').element
}

enableAutoUnmount(afterEach)

describe('TargetsView', () => {
  beforeEach(() => {
    resetSession()
    vi.mocked(fetchMe).mockReset().mockResolvedValue({ id: '1', email: 'user@example.com', role: 'user' })
    vi.mocked(fetchTargets).mockReset()
    // jsdom does not implement scrolling.
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.mocked(window.scrollTo).mockRestore()
    vi.useRealTimers()
  })

  describe('the request', () => {
    it('asks for the defaults on an empty address: 7 days, investment posts, no name, the most posts first', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([]))
      await mountTargets()
      expect(fetchTargets).toHaveBeenCalledTimes(1)
      expect(lastRequest()).toEqual(['7d', 'investment', '', 'posts', 0])
    })

    it('asks for what the address says', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      await mountTargets('/targets?period=30d&scope=all&q=%23Orlen&order=name&page=2')
      expect(lastRequest()).toEqual(['30d', 'all', '#Orlen', 'name', 2])
    })

    it('asks for the default instead of an unknown period or order', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([]))
      await mountTargets('/targets?period=today&order=BULLISH')
      expect(lastRequest()).toEqual(['7d', 'investment', '', 'posts', 0])
    })
  })

  describe('the table', () => {
    it('shows each target with its kind, its counts and the bar of its stances', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(
        answer([target('orlen', { name: 'Orlen', posts: 61, bullish: 33, bearish: 17, other: 11 })]),
      )
      const { wrapper } = await mountTargets()

      expect(wrapper.findAll('thead th').map((cell) => cell.text())).toEqual([
        'Cel',
        'Posty',
        'Wzrostowe',
        'Spadkowe',
        'Pozostałe',
        'Udział',
      ])
      const row = wrapper.get('tbody tr')
      const name = row.get('th')
      expect(name.attributes('scope')).toBe('row')
      expect(name.get('a').text()).toBe('Orlen')
      expect(name.text()).toContain('spółka')
      expect(row.findAll('td.num').map((cell) => cell.text())).toEqual(['61', '33', '17', '11'])
      expect(row.get('[role="img"]').attributes('aria-label')).toBe(
        'Stanowiska wobec Orlen: 33 wzrostowe, 17 spadkowych, 11 pozostałych',
      )
      expect(wrapper.text()).toContain(
        'Pozostałe to stanowiska neutralne, mieszane, niejasne i posty bez stanowiska wobec celu.',
      )
    })

    it('marks the zero counts', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('pkn', { posts: 4, bullish: 0, bearish: 0, other: 4 })]))
      const { wrapper } = await mountTargets()
      const cells = wrapper.findAll('tbody td.num')
      expect(cells.map((cell) => cell.classes('zero'))).toEqual([false, true, true, false])
    })

    it("links a target's name to its card by its key, with the catalogue's keys kept", async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen', { name: 'Orlen' })]))
      const { wrapper } = await mountTargets('/targets?period=30d')
      expect(wrapper.get('tbody th a').attributes('href')).toBe('/targets/orlen?period=30d')

      vi.mocked(fetchTargets).mockResolvedValue(answer([target('usd/pln', { name: 'USD/PLN' })]))
      const { wrapper: all } = await mountTargets('/targets?period=30d&scope=all&order=name&page=1')
      expect(all.get('tbody th a').attributes('href')).toBe('/targets/usd%2Fpln?period=30d&scope=all&order=name&page=1')
    })

    it('names the table by its period and days', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      const { wrapper } = await mountTargets('/targets?period=30d')
      expect(wrapper.get('caption').text()).toBe(
        'Cele z liczbą postów i udziałem stanowisk, ostatnie 30 dni (20.09–19.10.2026)',
      )
    })

    it('names one day without a range', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: 'yesterday' }))
      const { wrapper } = await mountTargets('/targets?period=yesterday')
      expect(wrapper.get('caption').text()).toBe('Cele z liczbą postów i udziałem stanowisk, wczoraj (19.10.2026)')
    })
  })

  describe('the subtitle', () => {
    it.each([
      [1, '7d', '1 cel w postach z ostatnich 7 dni'],
      [3, '30d', '3 cele w postach z ostatnich 30 dni'],
      [11, 'yesterday', '11 celów w postach z wczoraj'],
      [22, '7d', '22 cele w postach z ostatnich 7 dni'],
      [12345, '30d', '12\u00a0345 celów w postach z ostatnich 30 dni'],
    ] as const)('says %i targets of %s in their Polish form', async (total, period, text) => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], total, { period }))
      const { wrapper } = await mountTargets(`/targets?period=${period}`)
      expect(wrapper.get('.page-sub').text()).toBe(text)
    })

    it('has none while the first answer loads', async () => {
      vi.mocked(fetchTargets).mockReturnValue(never())
      const { wrapper } = await mountTargets()
      expect(wrapper.find('.page-sub').exists()).toBe(false)
    })
  })

  describe('the controls', () => {
    it('shows the scope counts of the answer, and none while the first answer loads', async () => {
      const first = deferred<TargetPage>()
      vi.mocked(fetchTargets).mockReturnValue(first.promise)
      const { wrapper } = await mountTargets()
      const scope = group(wrapper, 'Zakres postów')
      expect(scope.findAll('button').every((option) => option.attributes('disabled') !== undefined)).toBe(true)

      first.resolve(answer([target('orlen')], 1, { counts: { investment: 40, all: 52 } }))
      await flushPromises()
      expect(scope.findAll('button').map((option) => option.text())).toEqual(['Inwestycyjne 40', 'Wszystkie 52'])
    })

    it('marks the period of the address in the group „Okres”', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([]))
      const { wrapper } = await mountTargets('/targets?period=30d')
      const options = group(wrapper, 'Okres').findAll('button')
      expect(options.map((option) => option.text())).toEqual(['Wczoraj', '7 dni', '30 dni'])
      expect(options.map((option) => option.attributes('aria-pressed'))).toEqual(['false', 'false', 'true'])
    })

    it('puts another period into the address, from the first page, and focuses the heading once it is there', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 120, { page: 1 }))
      const { wrapper, router } = await mountTargets('/targets?page=1', document.body)

      const option = group(wrapper, 'Okres').findAll('button').find((candidate) => candidate.text() === '30 dni')
      await option?.trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d')
      expect(lastRequest()).toEqual(['30d', 'investment', '', 'posts', 0])
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it('switches the scope, keeping the table and focusing the heading', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')]))
      const { wrapper, router } = await mountTargets('/targets', document.body)
      const later = deferred<TargetPage>()
      vi.mocked(fetchTargets).mockReturnValue(later.promise)

      await button(wrapper, 'Wszystkie 52').trigger('click')
      await flushPromises()
      // While the other scope loads, the rows stay and the counts too.
      expect(router.currentRoute.value.fullPath).toBe('/targets?scope=all')
      expect(wrapper.findAll('tbody tr')).toHaveLength(1)
      expect(wrapper.get('.targets').attributes('aria-busy')).toBe('true')
      expect(button(wrapper, 'Wszystkie 52').attributes('aria-pressed')).toBe('true')

      later.resolve(answer([target('orlen')]))
      await flushPromises()
      expect(lastRequest()).toEqual(['7d', 'all', '', 'posts', 0])
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it('switches the order with one button that opens no menu', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')]))
      const { wrapper, router } = await mountTargets('/targets', document.body)
      const order = button(wrapper, 'Kolejność: liczba postów')
      expect(order.attributes('aria-expanded')).toBeUndefined()

      await order.trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?order=name')
      expect(lastRequest()).toEqual(['7d', 'investment', '', 'name', 0])
      expect(button(wrapper, 'Kolejność: nazwa').exists()).toBe(true)
      expect(document.activeElement).toBe(heading(wrapper))

      await button(wrapper, 'Kolejność: nazwa').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets')
    })
  })

  describe('the name', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    })

    it('goes into the address only once typing rests, replacing the history entry, and keeps the focus', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      const { wrapper, router, history } = await mountTargets('/targets?period=30d&page=1', document.body)
      const field = wrapper.get('input[type="search"]')
      expect(field.attributes('aria-label')).toBe('Szukaj celu')
      expect(field.attributes('placeholder')).toBe('Szukaj celu po nazwie')
      ;(field.element as HTMLInputElement).focus()
      const pushes = vi.spyOn(history, 'push')
      const replaces = vi.spyOn(history, 'replace')

      await field.setValue('or')
      await vi.advanceTimersByTimeAsync(200)
      await field.setValue('orl')
      await vi.advanceTimersByTimeAsync(299)
      expect(replaces).not.toHaveBeenCalled()
      expect(fetchTargets).toHaveBeenCalledTimes(1)

      await vi.advanceTimersByTimeAsync(1)
      await flushPromises()
      expect(replaces).toHaveBeenCalledTimes(1)
      expect(pushes).not.toHaveBeenCalled()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d&q=orl')
      expect(lastRequest()).toEqual(['30d', 'investment', 'orl', 'posts', 0])
      expect(document.activeElement).toBe(field.element)
    })

    it('asks nothing again for white space around the same name', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1))
      const { wrapper, router } = await mountTargets('/targets?q=orlen')
      const field = wrapper.get('input[type="search"]')
      expect((field.element as HTMLInputElement).value).toBe('orlen')

      await field.setValue(' orlen ')
      await vi.advanceTimersByTimeAsync(300)
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?q=orlen')
      expect(fetchTargets).toHaveBeenCalledTimes(1)
    })

    it('follows the address when it changes the name (back)', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1))
      const { wrapper, router } = await mountTargets('/targets?q=orlen')
      await router.push('/targets?q=pko')
      await flushPromises()
      expect((wrapper.get('input[type="search"]').element as HTMLInputElement).value).toBe('pko')
    })

    it('with no target says so, and its button clears the name and focuses the heading', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([], 0))
      const { wrapper, router } = await mountTargets('/targets?q=zzz', document.body)
      expect(wrapper.get('h2').text()).toBe('Brak celów o tej nazwie')
      expect(wrapper.get('[role="status"]').text()).toBe('Żaden cel nie pasuje do nazwy.')

      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1))
      await button(wrapper, 'Wyczyść wyszukiwanie').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets')
      expect((wrapper.get('input[type="search"]').element as HTMLInputElement).value).toBe('')
      expect(wrapper.findAll('tbody tr')).toHaveLength(1)
      expect(document.activeElement).toBe(heading(wrapper))
    })
  })

  describe('the states', () => {
    it('shows a skeleton in a busy area while the first answer loads', async () => {
      vi.mocked(fetchTargets).mockReturnValue(never())
      const { wrapper } = await mountTargets()
      expect(wrapper.get('.targets').attributes('aria-busy')).toBe('true')
      expect(wrapper.text()).toContain('Wczytywanie…')
      expect(wrapper.find('table').exists()).toBe(false)
    })

    it('says that a shorter period has no target and leads to 30 days', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([], 0, { counts: { investment: 0, all: 0 } }))
      const { wrapper, router } = await mountTargets('/targets', document.body)
      expect(wrapper.get('h2').text()).toBe('Brak celów w tym okresie')
      expect(wrapper.text()).toContain('Żaden oceniony post z ostatnich 7 dni nie wskazuje celu.')
      expect(wrapper.find('table').exists()).toBe(false)

      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      await button(wrapper, 'Pokaż 30 dni').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d')
      expect(wrapper.findAll('tbody tr')).toHaveLength(1)
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it('has no way to a longer period when 30 days have no target', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([], 0, { period: '30d' }))
      const { wrapper } = await mountTargets('/targets?period=30d')
      expect(wrapper.get('h2').text()).toBe('Brak celów w tym okresie')
      expect(wrapper.findAll('.targets button')).toHaveLength(0)
    })

    it('shows an error with a retry that keeps the address, then the table', async () => {
      vi.mocked(fetchTargets).mockRejectedValue(new Error('500'))
      const { wrapper, router } = await mountTargets('/targets?period=30d', document.body)
      expect(wrapper.get('[role="alert"]').text()).toContain('Nie udało się wczytać celów')

      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      await button(wrapper, 'Spróbuj ponownie').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d')
      expect(lastRequest()).toEqual(['30d', 'investment', '', 'posts', 0])
      expect(wrapper.findAll('tbody tr')).toHaveLength(1)
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it('announces the count of targets in its status line', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 11))
      const { wrapper } = await mountTargets()
      expect(wrapper.get('[role="status"]').text()).toBe('Cele: 11')
    })

    it('says that a page past the end does not exist and leads to the last one', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([], 60, { page: 4 }))
      const { wrapper, router } = await mountTargets('/targets?page=4')
      expect(wrapper.get('h2').text()).toBe('Nie ma strony 5')

      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 60, { page: 1 }))
      await button(wrapper, 'Przejdź do strony 2').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?page=1')
      expect(lastRequest()).toEqual(['7d', 'investment', '', 'posts', 1])
    })
  })

  describe('the pages', () => {
    const FIRST = Array.from({ length: 50 }, (_, at) => target(`cel${at}`))

    it('has "Poprzednie" and "Następne": the next page keeps the table, goes to the top and focuses the heading', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer(FIRST, 120))
      const { wrapper, router } = await mountTargets('/targets?period=30d', document.body)
      const pager = wrapper.get('nav[aria-label="Strony"]')
      expect(pager.text()).toContain('Strona 1 z 3')
      expect(button(wrapper, 'Poprzednie').attributes('disabled')).toBeDefined()

      const next = deferred<TargetPage>()
      vi.mocked(fetchTargets).mockReturnValue(next.promise)
      await button(wrapper, 'Następne').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d&page=1')
      // The table stays while its next page loads; the button towards it is busy.
      expect(wrapper.findAll('tbody tr')).toHaveLength(50)
      expect(wrapper.get('nav[aria-label="Strony"] [aria-busy="true"]').text()).toContain('Wczytywanie…')
      expect(window.scrollTo).not.toHaveBeenCalled()

      next.resolve(answer([target('cel50')], 120, { page: 1 }))
      await flushPromises()
      expect(lastRequest()).toEqual(['30d', 'investment', '', 'posts', 1])
      expect(wrapper.get('nav[aria-label="Strony"]').text()).toContain('Strona 2 z 3')
      expect(window.scrollTo).toHaveBeenCalledWith({ top: 0 })
      expect(document.activeElement).toBe(heading(wrapper))

      vi.mocked(fetchTargets).mockResolvedValue(answer(FIRST, 120))
      await button(wrapper, 'Poprzednie').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets?period=30d')
    })

    it('drops an answer overtaken by a later request', async () => {
      const slow = deferred<TargetPage>()
      vi.mocked(fetchTargets).mockReturnValueOnce(slow.promise)
      const { wrapper, router } = await mountTargets('/targets')
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('pko')], 1, { period: '30d' }))
      await router.push('/targets?period=30d')
      await flushPromises()

      slow.resolve(answer([target('orlen')], 1))
      await flushPromises()
      expect(wrapper.get('tbody th a').text()).toBe('PKO')
    })
  })

  describe("a target's card over the catalogue", () => {
    function rowLink(wrapper: VueWrapper, key: string) {
      const found = wrapper
        .findAll('tbody th a')
        .find((link) => link.attributes('href')?.split('?')[0] === `/targets/${encodeURIComponent(key)}`)
      if (!found) throw new Error(`no row of target ${key}`)
      return found
    }

    function panel(wrapper: VueWrapper) {
      return wrapper.find('.panel-stub')
    }

    function askStep(wrapper: VueWrapper, direction: 'previous' | 'next') {
      wrapper.findComponent({ name: 'TargetPanel' }).vm.$emit('step', direction)
    }

    const PAGE = Array.from({ length: 50 }, (_, at) => target(`cel${at}`))

    it('reads the catalogue of the address on a direct entry to a card, and draws the card over it', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen'), target('pge')], 11, { period: '30d' }))
      const { wrapper } = await mountTargets('/targets/pge?period=30d&order=name')
      expect(fetchTargets).toHaveBeenCalledTimes(1)
      expect(lastRequest()).toEqual(['30d', 'investment', '', 'name', 0])
      expect(panel(wrapper).attributes('data-items')).toBe('orlen,pge')
    })

    it('marks the row of the open target and gives the card its place in the catalogue', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen'), target('pge'), target('pko')], 3))
      const { wrapper } = await mountTargets('/targets/pge')
      expect(rowLink(wrapper, 'pge').attributes('aria-current')).toBe('true')
      expect(rowLink(wrapper, 'orlen').attributes('aria-current')).toBeUndefined()
      expect(wrapper.findAll('tbody tr').map((row) => row.classes('is-selected'))).toEqual([false, true, false])
      expect(panel(wrapper).attributes('data-position')).toBe('2 z 3, true, true')
    })

    it('counts the place from the page on screen, and gives none for a target off it', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('cel50'), target('cel51')], 52, { page: 1 }))
      const { wrapper, router } = await mountTargets('/targets/cel51?page=1')
      expect(panel(wrapper).attributes('data-position')).toBe('52 z 52, true, false')

      await router.push('/targets/inny?page=1')
      await flushPromises()
      expect(panel(wrapper).attributes('data-position')).toBe('')
    })

    it('gives the card no rows while the catalogue loads or after its error', async () => {
      vi.mocked(fetchTargets).mockReturnValueOnce(never())
      const loading = await mountTargets('/targets/orlen')
      expect(panel(loading.wrapper).attributes('data-items')).toBe('')
      loading.wrapper.unmount()

      vi.mocked(fetchTargets).mockRejectedValueOnce(new TypeError('Failed to fetch'))
      const failed = await mountTargets('/targets/orlen')
      expect(panel(failed.wrapper).attributes('data-items')).toBe('')
    })

    it('neither reloads nor scrolls the catalogue when a card opens over it and closes', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen')], 1, { period: '30d' }))
      const { wrapper, router } = await mountTargets('/targets?period=30d', document.body)

      await rowLink(wrapper, 'orlen').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/targets/orlen?period=30d')
      expect(panel(wrapper).exists()).toBe(true)
      await router.push('/targets?period=30d')
      await flushPromises()

      expect(panel(wrapper).exists()).toBe(false)
      expect(fetchTargets).toHaveBeenCalledTimes(1)
      expect(window.scrollTo).not.toHaveBeenCalled()
    })

    it('puts the focus back on the name of the target whose card closed, or on the heading when it is not on the page', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer([target('orlen'), target('pge')], 2))
      const { wrapper, router } = await mountTargets('/targets/pge', document.body)

      await router.push('/targets')
      await flushPromises()
      expect(document.activeElement).toBe(rowLink(wrapper, 'pge').element)
      expect(rowLink(wrapper, 'pge').attributes('aria-current')).toBeUndefined()

      await router.push('/targets/inny')
      await flushPromises()
      await router.push('/targets')
      await flushPromises()
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it("reads the catalogue in the card's new scope under it, the page kept, without scrolling or taking the focus", async () => {
      vi.mocked(fetchTargets).mockResolvedValue(answer(PAGE, 120, { page: 1 }))
      const { wrapper, router } = await mountTargets('/targets/cel3?page=1', document.body)
      const later = deferred<TargetPage>()
      vi.mocked(fetchTargets).mockReturnValue(later.promise)

      // The card's own switch writes the scope into the address, as TargetPanel does.
      await router.push('/targets/cel3?page=1&scope=all')
      await flushPromises()
      // The rows stay while the other scope loads, and so does the card's place.
      expect(wrapper.findAll('tbody tr')).toHaveLength(50)
      expect(panel(wrapper).attributes('data-position')).toBe('54 z 120, true, true')

      later.resolve(answer(PAGE, 120, { page: 1, counts: { investment: 40, all: 52 } }))
      await flushPromises()
      expect(lastRequest()).toEqual(['7d', 'all', '', 'posts', 1])
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).not.toBe(heading(wrapper))
    })

    describe('steps to the previous and the next target', () => {
      it('has no previous target at the start of the catalogue and no next one at its end', async () => {
        vi.mocked(fetchTargets)
          .mockResolvedValueOnce(answer([target('a'), target('b')], 52))
          .mockResolvedValueOnce(answer([target('y'), target('z')], 52, { page: 1 }))
        const first = await mountTargets('/targets/a')
        expect(panel(first.wrapper).attributes('data-position')).toBe('1 z 52, false, true')
        first.wrapper.unmount()

        const last = await mountTargets('/targets/z?page=1')
        expect(panel(last.wrapper).attributes('data-position')).toBe('52 z 52, true, false')
      })

      it('moves to the neighbouring row of the page on screen at once, with the same keys, without a request', async () => {
        vi.mocked(fetchTargets).mockResolvedValue(answer([target('a'), target('b'), target('c')], 120, { period: '30d' }))
        const { wrapper, router } = await mountTargets('/targets/b?period=30d&scope=all')
        const replace = vi.spyOn(router, 'replace')

        askStep(wrapper, 'next')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/targets/c?period=30d&scope=all')

        askStep(wrapper, 'previous')
        await flushPromises()
        askStep(wrapper, 'previous')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/targets/a?period=30d&scope=all')
        expect(replace).toHaveBeenCalledTimes(3)
        expect(fetchTargets).toHaveBeenCalledTimes(1)
        expect(panel(wrapper).attributes('data-position')).toBe('1 z 120, false, true')
      })

      it("crosses the page's edge: loads the next page of the catalogue under the card, then opens its first target", async () => {
        const next = deferred<TargetPage>()
        vi.mocked(fetchTargets).mockResolvedValueOnce(answer(PAGE, 120, { period: '30d' })).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountTargets('/targets/cel49?period=30d', document.body)

        askStep(wrapper, 'next')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/targets/cel49?period=30d&page=1')
        expect(lastRequest()).toEqual(['30d', 'investment', '', 'posts', 1])
        expect(panel(wrapper).attributes('data-stepping')).toBe('next')
        // The table stays under the card while the page loads.
        expect(wrapper.findAll('tbody tr')).toHaveLength(50)

        next.resolve(answer([target('cel50'), target('cel51')], 120, { period: '30d', page: 1 }))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/targets/cel50?period=30d&page=1')
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
        expect(panel(wrapper).attributes('data-items')).toBe('cel50,cel51')
        expect(panel(wrapper).attributes('data-position')).toBe('51 z 120, true, true')
        // A card is open over it: the catalogue neither scrolls nor takes the focus.
        expect(window.scrollTo).not.toHaveBeenCalled()
        expect(document.activeElement).not.toBe(heading(wrapper))
      })

      it("crosses back to the previous page's last target, without the page in the address", async () => {
        vi.mocked(fetchTargets)
          .mockResolvedValueOnce(answer([target('cel50'), target('cel51')], 120, { page: 1 }))
          .mockResolvedValueOnce(answer(PAGE, 120))
        const { wrapper, router } = await mountTargets('/targets/cel50?page=1')

        askStep(wrapper, 'previous')
        await flushPromises()

        expect(lastRequest()).toEqual(['7d', 'investment', '', 'posts', 0])
        expect(router.currentRoute.value.fullPath).toBe('/targets/cel49')
      })

      it('ignores a second step while a step crosses the page’s edge', async () => {
        const next = deferred<TargetPage>()
        vi.mocked(fetchTargets).mockResolvedValueOnce(answer(PAGE, 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountTargets('/targets/cel49')
        askStep(wrapper, 'next')
        await flushPromises()

        askStep(wrapper, 'previous')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/targets/cel49?page=1')
        expect(fetchTargets).toHaveBeenCalledTimes(2)

        next.resolve(answer([target('cel50')], 120, { page: 1 }))
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/targets/cel50?page=1')
      })

      it('drops the step when the card closes while its page loads: no target opens after it', async () => {
        const next = deferred<TargetPage>()
        vi.mocked(fetchTargets).mockResolvedValueOnce(answer(PAGE, 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountTargets('/targets/cel49')
        askStep(wrapper, 'next')
        await flushPromises()

        // "Zamknij cel": the catalogue with the address's keys.
        await router.replace('/targets?page=1')
        await flushPromises()
        next.resolve(answer([target('cel50')], 120, { page: 1 }))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/targets?page=1')
        expect(panel(wrapper).exists()).toBe(false)
        expect(wrapper.findAll('tbody tr')).toHaveLength(1)
      })

      it("keeps the catalogue and its page after a step's page fails, and says so to the card", async () => {
        const next = deferred<TargetPage>()
        vi.mocked(fetchTargets).mockResolvedValueOnce(answer(PAGE, 120, { period: '30d' })).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountTargets('/targets/cel49?period=30d', document.body)
        askStep(wrapper, 'next')
        await flushPromises()

        next.reject(new TypeError('Failed to fetch'))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/targets/cel49?period=30d')
        expect(fetchTargets).toHaveBeenCalledTimes(2)
        expect(wrapper.find('.targets [role="alert"]').exists()).toBe(false)
        expect(wrapper.findAll('tbody tr')).toHaveLength(50)
        expect(wrapper.get('nav[aria-label="Strony"]').text()).toContain('Strona 1 z 3')
        expect(wrapper.get('.targets').attributes('aria-busy')).toBeUndefined()
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
        expect(panel(wrapper).attributes('data-step-error')).toBe('next')
        expect(panel(wrapper).attributes('data-position')).toBe('50 z 120, true, true')
        expect(window.scrollTo).not.toHaveBeenCalled()
        expect(document.activeElement).not.toBe(heading(wrapper))

        // The error goes with its address; the step can be asked for again.
        vi.mocked(fetchTargets).mockResolvedValueOnce(answer([target('cel50')], 120, { period: '30d', page: 1 }))
        askStep(wrapper, 'next')
        await flushPromises()
        expect(panel(wrapper).attributes('data-step-error')).toBe('')
        expect(router.currentRoute.value.fullPath).toBe('/targets/cel50?period=30d&page=1')
      })
    })
  })
})
