import { type VueWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, viewDepthKey } from 'vue-router'
import { fetchMe } from '../api/auth'
import { type DayOverview, type DayTarget, fetchOverview } from '../api/overview'
import { type TargetItem, type TargetPage, fetchTargets } from '../api/targets'
import { resetSession } from '../auth/session'
import type { PanelPosition } from '../panelSteps'
import { overviewRange } from '../overviewQuery'
import { createAppRouter } from '../router'
import OverviewView from './OverviewView.vue'

vi.mock('../api/auth', () => ({ fetchMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
vi.mock('../api/overview', () => ({ fetchOverview: vi.fn() }))
vi.mock('../api/targets', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/targets')>()),
  fetchTargets: vi.fn(),
}))
// The card of a target over the overview is not under test here (TargetPanel.test.ts): it shows the keys of the rows
// it was given and the target's place in the table, asks for a step as its bar does (`step`), and, as the real one,
// says which target it showed last when it goes (a step keeps the panel and changes its target).
vi.mock('./TargetPanel.vue', async () => {
  const { defineComponent, h, onBeforeUnmount, watchEffect } = await import('vue')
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
        const route = useRoute()
        let key = ''
        watchEffect(() => {
          if (route.name === 'overview-target') key = String(route.params.name)
        })
        onBeforeUnmount(() => emit('closed', key))
        return () =>
          h('div', {
            class: 'panel-stub',
            'data-items': props.items.map((item) => item.key).join(','),
            'data-position': props.position ? `${props.position.number} z ${props.position.total}` : '',
          })
      },
    }),
  }
})

/** The tests' moment: 20.10.2026 in Warsaw, so yesterday is 19.10. */
const NOW = new Date('2026-10-20T10:00:00Z')
const YESTERDAY = '2026-10-19'

function target(key: string, overrides: Partial<TargetItem> = {}): TargetItem {
  return { key, name: key.toUpperCase(), kind: 'company', posts: 6, bullish: 3, bearish: 2, other: 1, ...overrides }
}

function dayTarget(key: string, overrides: Partial<DayTarget> = {}): DayTarget {
  return {
    ...target(key),
    statements: [
      {
        postId: `post-${key}`,
        source: 'wykop',
        channel: 'gielda',
        itemType: 'post',
        publishedAt: '2026-10-12T07:41:00Z',
        title: `O ${key}`,
        author: 'autor',
        stances: [{ direction: 'bullish', hedged: false }],
      },
    ],
    ...overrides,
  }
}

function overview(overrides: Partial<DayOverview> = {}): DayOverview {
  return {
    day: '2026-10-12',
    scope: 'investment',
    scopeCounts: { investment: 128, all: 165 },
    sources: [
      { source: 'wykop', posts: 96 },
      { source: 'reddit', posts: 32 },
    ],
    targets: 41,
    stances: 164,
    bullish: 74,
    bearish: 38,
    other: 52,
    top: [dayTarget('orlen'), dayTarget('cdr'), dayTarget('nvda')],
    earlierDay: null,
    ...overrides,
  }
}

function page(items: TargetItem[], total = items.length, at = 0, day = '2026-10-12'): TargetPage {
  return {
    items,
    page: at,
    size: 50,
    total,
    period: null,
    from: day,
    to: day,
    order: 'posts',
    scope: 'investment',
    scopeCounts: { investment: 128, all: 165 },
  }
}

const ROWS = [target('orlen'), target('cdr'), target('nvda'), target('xtb')]

function never<T>(): Promise<T> {
  return new Promise(() => {})
}

/** `attachTo`: in the document, for focus. */
async function mountOverview(path = '/?day=2026-10-12', attachTo?: HTMLElement) {
  const router = createAppRouter(createMemoryHistory())
  await router.push(path)
  await flushPromises()
  vi.mocked(window.scrollTo).mockClear()
  // Under the shell's RouterView, as in the app: the view's own RouterView renders a target's card, its child.
  const wrapper = mount(OverviewView, { global: { plugins: [router], provide: { [viewDepthKey as symbol]: 2 } }, attachTo })
  await flushPromises()
  return { wrapper, router }
}

function button(wrapper: VueWrapper, name: string) {
  const found = wrapper
    .findAll('button')
    .find((candidate) => (candidate.attributes('aria-label') ?? candidate.text()) === name)
  if (!found) throw new Error(`no button "${name}"`)
  return found
}

function region(wrapper: VueWrapper, title: string) {
  const heading = wrapper.findAll('h2').find((candidate) => candidate.text() === title)
  if (!heading) throw new Error(`no region "${title}"`)
  return wrapper.get(`section[aria-labelledby="${heading.attributes('id')}"]`)
}

/** The tiles: each caption with its number and its explanation. */
function tiles(wrapper: VueWrapper): string[][] {
  return wrapper
    .findAll('dl.figures > div')
    .map((tile) => [tile.get('dt').text(), tile.find('.num').text(), tile.find('.sub').exists() ? tile.get('.sub').text() : ''])
}

function heading(wrapper: VueWrapper) {
  return wrapper.get('h1').element
}

function dayField(wrapper: VueWrapper) {
  return wrapper.get('input[aria-label="Dzień"]')
}

function rowLink(wrapper: VueWrapper, key: string) {
  const found = wrapper.findAll('tbody th a').find((link) => link.attributes('href')?.split('?')[0] === `/day/${key}`)
  if (!found) throw new Error(`no row of target ${key}`)
  return found
}

function cardLink(wrapper: VueWrapper, key: string) {
  const found = wrapper.findAll('article h3 a').find((link) => link.attributes('href')?.split('?')[0] === `/day/${key}`)
  if (!found) throw new Error(`no card of target ${key}`)
  return found
}

enableAutoUnmount(afterEach)

describe('OverviewView', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: NOW })
    resetSession()
    vi.mocked(fetchMe).mockReset().mockResolvedValue({ id: '1', email: 'user@example.com', role: 'user' })
    vi.mocked(fetchOverview).mockReset().mockResolvedValue(overview())
    vi.mocked(fetchTargets).mockReset().mockResolvedValue(page(ROWS, 41))
    // jsdom does not implement scrolling.
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.mocked(window.scrollTo).mockRestore()
    vi.useRealTimers()
  })

  describe('the requests', () => {
    it('asks for yesterday in Warsaw, the investment posts and the first page of the table on an empty address', async () => {
      await mountOverview('/')
      expect(fetchOverview).toHaveBeenCalledWith(YESTERDAY, 'investment')
      expect(fetchTargets).toHaveBeenCalledWith({ day: YESTERDAY }, 'investment', '', 'posts', 0, 50)
    })

    it('asks for what the address says, and for yesterday instead of a later day', async () => {
      await mountOverview('/?day=2026-10-12&scope=all&page=1')
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-12', 'all')
      expect(fetchTargets).toHaveBeenLastCalledWith({ day: '2026-10-12' }, 'all', '', 'posts', 1, 50)

      await mountOverview('/?day=2026-10-20')
      expect(fetchOverview).toHaveBeenLastCalledWith(YESTERDAY, 'investment')
    })
  })

  describe('the header', () => {
    it('names the day in words under the heading and gives the scope switch the day\'s counts', async () => {
      const { wrapper } = await mountOverview()
      expect(wrapper.get('h1').text()).toBe('Przegląd dnia')
      expect(wrapper.get('.page-sub').text()).toBe('poniedziałek, 12 października 2026')
      const scope = wrapper.get('[role="group"][aria-label="Zakres postów"]')
      expect(scope.findAll('button').map((option) => option.text().replace(/\s+/g, ' '))).toEqual([
        'Inwestycyjne 128',
        'Wszystkie 165',
      ])
    })

    it('turns "Następny dzień" off on yesterday, and on with an earlier day', async () => {
      const latest = await mountOverview('/')
      expect(button(latest.wrapper, 'Następny dzień').attributes('disabled')).toBeDefined()
      expect(button(latest.wrapper, 'Poprzedni dzień').attributes('disabled')).toBeUndefined()
      expect(dayField(latest.wrapper).attributes('max')).toBe(YESTERDAY)
      latest.wrapper.unmount()

      const earlier = await mountOverview()
      expect(button(earlier.wrapper, 'Następny dzień').attributes('disabled')).toBeUndefined()
    })

    it('moves a day back and forth in the address, keeping the scope, from the first page, and focuses the heading', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12&scope=all&page=1', document.body)

      await button(wrapper, 'Poprzedni dzień').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-11&scope=all')
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-11', 'all')
      expect(fetchTargets).toHaveBeenLastCalledWith({ day: '2026-10-11' }, 'all', '', 'posts', 0, 50)
      expect(document.activeElement).toBe(heading(wrapper))
      expect((dayField(wrapper).element as HTMLInputElement).value).toBe('2026-10-11')

      await button(wrapper, 'Następny dzień').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&scope=all')
    })

    it('writes no day for yesterday, the default', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-18')
      await button(wrapper, 'Następny dzień').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/')
    })

    it('switches the scope into the address, from the first page, keeping the numbers while it loads', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12&page=1', document.body)
      vi.mocked(fetchOverview).mockReturnValue(never())

      await button(wrapper, 'Wszystkie 165').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&scope=all')
      expect(tiles(wrapper)[0]).toEqual(['Posty', '128', 'Wykop 96, Reddit 32'])
      expect(wrapper.get('dl.figures').attributes('aria-busy')).toBe('true')
    })
  })

  describe('the field "Dzień"', () => {
    async function change(wrapper: VueWrapper, value: string, partial = false) {
      const field = dayField(wrapper)
      Object.defineProperty(field.element, 'validity', { configurable: true, get: () => ({ badInput: partial }) })
      ;(field.element as HTMLInputElement).value = value
      await field.trigger('input')
      await field.trigger('change')
      await flushPromises()
    }

    it('applies a whole day not after yesterday, and leaves the focus in the field', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      ;(dayField(wrapper).element as HTMLInputElement).focus()

      await change(wrapper, '2026-10-10')

      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-10')
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-10', 'investment')
      expect(document.activeElement).toBe(dayField(wrapper).element)
      expect(dayField(wrapper).attributes('aria-invalid')).toBeUndefined()
    })

    it.each([
      ['a day after yesterday', '2026-10-20', false, 'Wybierz dzień nie późniejszy niż wczoraj.'],
      ['a year past 9999', '10000-01-01', false, 'Wybierz dzień nie późniejszy niż wczoraj.'],
      ['a date typed only in part', '', true, 'Wpisz pełną datę.'],
    ])('says %s is no day of the overview under the field, applying nothing', async (_, value, partial, message) => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)

      await change(wrapper, value, partial)

      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12')
      expect(fetchOverview).toHaveBeenCalledTimes(1)
      const field = dayField(wrapper)
      expect(field.attributes('aria-invalid')).toBe('true')
      const error = wrapper.get(`#${field.attributes('aria-describedby')}`)
      expect(error.text()).toBe(message)
      expect(error.element.parentElement?.getAttribute('aria-live')).toBe('polite')
      expect(document.activeElement).toBe(field.element)
    })

    it('takes its error off once a day is applied', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      await change(wrapper, '2026-10-25')
      expect(dayField(wrapper).attributes('aria-invalid')).toBe('true')

      await button(wrapper, 'Poprzedni dzień').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-11')
      expect(dayField(wrapper).attributes('aria-invalid')).toBeUndefined()
      expect(wrapper.text()).not.toContain('Wybierz dzień')
    })
  })

  describe('the numbers of the day', () => {
    it('shows the posts with their sources, the targets with their stances and the share of each stance', async () => {
      const { wrapper } = await mountOverview()
      expect(tiles(wrapper)).toEqual([
        ['Posty', '128', 'Wykop 96, Reddit 32'],
        ['Cele ze stanowiskiem', '41', '164 stanowiska autorów'],
        ['Wzrostowe', '45%', '74 stanowiska'],
        ['Spadkowe', '23%', '38 stanowisk'],
        ['Pozostałe', '32%', '52 stanowiska'],
      ])
      expect(wrapper.findAll('dl.figures dt').map((term) => term.text())).toHaveLength(5)
    })

    it('rounds each share on its own and writes a share that would round to none as "<1%"', async () => {
      vi.mocked(fetchOverview).mockResolvedValue(overview({ stances: 1000, bullish: 1, bearish: 0, other: 999 }))
      const { wrapper } = await mountOverview()
      expect(tiles(wrapper).slice(2).map(([, value]) => value)).toEqual(['<1%', '0%', '100%'])
    })

    it('has a dash and "brak stanowisk" for a day without stances', async () => {
      vi.mocked(fetchOverview).mockResolvedValue(
        overview({ targets: 0, stances: 0, bullish: 0, bearish: 0, other: 0, top: [] }),
      )
      vi.mocked(fetchTargets).mockResolvedValue(page([], 0))
      const { wrapper } = await mountOverview()
      expect(tiles(wrapper).slice(2)).toEqual([
        ['Wzrostowe', '–', 'brak stanowisk'],
        ['Spadkowe', '–', 'brak stanowisk'],
        ['Pozostałe', '–', 'brak stanowisk'],
      ])
      expect(region(wrapper, 'Najczęściej omawiane').text()).toContain('Żaden oceniony post z tego dnia nie wskazuje celu.')
      expect(region(wrapper, 'Wszystkie cele dnia').text()).toContain('Brak celów z tego dnia')
    })

    it('announces the day and its count of posts in its status line', async () => {
      const { wrapper } = await mountOverview()
      expect(wrapper.get('[role="status"]').text()).toBe('12.10.2026: 128 postów')
    })
  })

  describe('the most discussed targets', () => {
    it('shows a card of each with its name leading to its card over the overview, the keys kept', async () => {
      const { wrapper } = await mountOverview('/?day=2026-10-12&scope=all')
      const section = region(wrapper, 'Najczęściej omawiane')
      expect(section.text()).toContain(
        'Trzy cele z największą liczbą postów; przy równej liczbie decyduje nazwa. Pod każdym najnowsze posty.',
      )
      expect(section.findAll('h3').map((name) => name.text())).toEqual(['ORLEN', 'CDR', 'NVDA'])
      expect(cardLink(wrapper, 'orlen').attributes('href')).toBe('/day/orlen?day=2026-10-12&scope=all')
    })

    it("leads a post to the list of the target's posts from that day, in the overview's scope", async () => {
      const { wrapper } = await mountOverview('/?day=2026-10-12&scope=all')
      const post = region(wrapper, 'Najczęściej omawiane').get('li a')
      expect(post.attributes('href')).toBe('/posts/post-orlen?target=orlen&from=2026-10-12&to=2026-10-12&scope=all')
    })
  })

  describe('the table of the day', () => {
    it('shows each target with its posts, the bar of its stances and its counts, its name a link to its card', async () => {
      const { wrapper } = await mountOverview()
      const section = region(wrapper, 'Wszystkie cele dnia')
      expect(section.findAll('thead th').map((cell) => cell.text())).toEqual([
        'Cel',
        'Posty',
        'Udział',
        'Wzrostowe',
        'Spadkowe',
        'Pozostałe',
      ])
      expect(section.findAll('tbody th a').map((link) => link.text())).toEqual(['ORLEN', 'CDR', 'NVDA', 'XTB'])
      expect(rowLink(wrapper, 'orlen').attributes('href')).toBe('/day/orlen?day=2026-10-12')
      expect(section.get('caption').text()).toBe('Cele dnia z liczbą postów i udziałem stanowisk, 12.10.2026')
    })

    it('moves to the next page in the address, reads only the table and focuses its heading', async () => {
      vi.mocked(fetchTargets).mockResolvedValue(page(Array.from({ length: 50 }, (_, at) => target(`cel${at}`)), 60))
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      vi.mocked(fetchTargets).mockResolvedValue(page([target('cel50')], 60, 1))

      await button(wrapper, 'Następne').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&page=1')
      expect(fetchTargets).toHaveBeenLastCalledWith({ day: '2026-10-12' }, 'investment', '', 'posts', 1, 50)
      expect(fetchOverview).toHaveBeenCalledTimes(1)
      expect(document.activeElement?.textContent).toBe('Wszystkie cele dnia')
      expect(window.scrollTo).not.toHaveBeenCalled()
    })
  })

  describe('the states', () => {
    it('shows the skeleton of the numbers and of both sections, busy, while they load', async () => {
      vi.mocked(fetchOverview).mockReturnValue(never())
      vi.mocked(fetchTargets).mockReturnValue(never())
      const { wrapper } = await mountOverview()
      expect(wrapper.findAll('dl.figures dt').map((term) => term.text())).toEqual([
        'Posty',
        'Cele ze stanowiskiem',
        'Wzrostowe',
        'Spadkowe',
        'Pozostałe',
      ])
      expect(wrapper.findAll('dl.figures .skeleton')).toHaveLength(5)
      expect(region(wrapper, 'Najczęściej omawiane').attributes('aria-busy')).toBe('true')
      expect(region(wrapper, 'Wszystkie cele dnia').attributes('aria-busy')).toBe('true')
      expect(wrapper.text()).toContain('Wczytywanie…')
      expect(wrapper.find('table').exists()).toBe(false)
      // No counts yet: the switch is off.
      expect(button(wrapper, 'Wszystkie').attributes('disabled')).toBeDefined()
    })

    it("shows the overview's error with a retry, while the table works, then the overview", async () => {
      vi.mocked(fetchOverview).mockRejectedValue(new Error('500'))
      const { wrapper } = await mountOverview('/?day=2026-10-12', document.body)
      expect(wrapper.get('[role="alert"]').text()).toContain('Nie udało się wczytać przeglądu dnia')
      expect(wrapper.find('dl.figures').exists()).toBe(false)
      expect(wrapper.findAll('tbody tr')).toHaveLength(4)

      vi.mocked(fetchOverview).mockResolvedValue(overview())
      await button(wrapper, 'Spróbuj ponownie').trigger('click')
      await flushPromises()
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-12', 'investment')
      expect(tiles(wrapper)[0][1]).toBe('128')
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it("shows the table's error in its region with a retry, while the rest works", async () => {
      vi.mocked(fetchTargets).mockRejectedValue(new Error('500'))
      const { wrapper } = await mountOverview('/?day=2026-10-12', document.body)
      const section = region(wrapper, 'Wszystkie cele dnia')
      expect(section.get('[role="alert"]').text()).toContain('Nie udało się wczytać celów dnia')
      expect(tiles(wrapper)[0][1]).toBe('128')
      expect(region(wrapper, 'Najczęściej omawiane').findAll('h3')).toHaveLength(3)

      vi.mocked(fetchTargets).mockResolvedValue(page(ROWS))
      await button(wrapper, 'Spróbuj ponownie').trigger('click')
      await flushPromises()
      expect(wrapper.findAll('tbody tr')).toHaveLength(4)
      expect(document.activeElement?.textContent).toBe('Wszystkie cele dnia')
    })

    it('says a day has no posts and leads to the latest earlier day with posts', async () => {
      vi.mocked(fetchOverview).mockResolvedValue(
        overview({
          day: YESTERDAY,
          scopeCounts: { investment: 0, all: 0 },
          sources: [],
          targets: 0,
          stances: 0,
          bullish: 0,
          bearish: 0,
          other: 0,
          top: [],
          earlierDay: '2026-10-12',
        }),
      )
      vi.mocked(fetchTargets).mockResolvedValue(page([], 0, 0, YESTERDAY))
      const { wrapper, router } = await mountOverview('/', document.body)
      expect(wrapper.get('h2').text()).toBe('Brak postów z tego dnia')
      expect(wrapper.find('dl.figures').exists()).toBe(false)
      expect(wrapper.find('table').exists()).toBe(false)

      vi.mocked(fetchOverview).mockResolvedValue(overview())
      vi.mocked(fetchTargets).mockResolvedValue(page(ROWS))
      await button(wrapper, 'Pokaż ostatni dzień z danymi').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12')
      expect(tiles(wrapper)[0][1]).toBe('128')
      expect(document.activeElement).toBe(heading(wrapper))
    })

    it('has no way to an earlier day when there is none', async () => {
      vi.mocked(fetchOverview).mockResolvedValue(
        overview({ scopeCounts: { investment: 0, all: 0 }, sources: [], top: [], earlierDay: null }),
      )
      const { wrapper } = await mountOverview()
      expect(wrapper.get('h2').text()).toBe('Brak postów z tego dnia')
      expect(wrapper.text()).not.toContain('Pokaż ostatni dzień z danymi')
    })

    it('says a day has no investment posts and leads to all of them', async () => {
      vi.mocked(fetchOverview).mockResolvedValue(
        overview({ scopeCounts: { investment: 0, all: 12 }, sources: [], targets: 0, stances: 0, top: [] }),
      )
      const { wrapper, router } = await mountOverview()
      expect(wrapper.get('h2').text()).toBe('Brak postów inwestycyjnych')

      await button(wrapper, 'Pokaż wszystkie').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/?day=2026-10-12&scope=all')
    })
  })

  describe("a target's card over the overview", () => {
    function panel(wrapper: VueWrapper) {
      return wrapper.find('.panel-stub')
    }

    it('counts the day of the table under it after midnight, until the tab becomes visible again', async () => {
      const { wrapper, router } = await mountOverview('/', document.body)
      // The tab lives through midnight: 21.10 in Warsaw, while the table still shows 19.10.
      vi.setSystemTime(new Date('2026-10-21T08:00:00Z'))
      await rowLink(wrapper, 'orlen').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/day/orlen')
      expect(overviewRange(router.currentRoute.value.query)).toEqual({ day: YESTERDAY })
      expect(fetchOverview).toHaveBeenCalledTimes(1)
      expect(fetchTargets).toHaveBeenCalledTimes(1)
    })

    it('shows the new yesterday, with the card over it, when the tab becomes visible after midnight, keeping the focus', async () => {
      const { wrapper, router } = await mountOverview('/day/orlen', document.body)
      button(wrapper, 'Poprzedni dzień').element.focus()
      vi.setSystemTime(new Date('2026-10-21T08:00:00Z'))
      document.dispatchEvent(new Event('visibilitychange'))
      await flushPromises()
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-20', 'investment')
      expect(fetchTargets).toHaveBeenLastCalledWith({ day: '2026-10-20' }, 'investment', '', 'posts', 0, 50)
      expect(overviewRange(router.currentRoute.value.query)).toEqual({ day: '2026-10-20' })
      expect(router.currentRoute.value.fullPath).toBe('/day/orlen')
      expect(document.activeElement).toBe(button(wrapper, 'Poprzedni dzień').element)
    })

    it('reads nothing again when the tab becomes visible on the same day', async () => {
      await mountOverview('/')
      document.dispatchEvent(new Event('visibilitychange'))
      await flushPromises()
      expect(fetchOverview).toHaveBeenCalledTimes(1)
      expect(fetchTargets).toHaveBeenCalledTimes(1)
    })

    it('draws the card over the overview on a direct entry, with the rows of the page and its place in the table', async () => {
      const { wrapper } = await mountOverview('/day/cdr?day=2026-10-12')
      expect(panel(wrapper).attributes('data-items')).toBe('orlen,cdr,nvda,xtb')
      expect(panel(wrapper).attributes('data-position')).toBe('2 z 41')
      expect(rowLink(wrapper, 'cdr').attributes('aria-current')).toBe('true')
      expect(rowLink(wrapper, 'orlen').attributes('aria-current')).toBeUndefined()
      expect(fetchOverview).toHaveBeenCalledTimes(1)
    })

    it('steps to the next row with the overview keys, replacing the address', async () => {
      const { wrapper, router } = await mountOverview('/day/cdr?day=2026-10-12&scope=all')
      wrapper.findComponent({ name: 'TargetPanel' }).vm.$emit('step', 'next')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/day/nvda?day=2026-10-12&scope=all')
    })

    it('neither reloads nor scrolls the overview when a card opens over it and closes', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      await rowLink(wrapper, 'orlen').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.fullPath).toBe('/day/orlen?day=2026-10-12')
      expect(panel(wrapper).exists()).toBe(true)

      await router.push('/?day=2026-10-12')
      await flushPromises()
      expect(panel(wrapper).exists()).toBe(false)
      expect(fetchOverview).toHaveBeenCalledTimes(1)
      expect(fetchTargets).toHaveBeenCalledTimes(1)
      expect(window.scrollTo).not.toHaveBeenCalled()
    })

    it('puts the focus back on the name of the card of the day it was opened from', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      await cardLink(wrapper, 'orlen').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.name).toBe('overview-target')

      await router.push('/?day=2026-10-12')
      await flushPromises()
      expect(document.activeElement).toBe(cardLink(wrapper, 'orlen').element)
    })

    it('puts the focus back on the name in the row it was opened from', async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      await rowLink(wrapper, 'orlen').trigger('click')
      await flushPromises()

      await router.push('/?day=2026-10-12')
      await flushPromises()
      expect(document.activeElement).toBe(rowLink(wrapper, 'orlen').element)
    })

    it("puts the focus on the row of the target a step came to, after the card of the day's link it was opened from", async () => {
      const { wrapper, router } = await mountOverview('/?day=2026-10-12', document.body)
      await cardLink(wrapper, 'orlen').trigger('click')
      await flushPromises()
      await router.replace('/day/xtb?day=2026-10-12')
      await flushPromises()

      await router.push('/?day=2026-10-12')
      await flushPromises()
      expect(document.activeElement).toBe(rowLink(wrapper, 'xtb').element)
    })

    it('puts the focus on the row after an entry from the address, and on the heading for a target off the page', async () => {
      const entry = await mountOverview('/day/cdr?day=2026-10-12', document.body)
      await entry.router.push('/?day=2026-10-12')
      await flushPromises()
      expect(document.activeElement).toBe(rowLink(entry.wrapper, 'cdr').element)
      entry.wrapper.unmount()

      const off = await mountOverview('/day/inny?day=2026-10-12', document.body)
      await off.router.push('/?day=2026-10-12')
      await flushPromises()
      expect(document.activeElement).toBe(heading(off.wrapper))
    })

    it("reads the overview and the table in the card's new scope under it, without taking the focus", async () => {
      const { wrapper, router } = await mountOverview('/day/cdr?day=2026-10-12', document.body)
      ;(wrapper.get('.panel-stub').element as HTMLElement).tabIndex = -1
      ;(wrapper.get('.panel-stub').element as HTMLElement).focus()

      // The card's own switch writes the scope into the address, as TargetPanel does.
      await router.replace('/day/cdr?day=2026-10-12&scope=all')
      await flushPromises()
      expect(fetchOverview).toHaveBeenLastCalledWith('2026-10-12', 'all')
      expect(fetchTargets).toHaveBeenLastCalledWith({ day: '2026-10-12' }, 'all', '', 'posts', 0, 50)
      expect(document.activeElement).toBe(wrapper.get('.panel-stub').element)
    })
  })
})
