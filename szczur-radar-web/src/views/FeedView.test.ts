import { type VueWrapper, enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, viewDepthKey } from 'vue-router'
import { fetchMe } from '../api/auth'
import { type PostItem, type PostPage, type PostScope, type ScopeCounts, fetchPosts } from '../api/posts'
import { resetSession } from '../auth/session'
import type { PanelPosition } from '../panelSteps'
import { createAppRouter } from '../router'
import FeedView from './FeedView.vue'

vi.mock('../api/auth', () => ({ fetchMe: vi.fn(), login: vi.fn(), logout: vi.fn() }))
// The value sets (TARGET_KINDS, DIRECTIONS) stay real: the filter reads the address against them.
vi.mock('../api/posts', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/posts')>()),
  fetchPosts: vi.fn(),
  fetchFailedPosts: vi.fn(),
}))
// The panel of a post over the list is not under test here (PostPanel.test.ts): it shows the ids of the rows it was
// given, the post's place in the list and the state of a step, asks for a step as its bar does (`step`), and, as the
// real one, says which post it showed when it goes.
vi.mock('./PostPanel.vue', async () => {
  const { defineComponent, h, onBeforeUnmount } = await import('vue')
  const { useRoute } = await import('vue-router')
  return {
    default: defineComponent({
      name: 'PostPanel',
      props: {
        items: { type: Array as () => PostItem[], default: () => [] },
        position: { type: Object as () => PanelPosition | null, default: null },
        stepping: { type: String, default: null },
        stepError: { type: String, default: null },
      },
      emits: ['closed', 'step'],
      setup(props, { emit }) {
        const id = String(useRoute().params.id)
        onBeforeUnmount(() => emit('closed', id))
        return () =>
          h('div', {
            class: 'panel-stub',
            'data-items': props.items.map((item) => item.id).join(','),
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

function post(id: string, overrides: Partial<PostItem> = {}): PostItem {
  return {
    id,
    source: 'wykop',
    channel: 'gielda',
    itemType: 'post',
    publishedAt: '2026-10-01T07:15:00Z',
    title: null,
    body: `Wpis ${id} o XTB`,
    author: 'uzytkownik1',
    webUrl: null,
    assessment: {
      output: {
        relevance: 'investment_related',
        modifiers: [],
        targets: [
          {
            id: 't1',
            kind: 'company',
            anchor: { document: 'item', field: 'body', quote: 'XTB' },
            stance: { direction: 'bullish', assertiveness: 'hedged', claim_ids: ['c1'] },
            reference: 'explicit',
          },
        ],
        claims: [
          {
            id: 'c1',
            kind: 'investment_thesis',
            attribution: 'author',
            target_ids: ['t1'],
            evidence: { document: 'item', field: 'body', quote: 'XTB' },
            statement: 'Teza testowa.',
          },
        ],
        flags: ['possible_sarcasm'],
      },
      resultSource: 'model',
      assessedAt: '2026-10-02T08:00:00Z',
    },
    ...overrides,
  }
}

/** A response of `total` posts with the given items, in the default scope with `total` in both scopes. */
function answer(items: PostItem[], total: number, page = 0): PostPage {
  return {
    items, page, size: 50, total, scope: 'investment', order: 'newest', scopeCounts: { investment: total, all: total },
  }
}

/** A response in `scope` whose two scopes count `counts`; `total` is the count of `scope`. */
function scoped(items: PostItem[], counts: ScopeCounts, scope: PostScope = 'investment', page = 0): PostPage {
  return { items, page, size: 50, total: counts[scope], scope, order: 'newest', scopeCounts: counts }
}

function never<T>(): Promise<T> {
  return new Promise(() => {})
}

/** A promise with its resolve and reject, for a load that ends when the test says so. */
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
async function mountFeed(path = '/posts', attachTo?: HTMLElement) {
  const router = createAppRouter(createMemoryHistory())
  await router.push(path)
  // The first navigation leaves the memory history's start `/` for another path: the router's own scroll to the top
  // (router/scroll.ts), not the view's.
  await flushPromises()
  vi.mocked(window.scrollTo).mockClear()
  // Under the shell's RouterView, as in the app: the view's own RouterView renders the post's panel, its child.
  const wrapper = mount(FeedView, { global: { plugins: [router], provide: { [viewDepthKey as symbol]: 2 } }, attachTo })
  await flushPromises()
  return { wrapper, router }
}

function button(wrapper: VueWrapper, text: string) {
  const found = wrapper.findAll('button').find((candidate) => candidate.text() === text)
  if (!found) throw new Error(`no button "${text}"`)
  return found
}

enableAutoUnmount(afterEach)

describe('FeedView', () => {
  beforeEach(() => {
    resetSession()
    vi.mocked(fetchMe).mockReset().mockResolvedValue({ id: '1', email: 'user@example.com', role: 'user' })
    vi.mocked(fetchPosts).mockReset()
    // jsdom does not implement scrolling.
    vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
  })

  afterEach(() => {
    vi.mocked(window.scrollTo).mockRestore()
  })

  it('shows each post as a row with its hour, type, text and short assessment, linked to the post', async () => {
    vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 1))
    const { wrapper } = await mountFeed()
    const row = wrapper.find('ol > li')
    expect(row.text()).toContain('Wpis 1 o XTB')
    expect(row.text()).toContain('wpis')
    expect(row.text()).toContain('XTB')
    expect(row.text()).toContain('wzrostowo (ostrożnie)')
    expect(row.text()).toContain('możliwy sarkazm')
    expect(row.find('time').attributes('datetime')).toBe('2026-10-01T07:15:00Z')
    expect(row.find('time').text()).toBe('09:15')
    expect(row.find('a').attributes('href')).toBe('/posts/1')
    expect(row.find('a').attributes('aria-current')).toBeUndefined()
  })

  describe('days', () => {
    beforeEach(() => {
      // 2026-10-20, 12:00 in Warsaw.
      vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-10-20T10:00:00Z') })
    })

    afterEach(() => {
      vi.useRealTimers()
    })

    it('puts the rows of each Warsaw day in a region named by its heading, in the order of the list', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(
        answer(
          [
            post('1', { publishedAt: '2026-10-20T07:00:00Z' }),
            post('2', { publishedAt: '2026-10-19T22:00:00Z' }),
            post('3', { publishedAt: '2026-10-19T21:59:00Z' }),
            post('4', { publishedAt: '2026-10-17T10:00:00Z' }),
          ],
          4,
        ),
      )
      const { wrapper } = await mountFeed()

      const days = wrapper.findAll('.posts section')
      expect(days.map((day) => day.find('h2').text())).toEqual([
        'Dziś, 20 października',
        'Wczoraj, 19 października',
        'Sobota, 17 października',
      ])
      for (const day of days) {
        expect(day.attributes('aria-labelledby')).toBe(day.find('h2').attributes('id'))
      }
      expect(days.map((day) => day.findAll('ol > li').map((row) => row.find('.title').text()))).toEqual([
        ['Wpis 1 o XTB', 'Wpis 2 o XTB'],
        ['Wpis 3 o XTB'],
        ['Wpis 4 o XTB'],
      ])
    })
  })

  it('shows an empty state, not an error, when there are no posts', async () => {
    vi.mocked(fetchPosts).mockResolvedValue(answer([], 0))
    const { wrapper } = await mountFeed()
    const empty = wrapper.find('.posts .state')
    expect(empty.find('h2').text()).toBe('Brak ocenionych postów')
    expect(empty.find('.state-text').text()).toBe('Pojawią się po najbliższej aktualizacji danych.')
    expect(empty.find('button').exists()).toBe(false)
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.find('nav[aria-label="Strony"]').exists()).toBe(false)
  })

  it('reads the page from the address and pages through the results', async () => {
    vi.mocked(fetchPosts).mockResolvedValue(answer([post('51')], 120, 1))
    const { wrapper, router } = await mountFeed('/posts?page=1')
    expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, {}, 'investment')
    expect(wrapper.find('.position').text()).toBe('Strona 2 z 3')

    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.page).toBe('2')
    expect(fetchPosts).toHaveBeenLastCalledWith(2, 50, {}, 'investment')

    await button(wrapper, 'Nowsze').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.page).toBe('1')
  })

  it('draws no pager on a single page', async () => {
    vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 1))
    const { wrapper } = await mountFeed()
    expect(wrapper.find('ol > li').exists()).toBe(true)
    expect(wrapper.find('nav[aria-label="Strony"]').exists()).toBe(false)
  })

  it('disables the newer page on the first one and the older page on the last one', async () => {
    vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
    const { wrapper, router } = await mountFeed()
    expect(button(wrapper, 'Nowsze').attributes('disabled')).toBeDefined()
    expect(button(wrapper, 'Starsze').attributes('disabled')).toBeUndefined()

    await router.push('/posts?page=2')
    await flushPromises()

    expect(wrapper.find('.position').text()).toBe('Strona 3 z 3')
    expect(button(wrapper, 'Nowsze').attributes('disabled')).toBeUndefined()
    expect(button(wrapper, 'Starsze').attributes('disabled')).toBeDefined()
  })

  it('shows an error when the posts cannot be loaded', async () => {
    vi.mocked(fetchPosts).mockRejectedValue(new TypeError('Failed to fetch'))
    const { wrapper } = await mountFeed()
    const alert = wrapper.find('.posts [role="alert"]')
    expect(alert.find('h2').text()).toBe('Nie udało się wczytać postów')
    expect(alert.find('.state-text').text()).toBe('Serwer nie odpowiedział.')
    expect(alert.find('button').text()).toBe('Spróbuj ponownie')
    expect(wrapper.find('nav[aria-label="Strony"]').exists()).toBe(false)
  })

  it('keeps the old list while the next page loads, with the button towards it busy', async () => {
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValue(never())
    const { wrapper } = await mountFeed('/posts', document.body)
    const list = wrapper.find('section[aria-labelledby="feed-title"] .posts')
    expect(list.attributes('aria-busy')).toBeUndefined()

    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()

    expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, {}, 'investment')
    expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')
    expect(wrapper.find('.loading-state').exists()).toBe(false)
    expect(list.attributes('aria-busy')).toBe('true')
    expect(wrapper.find('.position').text()).toBe('Strona 1 z 3')
    const busy = wrapper.find('nav[aria-label="Strony"] button[aria-busy="true"]')
    expect(busy.text()).toBe('Wczytywanie…')
    expect(wrapper.findAll('nav[aria-label="Strony"] button[aria-busy="true"]')).toHaveLength(1)
    expect(button(wrapper, 'Nowsze').attributes('aria-busy')).toBeUndefined()
    // Neither the top nor the heading before the page is there: the busy button would be hidden under the list.
    expect(window.scrollTo).not.toHaveBeenCalled()
    expect(document.activeElement).not.toBe(wrapper.find('h1').element)
    // The count belongs to the list that stays.
    expect(wrapper.find('[role="status"]').text()).toBe('Posty inwestycyjne: 120')
  })

  it('makes the newer page’s button busy on a way back through history', async () => {
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('51')], 120)).mockReturnValue(never())
    const { wrapper, router } = await mountFeed('/posts?page=1')

    await router.push('/posts')
    await flushPromises()

    expect(wrapper.find('ol > li').text()).toContain('Wpis 51 o XTB')
    expect(wrapper.find('nav[aria-label="Strony"] button[aria-busy="true"]').text()).toBe('Wczytywanie…')
    expect(button(wrapper, 'Starsze').attributes('aria-busy')).toBeUndefined()
  })

  it('fetches nothing when the way back returns to the page on screen while the next one loads', async () => {
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValue(never())
    const { wrapper, router } = await mountFeed('/posts', document.body)
    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()
    expect(fetchPosts).toHaveBeenCalledTimes(2)

    router.back()
    await flushPromises()

    expect(fetchPosts).toHaveBeenCalledTimes(2)
    expect(wrapper.find('nav[aria-label="Strony"] button[aria-busy="true"]').exists()).toBe(false)
    expect(wrapper.find('.posts').attributes('aria-busy')).toBeUndefined()
    expect(wrapper.find('.position').text()).toBe('Strona 1 z 3')
    expect(window.scrollTo).toHaveBeenCalledWith({ top: 0 })
    expect(document.activeElement).toBe(wrapper.find('h1').element)
  })

  it('shows a skeleton of rows on the first entry, with the list busy', async () => {
    vi.mocked(fetchPosts).mockReturnValue(never())
    const { wrapper } = await mountFeed()
    const skeleton = wrapper.find('.posts .loading-state')
    expect(skeleton.classes()).toContain('rows')
    expect(skeleton.text()).toBe('Wczytywanie…')
    expect(wrapper.find('.posts').attributes('aria-busy')).toBe('true')
  })

  it('shows a skeleton, not the old list, while a new filter loads', async () => {
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValue(never())
    const { wrapper, router } = await mountFeed()

    await router.push('/posts?q=xtb')
    await flushPromises()

    expect(wrapper.find('ol > li').exists()).toBe(false)
    expect(wrapper.find('.posts .loading-state').exists()).toBe(true)
    expect(wrapper.find('nav[aria-label="Strony"]').exists()).toBe(false)
    expect(wrapper.find('.posts').attributes('aria-busy')).toBe('true')
  })

  it('scrolls to the top once the new page is loaded, not at the click and not on the first entry', async () => {
    const next = deferred<PostPage>()
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValueOnce(next.promise)
    const { wrapper } = await mountFeed()
    expect(window.scrollTo).not.toHaveBeenCalled()

    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()
    expect(window.scrollTo).not.toHaveBeenCalled()

    next.resolve(answer([post('51')], 120))
    await flushPromises()
    expect(window.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 0 })
  })

  it('goes to the top and the heading when the next page fails, and shows the error', async () => {
    const next = deferred<PostPage>()
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValueOnce(next.promise)
    const { wrapper } = await mountFeed('/posts', document.body)

    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()
    next.reject(new TypeError('Failed to fetch'))
    await flushPromises()

    expect(wrapper.find('ol > li').exists()).toBe(false)
    expect(wrapper.find('.posts [role="alert"] h2').text()).toBe('Nie udało się wczytać postów')
    expect(window.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 0 })
    expect(document.activeElement).toBe(wrapper.find('h1').element)
  })

  it('shows a skeleton when the page changes with no list on screen, then goes to the top and the heading', async () => {
    const previous = deferred<PostPage>()
    vi.mocked(fetchPosts)
      .mockResolvedValueOnce(answer([post('1')], 120))
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockReturnValueOnce(previous.promise)
    const { wrapper, router } = await mountFeed('/posts', document.body)
    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
    vi.mocked(window.scrollTo).mockClear()
    ;(document.activeElement as HTMLElement | null)?.blur()

    // Back after the error of the next page.
    await router.push('/posts')
    await flushPromises()

    expect(wrapper.find('.state-error').exists()).toBe(false)
    expect(wrapper.find('.posts .loading-state').exists()).toBe(true)
    expect(wrapper.find('.posts').attributes('aria-busy')).toBe('true')
    expect(window.scrollTo).not.toHaveBeenCalled()

    previous.resolve(answer([post('1')], 120))
    await flushPromises()

    expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')
    expect(window.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 0 })
    expect(document.activeElement).toBe(wrapper.find('h1').element)
  })

  it('focuses the heading once the new page is loaded, not on the first entry', async () => {
    vi.mocked(fetchPosts)
      .mockResolvedValueOnce(answer([post('1')], 120))
      .mockResolvedValueOnce(answer([post('51')], 120))
    const { wrapper } = await mountFeed('/posts', document.body)
    const heading = wrapper.find('h1').element
    expect(document.activeElement).not.toBe(heading)

    await button(wrapper, 'Starsze').trigger('click')
    await flushPromises()

    expect(wrapper.find('ol > li').text()).toContain('Wpis 51 o XTB')
    expect(document.activeElement).toBe(heading)
  })

  it('says where the posts end for a page past the last one and goes there', async () => {
    const last = deferred<PostPage>()
    vi.mocked(fetchPosts).mockResolvedValueOnce(answer([], 120)).mockReturnValueOnce(last.promise)
    const { wrapper, router } = await mountFeed('/posts?page=9', document.body)
    const empty = wrapper.find('.posts .state')
    expect(empty.find('h2').text()).toBe('Nie ma strony 10')
    expect(empty.find('.state-text').text()).toBe('Posty kończą się na stronie 3.')
    expect(wrapper.find('nav[aria-label="Strony"]').exists()).toBe(false)

    await button(wrapper, 'Przejdź do strony 3').trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.query.page).toBe('2')
    expect(fetchPosts).toHaveBeenLastCalledWith(2, 50, {}, 'investment')
    // No list to keep: the skeleton, and the top only once the page is there.
    expect(wrapper.find('.posts .loading-state').exists()).toBe(true)
    expect(window.scrollTo).not.toHaveBeenCalled()

    last.resolve(answer([post('101')], 120))
    await flushPromises()

    expect(wrapper.find('ol > li').text()).toContain('Wpis 101 o XTB')
    expect(window.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 0 })
    expect(document.activeElement).toBe(wrapper.find('h1').element)
  })

  it('ignores the answer of an earlier load that arrives after the latest one', async () => {
    const answers = new Map<number, (value: PostPage) => void>()
    vi.mocked(fetchPosts)
      .mockResolvedValueOnce(answer([post('1')], 120))
      .mockImplementation((page) => new Promise((resolve) => answers.set(page, resolve)))
    const { wrapper, router } = await mountFeed()

    await router.push('/posts?page=1')
    await flushPromises()
    await router.push('/posts?page=2')
    await flushPromises()
    answers.get(2)!(answer([post('101')], 120))
    await flushPromises()
    answers.get(1)!(answer([post('51')], 120))
    await flushPromises()

    expect(wrapper.findAll('ol > li')).toHaveLength(1)
    expect(wrapper.find('ol > li').text()).toContain('Wpis 101 o XTB')
    expect(wrapper.find('.position').text()).toBe('Strona 3 z 3')
    expect(wrapper.find('.posts').attributes('aria-busy')).toBeUndefined()
  })

  it('offers a retry after an error, keeps the error busy until the answer and shows the posts when it succeeds', async () => {
    const retried = deferred<PostPage>()
    vi.mocked(fetchPosts).mockRejectedValueOnce(new TypeError('Failed to fetch')).mockReturnValueOnce(retried.promise)
    const { wrapper } = await mountFeed('/posts', document.body)
    expect(wrapper.find('[role="alert"] h2').text()).toBe('Nie udało się wczytać postów')

    await button(wrapper, 'Spróbuj ponownie').trigger('click')
    await flushPromises()

    expect(fetchPosts).toHaveBeenCalledTimes(2)
    expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
    // The error stays, no longer an alert, with its button busy; no skeleton in its place.
    const error = wrapper.find('.posts .state-error')
    expect(error.find('h2').text()).toBe('Nie udało się wczytać postów')
    expect(error.attributes('role')).toBeUndefined()
    expect(error.find('button').attributes('aria-busy')).toBe('true')
    expect(error.find('button').text()).toBe('Wczytywanie…')
    expect(wrapper.find('.loading-state').exists()).toBe(false)
    expect(wrapper.find('.posts').attributes('aria-busy')).toBe('true')

    retried.resolve(answer([post('1')], 1))
    await flushPromises()

    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.find('.state-error').exists()).toBe(false)
    expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')
    expect(document.activeElement).toBe(wrapper.find('h1').element)
    expect(window.scrollTo).not.toHaveBeenCalled()
  })

  it('announces another failed retry again and gives the focus back to "Spróbuj ponownie"', async () => {
    const retried = deferred<PostPage>()
    vi.mocked(fetchPosts).mockRejectedValueOnce(new TypeError('Failed to fetch')).mockReturnValueOnce(retried.promise)
    const { wrapper } = await mountFeed('/posts', document.body)
    const first = wrapper.find('[role="alert"]').element

    await button(wrapper, 'Spróbuj ponownie').trigger('click')
    await flushPromises()
    retried.reject(new TypeError('Failed to fetch'))
    await flushPromises()

    const alert = wrapper.find('.posts [role="alert"]')
    expect(alert.find('h2').text()).toBe('Nie udało się wczytać postów')
    // A new element: a region whose role only comes back is not announced again.
    expect(alert.element).not.toBe(first)
    expect(document.activeElement).toBe(alert.find('button').element)
    expect(wrapper.find('.posts').attributes('aria-busy')).toBeUndefined()
  })

  describe('a post open over the list', () => {
    function rowLink(wrapper: VueWrapper, id: string) {
      const found = wrapper.findAll('ol > li a').find((link) => link.attributes('href')?.startsWith(`/posts/${id}`))
      if (!found) throw new Error(`no row of post ${id}`)
      return found
    }

    it('links each row to its post with the query of the list, so the list stays as it is', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { wrapper } = await mountFeed('/posts?q=xtb&page=1')
      expect(rowLink(wrapper, '1').attributes('href')).toBe('/posts/1?q=xtb&page=1')
    })

    it('gives the panel the rows of the page on screen and marks the row of its post', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1'), post('2')], 2))
      const { wrapper } = await mountFeed('/posts/2')
      expect(wrapper.find('.panel-stub').attributes('data-items')).toBe('1,2')
      expect(rowLink(wrapper, '2').attributes('aria-current')).toBe('true')
      expect(rowLink(wrapper, '1').attributes('aria-current')).toBeUndefined()
    })

    it('gives the panel no rows while the list loads or after its error', async () => {
      vi.mocked(fetchPosts).mockReturnValueOnce(never())
      const loading = await mountFeed('/posts/1')
      expect(loading.wrapper.find('.panel-stub').attributes('data-items')).toBe('')
      loading.wrapper.unmount()

      vi.mocked(fetchPosts).mockRejectedValueOnce(new TypeError('Failed to fetch'))
      const failed = await mountFeed('/posts/1')
      expect(failed.wrapper.find('.panel-stub').attributes('data-items')).toBe('')
    })

    it('neither reloads nor scrolls the list when a post opens over it and closes', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('51')], 120))
      const { wrapper, router } = await mountFeed('/posts?page=1&direction=bullish')

      await router.push('/posts/51?page=1&direction=bullish')
      await flushPromises()
      expect(wrapper.find('.panel-stub').exists()).toBe(true)
      await router.push('/posts?page=1&direction=bullish')
      await flushPromises()

      expect(wrapper.find('.panel-stub').exists()).toBe(false)
      expect(fetchPosts).toHaveBeenCalledTimes(1)
      expect(window.scrollTo).not.toHaveBeenCalled()
    })

    it.each([
      ['comes', (next: ReturnType<typeof deferred<PostPage>>) => next.resolve(answer([post('51')], 120))],
      ['fails', (next: ReturnType<typeof deferred<PostPage>>) => next.reject(new TypeError('Failed to fetch'))],
    ])('leaves the scroll and the focus to a post opened while the next page loads, when the page %s', async (_, end) => {
      const next = deferred<PostPage>()
      vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockReturnValueOnce(next.promise)
      const { wrapper, router } = await mountFeed('/posts', document.body)
      await button(wrapper, 'Starsze').trigger('click')
      await flushPromises()

      // A row of the page still on screen, clicked while "Starsze" loads: the address keeps the page being loaded.
      await router.push('/posts/1?page=1')
      await flushPromises()
      end(next)
      await flushPromises()

      expect(fetchPosts).toHaveBeenCalledTimes(2)
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).not.toBe(wrapper.find('h1').element)
    })

    it('closes the filter’s open panel when a post opens over the list, by "back" or "forward" too', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { wrapper, router } = await mountFeed('/posts', document.body)
      const toggle = wrapper.get('button[aria-expanded]')
      await toggle.trigger('click')
      expect(toggle.attributes('aria-expanded')).toBe('true')

      await router.push('/posts/1')
      await flushPromises()

      expect(toggle.attributes('aria-expanded')).toBe('false')
      // The panel of the post takes the focus, not the button under it.
      expect(document.activeElement).not.toBe(toggle.element)
    })

    it('puts the focus back on the row of the post whose panel closed', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1'), post('2')], 2))
      const { wrapper, router } = await mountFeed('/posts/2', document.body)

      await router.push('/posts')
      await flushPromises()

      expect(document.activeElement).toBe(rowLink(wrapper, '2').element)
      expect(rowLink(wrapper, '2').attributes('aria-current')).toBeUndefined()
    })

    describe('steps to the previous and the next post', () => {
      function panel(wrapper: VueWrapper) {
        return wrapper.find('.panel-stub')
      }

      function askStep(wrapper: VueWrapper, direction: 'previous' | 'next') {
        wrapper.findComponent({ name: 'PostPanel' }).vm.$emit('step', direction)
      }

      it('gives the panel the post’s place in the whole list, and none for a post off the page on screen', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('51'), post('52')], 120, 1))
        const { wrapper, router } = await mountFeed('/posts/52?page=1')
        expect(panel(wrapper).attributes('data-position')).toBe('52 z 120, true, true')

        await router.push('/posts/99?page=1')
        await flushPromises()

        expect(panel(wrapper).attributes('data-position')).toBe('')
      })

      it('has no previous post at the start of the list and no next one at its end', async () => {
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce(answer([post('1'), post('2')], 102))
          .mockResolvedValueOnce(answer([post('101'), post('102')], 102, 2))
        const first = await mountFeed('/posts/1')
        expect(panel(first.wrapper).attributes('data-position')).toBe('1 z 102, false, true')
        first.wrapper.unmount()

        const last = await mountFeed('/posts/102?page=2')
        expect(panel(last.wrapper).attributes('data-position')).toBe('102 z 102, true, false')
      })

      it('moves to the neighbouring row of the page on screen at once, with the same query, without a request', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1'), post('2'), post('3')], 120))
        const { wrapper, router } = await mountFeed('/posts/2?direction=bullish')
        const replace = vi.spyOn(router, 'replace')

        askStep(wrapper, 'next')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/3?direction=bullish')

        askStep(wrapper, 'previous')
        await flushPromises()
        askStep(wrapper, 'previous')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/1?direction=bullish')
        expect(replace).toHaveBeenCalledTimes(3)
        expect(fetchPosts).toHaveBeenCalledTimes(1)
        expect(panel(wrapper).attributes('data-position')).toBe('1 z 120, false, true')
      })

      it('crosses the page’s edge: loads the next page under the panel, then opens its first post', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1'), post('2')], 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2?direction=bullish', document.body)

        askStep(wrapper, 'next')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/2?direction=bullish&page=1')
        expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, { direction: 'bullish' }, 'investment')
        expect(panel(wrapper).attributes('data-stepping')).toBe('next')
        // The list stays under the panel while the page loads.
        expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')

        next.resolve(answer([post('51'), post('52')], 120, 1))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/51?direction=bullish&page=1')
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
        expect(panel(wrapper).attributes('data-items')).toBe('51,52')
        expect(panel(wrapper).attributes('data-position')).toBe('51 z 120, true, true')
        expect(wrapper.find('.position').text()).toBe('Strona 2 z 3')
        // A post is open over it: the list neither scrolls nor takes the focus.
        expect(window.scrollTo).not.toHaveBeenCalled()
        expect(document.activeElement).not.toBe(wrapper.find('h1').element)
      })

      it('crosses back to the previous page’s last post, without the page in the address', async () => {
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce(answer([post('51'), post('52')], 120, 1))
          .mockResolvedValueOnce(answer([post('1'), post('2')], 120))
        const { wrapper, router } = await mountFeed('/posts/51?page=1')

        askStep(wrapper, 'previous')
        await flushPromises()

        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
        expect(router.currentRoute.value.fullPath).toBe('/posts/2')
      })

      it('steps from the post it started at when new posts pushed that post onto the next page', async () => {
        // A post came between the two reads (the nightly run): post 2 is now the first of page 2, not the last of page 1.
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce(answer([post('1'), post('2')], 120))
          .mockResolvedValueOnce(answer([post('2'), post('51')], 121, 1))
        const { wrapper, router } = await mountFeed('/posts/2')

        askStep(wrapper, 'next')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/51?page=1')
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
      })

      it('ends the step on the post shown when the new page has no post after the one it started at', async () => {
        // Many posts came between the two reads: post 2 is now the last of page 2, its next post a page further.
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce(answer([post('1'), post('2')], 120))
          .mockResolvedValueOnce(answer([post('0'), post('2')], 170, 1))
        const { wrapper, router } = await mountFeed('/posts/2')

        askStep(wrapper, 'next')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/2?page=1')
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
        expect(panel(wrapper).attributes('data-position')).toBe('52 z 170, true, true')
      })

      it('ignores a second step while a step crosses the page’s edge', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1'), post('2')], 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2')
        askStep(wrapper, 'next')
        await flushPromises()

        // Each on its own: a second step of either direction leaves the address where the first one put it.
        askStep(wrapper, 'previous')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/2?page=1')
        askStep(wrapper, 'next')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/2?page=1')
        expect(fetchPosts).toHaveBeenCalledTimes(2)
        next.resolve(answer([post('51'), post('52')], 120, 1))
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/51?page=1')
      })

      it('drops the step when the panel closes while its page loads: no post opens after it', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1'), post('2')], 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2')
        askStep(wrapper, 'next')
        await flushPromises()

        // "Zamknij post": the list with the address's query.
        await router.replace('/posts?page=1')
        await flushPromises()
        next.resolve(answer([post('51'), post('52')], 120, 1))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts?page=1')
        expect(panel(wrapper).exists()).toBe(false)
        expect(wrapper.find('ol > li').text()).toContain('Wpis 51 o XTB')
        expect(fetchPosts).toHaveBeenCalledTimes(2)
      })

      it.each([
        ['filter', '/posts/2?page=1&direction=bullish'],
        ['scope', '/posts/2?page=1&scope=all'],
      ])('drops the step when the %s changes while its page loads, at the same post and page', async (_, edited) => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce(answer([post('1'), post('2')], 120))
          .mockReturnValueOnce(next.promise)
          .mockResolvedValueOnce(answer([post('2'), post('51')], 80, 1))
        const { wrapper, router } = await mountFeed('/posts/2')
        askStep(wrapper, 'next')
        await flushPromises()

        // The address edited by hand: the same post and page, another filter or scope.
        await router.replace(edited)
        await flushPromises()
        next.resolve(answer([post('51'), post('52')], 120, 1))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe(edited)
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
      })

      it('keeps the list and its page after a step’s page fails, sends one request and puts the address back', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1'), post('2')], 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2?direction=bullish', document.body)
        askStep(wrapper, 'next')
        await flushPromises()

        next.reject(new TypeError('Failed to fetch'))
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts/2?direction=bullish')
        expect(fetchPosts).toHaveBeenCalledTimes(2)
        expect(wrapper.find('.posts [role="alert"]').exists()).toBe(false)
        expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')
        expect(wrapper.find('.position').text()).toBe('Strona 1 z 3')
        expect(wrapper.find('.posts').attributes('aria-busy')).toBeUndefined()
        expect(panel(wrapper).attributes('data-stepping')).toBe('')
        expect(panel(wrapper).attributes('data-step-error')).toBe('next')
        expect(panel(wrapper).attributes('data-position')).toBe('2 z 120, true, true')
        expect(window.scrollTo).not.toHaveBeenCalled()
        expect(document.activeElement).not.toBe(wrapper.find('h1').element)

        // The error goes with its address; the step can be asked for again.
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('51'), post('52')], 120, 1))
        askStep(wrapper, 'next')
        await flushPromises()
        expect(panel(wrapper).attributes('data-step-error')).toBe('')
        expect(router.currentRoute.value.fullPath).toBe('/posts/51?direction=bullish&page=1')
      })
    })

    it('puts the focus on the heading when the closed post is not on the page', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { wrapper, router } = await mountFeed('/posts/99', document.body)

      await router.push('/posts')
      await flushPromises()

      expect(document.activeElement).toBe(wrapper.find('h1').element)
    })
  })

  describe('filter', () => {
    function field(wrapper: VueWrapper, selector: string): HTMLInputElement | HTMLSelectElement {
      return wrapper.find(`form[role="search"] ${selector}`).element as HTMLInputElement | HTMLSelectElement
    }

    /** The panel's field "Spółka lub temat" (the search field over the panel is a search field too). */
    const TARGET_FIELD = '[role="group"] input[type="search"]'
    const SEARCH_FIELD = 'input[aria-label="Szukaj w postach"]'

    /** Opens the filter's panel under "Filtry". */
    async function openFilters(wrapper: VueWrapper): Promise<void> {
      await wrapper.find('form button[aria-expanded]').trigger('click')
    }

    it('reads the filter from the address and fills the form', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
      const { wrapper } = await mountFeed('/posts?q=cdr&direction=bullish&order=oldest')
      expect(fetchPosts).toHaveBeenLastCalledWith(
        0,
        50,
        { q: 'cdr', direction: 'bullish', order: 'oldest' },
        'investment',
      )
      expect(field(wrapper, TARGET_FIELD).value).toBe('cdr')
      expect(field(wrapper, SEARCH_FIELD).value).toBe('')
      // Kind, stance and the order of the list.
      expect(wrapper.findAll('form select').map((select) => (select.element as HTMLSelectElement).value)).toEqual([
        '',
        'bullish',
        'oldest',
      ])
    })

    it('applies a filter from the first page, without scrolling or moving the focus', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('101')], 120))
      const { wrapper, router } = await mountFeed('/posts?page=2', document.body)
      const heading = wrapper.find('h1').element

      await openFilters(wrapper)
      const text = wrapper.find(`form ${TARGET_FIELD}`)
      await text.setValue('xtb')
      await wrapper.findAll('form select')[0]!.setValue('company')
      ;(text.element as HTMLInputElement).focus()
      await button(wrapper, 'Filtruj').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ q: 'xtb', kind: 'company' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'xtb', kind: 'company' }, 'investment')
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).not.toBe(heading)
    })

    it('submits an unchanged filter from a later page without scrolling or moving the focus', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('101')], 120))
      const { wrapper, router } = await mountFeed('/posts?q=xtb&page=2', document.body)
      const heading = wrapper.find('h1').element
      const text = wrapper.find(`form ${SEARCH_FIELD}`).element as HTMLInputElement
      text.focus()

      await button(wrapper, 'Szukaj').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ q: 'xtb' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'xtb' }, 'investment')
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).not.toBe(heading)

      // The pager still goes to the top afterwards.
      await button(wrapper, 'Starsze').trigger('click')
      await flushPromises()
      expect(window.scrollTo).toHaveBeenCalledWith({ top: 0 })
      expect(document.activeElement).toBe(heading)
    })

    it('applies the words of the search field with the applied filter and scope, from the first page, the focus staying on the field', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('101')], 120))
      const { wrapper, router } = await mountFeed('/posts?q=orlen&scope=all&page=2', document.body)
      const search = wrapper.find(`form ${SEARCH_FIELD}`)
      await search.setValue('zabka')
      ;(search.element as HTMLInputElement).focus()
      ;(search.element as HTMLInputElement).form!.requestSubmit()
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ search: 'zabka', q: 'orlen', scope: 'all' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { search: 'zabka', q: 'orlen' }, 'all')
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).toBe(search.element)
      expect(wrapper.find('ul[aria-label="Włączone filtry"]').findAll('button').map((chip) => chip.text())).toEqual([
        'Szukaj: zabka',
        'Spółka lub temat: orlen',
        'Wyczyść filtry',
      ])
      // The search is no key of the panel.
      expect(wrapper.find('form button[aria-expanded]').text()).toBe('Filtry: 1')
    })

    it('takes the search off by its marker, emptying the field, and tells its empty result from an empty feed', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(answer([], 0)).mockResolvedValue(answer([post('1')], 120))
      const { wrapper, router } = await mountFeed('/posts?search=zzz', document.body)
      expect(wrapper.find('.posts .state h2').text()).toBe('Brak postów dla tych filtrów')
      expect(field(wrapper, SEARCH_FIELD).value).toBe('zzz')

      const chip = wrapper
        .find('ul[aria-label="Włączone filtry"]')
        .findAll('button')
        .find((candidate) => candidate.attributes('aria-label') === 'Usuń filtr: Szukaj: zzz')!
      await chip.trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/posts')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(field(wrapper, SEARCH_FIELD).value).toBe('')
      // It was the only marker: the focus goes to "Filtry".
      expect(document.activeElement).toBe(wrapper.find('form button[aria-expanded]').element)
    })

    it('keeps the filter when paging', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { wrapper, router } = await mountFeed('/posts?q=xtb&kind=company')

      await button(wrapper, 'Starsze').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ q: 'xtb', kind: 'company', page: '1' })
      expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, { q: 'xtb', kind: 'company' }, 'investment')
    })

    it('says how many posts there are, or how many match the filter, in a status region', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120)).mockResolvedValueOnce(answer([post('1')], 3))
      const { wrapper, router } = await mountFeed()
      const status = wrapper.find('[role="status"]')
      expect(status.text()).toBe('Posty inwestycyjne: 120')

      await router.push('/posts?q=xtb')
      await flushPromises()

      // The same element: a region added together with its text is not announced reliably.
      expect(wrapper.find('[role="status"]').element).toBe(status.element)
      expect(status.text()).toBe('Pasujące do filtra: 3')
    })

    it('keeps the status region empty while loading and after an error', async () => {
      vi.mocked(fetchPosts).mockReturnValue(never())
      const { wrapper } = await mountFeed('/posts?q=xtb')
      expect(wrapper.find('[role="status"]').exists()).toBe(true)
      expect(wrapper.find('[role="status"]').text()).toBe('')

      vi.mocked(fetchPosts).mockRejectedValue(new TypeError('Failed to fetch'))
      const failed = await mountFeed('/posts?q=xtb')
      expect(failed.wrapper.find('[role="status"]').text()).toBe('')
      const alert = failed.wrapper.find('[role="alert"]')
      expect(alert.find('h2').text()).toBe('Nie udało się wczytać postów')
      expect(alert.find('.state-text').text()).toBe('Serwer nie odpowiedział. Twoje filtry zostały.')
    })

    it('tells an empty filter result from an empty feed and clears the filter', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(answer([], 0)).mockResolvedValueOnce(answer([post('1')], 120))
      const { wrapper, router } = await mountFeed('/posts?q=zzz&kind=asset', document.body)
      expect(wrapper.find('[role="status"]').text()).toBe('Żaden post nie pasuje do filtra.')
      const empty = wrapper.find('.posts .state')
      expect(empty.find('h2').text()).toBe('Brak postów dla tych filtrów')
      expect(empty.find('.state-text').text()).toBe('Zmień filtr albo wyczyść go, żeby zobaczyć wszystkie posty.')
      expect(wrapper.text()).not.toContain('Brak ocenionych postów')
      const clear = wrapper.findAll('.posts button')
      expect(clear.map((candidate) => candidate.text())).toEqual(['Wyczyść filtry'])

      await clear[0]!.trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/posts')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(wrapper.find('[role="status"]').text()).toBe('Posty inwestycyjne: 120')
      expect(field(wrapper, TARGET_FIELD).value).toBe('')
      // The button is gone with the empty result: the focus goes to the start of the list.
      expect(document.activeElement).toBe(wrapper.find('h1').element)
    })

    it('clears the filter from the form', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
      const { wrapper, router } = await mountFeed('/posts?q=xtb&page=1')

      await wrapper.findAll('form button').find((candidate) => candidate.text() === 'Wyczyść filtry')!.trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/posts')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(wrapper.find('form button[aria-expanded]').text()).toBe('Filtry')
      expect(wrapper.find('ul[aria-label="Włączone filtry"]').exists()).toBe(false)
    })

    describe('markers of the applied filter', () => {
      function chips(wrapper: VueWrapper) {
        return wrapper.find('ul[aria-label="Włączone filtry"]')
      }

      function chip(wrapper: VueWrapper, name: string) {
        const found = chips(wrapper).findAll('button').find((candidate) => candidate.attributes('aria-label') === name)
        if (!found) throw new Error(`no marker "${name}"`)
        return found
      }

      function filtersButton(wrapper: VueWrapper) {
        return wrapper.find('form button[aria-expanded]')
      }

      it('stand between the form and the result line, with the count in the button "Filtry"', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
        const { wrapper } = await mountFeed('/posts?q=orlen&direction=bullish')
        const list = chips(wrapper)
        expect(list.findAll('button').map((candidate) => candidate.text())).toEqual([
          'Spółka lub temat: orlen',
          'Stanowisko: wzrostowo',
          'Wyczyść filtry',
        ])
        expect(wrapper.find('form[role="search"]').element.nextElementSibling).toBe(list.element)
        expect(list.element.nextElementSibling).toBe(wrapper.find('[role="status"]').element)
        expect(filtersButton(wrapper).text()).toBe('Filtry: 2')
      })

      it('show a target\'s key from its card as "Cel: …", not counted in "Filtry", kept by the rows, pages and the panel', async () => {
        vi.mocked(fetchPosts).mockImplementation(async (page, _size, _filter, scope) =>
          scoped([post('1')], { investment: 120, all: 120 }, scope, page),
        )
        const { wrapper, router } = await mountFeed(
          '/posts?target=pkn%20orlen&from=2026-10-12&to=2026-10-12&scope=all',
          document.body,
        )
        const days = { from: '2026-10-12', to: '2026-10-12' }
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { target: 'pkn orlen', ...days }, 'all')
        expect(chips(wrapper).findAll('button').map((candidate) => candidate.text())).toEqual([
          'Cel: pkn orlen',
          '12.10.2026',
          'Wyczyść filtry',
        ])
        // Only the range is a key of the panel; the target has no field there.
        expect(filtersButton(wrapper).text()).toBe('Filtry: 1')
        expect(wrapper.find('form [role="group"] input[type="search"]').element).toHaveProperty('value', '')
        expect(wrapper.find('[role="status"]').text()).toBe('Pasujące do filtra: 120')
        expect(wrapper.find('ol > li a').attributes('href')).toBe(
          '/posts/1?target=pkn+orlen&from=2026-10-12&to=2026-10-12&scope=all',
        )

        await button(wrapper, 'Starsze').trigger('click')
        await flushPromises()
        expect(router.currentRoute.value.query).toEqual({ target: 'pkn orlen', ...days, scope: 'all', page: '1' })
        expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, { target: 'pkn orlen', ...days }, 'all')

        // "Filtruj" with the panel open keeps the target, which has no field in it.
        await filtersButton(wrapper).trigger('click')
        await wrapper.findAll('form select')[1]!.setValue('bullish')
        await button(wrapper, 'Filtruj').trigger('click')
        await flushPromises()
        expect(router.currentRoute.value.query).toEqual({ target: 'pkn orlen', direction: 'bullish', ...days, scope: 'all' })

        await chip(wrapper, 'Usuń filtr: Cel: pkn orlen').trigger('click')
        await flushPromises()
        expect(router.currentRoute.value.query).toEqual({ direction: 'bullish', ...days, scope: 'all' })
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { direction: 'bullish', ...days }, 'all')
        expect(document.activeElement).toBe(chip(wrapper, 'Usuń filtr: Stanowisko: wzrostowo').element)
      })

      it('"Wyczyść filtry" takes a target\'s key off with the rest and keeps the scope', async () => {
        vi.mocked(fetchPosts).mockImplementation(async (page, _size, _filter, scope) =>
          scoped([post('1')], { investment: 3, all: 3 }, scope, page),
        )
        const { wrapper, router } = await mountFeed('/posts?target=orlen&q=orl&scope=all', document.body)
        expect(chips(wrapper).findAll('button').map((candidate) => candidate.text())).toEqual([
          'Cel: orlen',
          'Spółka lub temat: orl',
          'Wyczyść filtry',
        ])

        await chips(wrapper).findAll('button').at(-1)!.trigger('click')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts?scope=all')
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
        expect(chips(wrapper).exists()).toBe(false)
      })

      it('are not there without a filter', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
        const { wrapper } = await mountFeed('/posts')
        expect(chips(wrapper).exists()).toBe(false)
        expect(filtersButton(wrapper).text()).toBe('Filtry')
      })

      it('take one key off the address, from the first page, and put the focus on the next marker', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
        const { wrapper, router } = await mountFeed('/posts?q=orlen&kind=company&direction=bullish&page=1', document.body)

        await chip(wrapper, 'Usuń filtr: Rodzaj: spółka').trigger('click')
        await flushPromises()

        expect(router.currentRoute.value.query).toEqual({ q: 'orlen', direction: 'bullish' })
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'orlen', direction: 'bullish' }, 'investment')
        expect(chips(wrapper).findAll('button').map((candidate) => candidate.text())).toEqual([
          'Spółka lub temat: orlen',
          'Stanowisko: wzrostowo',
          'Wyczyść filtry',
        ])
        expect(document.activeElement).toBe(chip(wrapper, 'Usuń filtr: Stanowisko: wzrostowo').element)
        expect(window.scrollTo).not.toHaveBeenCalled()
      })

      it('put the focus on the button "Filtry" after the last marker is taken off', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
        const { wrapper, router } = await mountFeed('/posts?q=orlen&direction=bullish', document.body)

        await chip(wrapper, 'Usuń filtr: Stanowisko: wzrostowo').trigger('click')
        await flushPromises()

        expect(router.currentRoute.value.query).toEqual({ q: 'orlen' })
        expect(document.activeElement).toBe(filtersButton(wrapper).element)

        await chip(wrapper, 'Usuń filtr: Spółka lub temat: orlen').trigger('click')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts')
        expect(chips(wrapper).exists()).toBe(false)
        expect(document.activeElement).toBe(filtersButton(wrapper).element)
      })

      it('stand over an empty filter result, whose region is named by its heading', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([], 0))
        const { wrapper } = await mountFeed('/posts?q=zzz')
        expect(chips(wrapper).exists()).toBe(true)
        const region = wrapper.find('.posts section')
        expect(wrapper.find(`#${region.attributes('aria-labelledby')}`).text()).toBe('Brak postów dla tych filtrów')
      })

      it.each([
        ['the markers', (wrapper: VueWrapper) => chips(wrapper).findAll('button').at(-1)!],
        ['the empty result', (wrapper: VueWrapper) => wrapper.find('.posts button')],
      ])('"Wyczyść filtry" of %s clears the same filter', async (_where, clear) => {
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([], 0)).mockResolvedValueOnce(answer([post('1')], 120))
        const { wrapper, router } = await mountFeed('/posts?q=zzz&kind=asset&page=1')
        expect(clear(wrapper).text()).toBe('Wyczyść filtry')

        await clear(wrapper).trigger('click')
        await flushPromises()

        expect(router.currentRoute.value.fullPath).toBe('/posts')
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
        expect(wrapper.find('[role="status"]').text()).toBe('Posty inwestycyjne: 120')
        expect(chips(wrapper).exists()).toBe(false)
      })

      it('"Wyczyść filtry" of the markers puts the focus on the button "Filtry"', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
        const { wrapper } = await mountFeed('/posts?q=xtb', document.body)

        await chips(wrapper).findAll('button').at(-1)!.trigger('click')
        await flushPromises()

        expect(document.activeElement).toBe(filtersButton(wrapper).element)
      })
    })

    it('drops an unknown value from the address instead of sending it', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { wrapper } = await mountFeed('/posts?kind=xyz')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(wrapper.find('[role="status"]').text()).toBe('Posty inwestycyjne: 120')
    })

    it('ignores the answer of an earlier filter that arrives after the latest one', async () => {
      const answers = new Map<string, (value: PostPage) => void>()
      vi.mocked(fetchPosts)
        .mockResolvedValueOnce(answer([post('1')], 120))
        .mockImplementation((_page, _size, filter) => new Promise((resolve) => answers.set(filter?.q ?? '', resolve)))
      const { wrapper, router } = await mountFeed()

      await router.push('/posts?q=cdr')
      await flushPromises()
      await router.push('/posts?q=xtb')
      await flushPromises()
      answers.get('xtb')!(answer([post('x')], 1))
      await flushPromises()
      answers.get('cdr')!(answer([post('c1'), post('c2')], 2))
      await flushPromises()

      expect(wrapper.findAll('ol > li')).toHaveLength(1)
      expect(wrapper.find('ol > li').text()).toContain('Wpis x o XTB')
      expect(wrapper.find('[role="status"]').text()).toBe('Pasujące do filtra: 1')
      expect(wrapper.find('.posts').attributes('aria-busy')).toBeUndefined()
    })

    describe('range of days of publication', () => {
      it('loads the list again with the new day when from changes in the address', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
        const { router } = await mountFeed('/posts?q=orlen&from=2026-10-11&to=2026-10-12')
        expect(fetchPosts).toHaveBeenLastCalledWith(
          0,
          50,
          { q: 'orlen', from: '2026-10-11', to: '2026-10-12' },
          'investment',
        )

        await router.push('/posts?q=orlen&from=2026-10-12&to=2026-10-12')
        await flushPromises()

        expect(fetchPosts).toHaveBeenCalledTimes(2)
        expect(fetchPosts).toHaveBeenLastCalledWith(
          0,
          50,
          { q: 'orlen', from: '2026-10-12', to: '2026-10-12' },
          'investment',
        )
      })

      it('keeps the range when paging and when the scope changes', async () => {
        vi.mocked(fetchPosts).mockImplementation(async (page, _size, _filter, scope) =>
          scoped([post('1')], { investment: 120, all: 120 }, scope, page),
        )
        const { wrapper, router } = await mountFeed('/posts?from=2026-10-11&to=2026-10-12')
        const range = { from: '2026-10-11', to: '2026-10-12' }

        await button(wrapper, 'Starsze').trigger('click')
        await flushPromises()
        expect(router.currentRoute.value.query).toEqual({ ...range, page: '1' })
        expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, range, 'investment')

        await wrapper
          .find('[role="group"][aria-label="Zakres postów"]')
          .findAll('button')
          .find((candidate) => candidate.text().startsWith('Wszystkie'))!
          .trigger('click')
        await flushPromises()
        expect(router.currentRoute.value.query).toEqual({ ...range, scope: 'all' })
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, range, 'all')
        expect(wrapper.find('ol > li a').attributes('href')).toBe('/posts/1?from=2026-10-11&to=2026-10-12&scope=all')
      })

      it('drops a reversed range from the address instead of sending it', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 3))
        await mountFeed('/posts?q=orlen&from=2026-10-12&to=2026-10-11')
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'orlen' }, 'investment')
      })
    })

    describe('order of the list (S-54)', () => {
      it('loads the list again from the first page when the order changes in the address, as a new filter', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
        const { wrapper, router } = await mountFeed('/posts?q=orlen')

        await router.push('/posts?q=orlen&order=oldest')
        await flushPromises()
        expect(fetchPosts).toHaveBeenCalledTimes(2)
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'orlen', order: 'oldest' }, 'investment')

        // From a later page to the first one in the default order: a new list (a skeleton), not a page change.
        await router.push('/posts?q=orlen&order=oldest&page=2')
        await flushPromises()
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockReturnValueOnce(next.promise)
        vi.mocked(window.scrollTo).mockClear()
        await router.push('/posts?q=orlen')
        await flushPromises()
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'orlen' }, 'investment')
        expect(wrapper.find('.posts').attributes('aria-busy')).toBe('true')
        expect(wrapper.find('ol > li').exists()).toBe(false)
        next.resolve(answer([post('1')], 120))
        await flushPromises()
        expect(window.scrollTo).not.toHaveBeenCalled()
      })

      it('drops an unknown order from the address instead of sending it', async () => {
        vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
        await mountFeed('/posts?order=zzz')
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      })

      it('is no filter for the result line and the empty states', async () => {
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1')], 120))
        const listed = await mountFeed('/posts?order=oldest')
        expect(listed.wrapper.find('[role="status"]').text()).toBe('Posty inwestycyjne: 120')
        listed.wrapper.unmount()

        vi.mocked(fetchPosts).mockResolvedValueOnce(scoped([], { investment: 0, all: 0 }))
        const empty = await mountFeed('/posts?order=oldest')
        expect(empty.wrapper.find('.posts .state h2').text()).toBe('Brak ocenionych postów')
      })

      it('steps across the page’s edge in the same order, counting the place from the oldest post', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts)
          .mockResolvedValueOnce({ ...answer([post('1'), post('2')], 120), order: 'oldest' })
          .mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2?order=oldest', document.body)
        const panel = wrapper.find('.panel-stub')
        expect(panel.attributes('data-position')).toBe('2 z 120, true, true')

        wrapper.findComponent({ name: 'PostPanel' }).vm.$emit('step', 'next')
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/2?order=oldest&page=1')
        expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, { order: 'oldest' }, 'investment')

        next.resolve({ ...answer([post('51'), post('52')], 120, 1), order: 'oldest' })
        await flushPromises()
        expect(router.currentRoute.value.fullPath).toBe('/posts/51?order=oldest&page=1')
        expect(wrapper.find('.panel-stub').attributes('data-position')).toBe('51 z 120, true, true')
        expect(fetchPosts).toHaveBeenCalledTimes(2)
      })

      it('gives the panel no place while the list in another order loads', async () => {
        const next = deferred<PostPage>()
        vi.mocked(fetchPosts).mockResolvedValueOnce(answer([post('1'), post('2')], 120)).mockReturnValueOnce(next.promise)
        const { wrapper, router } = await mountFeed('/posts/2')
        expect(wrapper.find('.panel-stub').attributes('data-position')).toBe('2 z 120, true, true')

        await router.push('/posts/2?order=oldest')
        await flushPromises()
        expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { order: 'oldest' }, 'investment')
        expect(wrapper.find('.panel-stub').attributes('data-position')).toBe('')
      })
    })

    it('does not reload when the address changes outside the page and the filter', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(answer([post('1')], 120))
      const { router } = await mountFeed('/posts?q=xtb')
      await router.push('/posts?q=xtb&utm_source=link')
      await flushPromises()
      expect(fetchPosts).toHaveBeenCalledTimes(1)
    })
  })

  describe('scope', () => {
    const COUNTS: ScopeCounts = { investment: 128, all: 165 }

    function scopeGroup(wrapper: VueWrapper) {
      return wrapper.find('[role="group"][aria-label="Zakres postów"]')
    }

    function option(wrapper: VueWrapper, start: string) {
      const found = scopeGroup(wrapper).findAll('button').find((candidate) => candidate.text().startsWith(start))
      if (!found) throw new Error(`no option "${start}"`)
      return found
    }

    it('stands by the heading and sends the scope of the address', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(scoped([post('1')], COUNTS, 'all'))
      const { wrapper } = await mountFeed('/posts?scope=all')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
      expect(wrapper.find('.page-head').find('[role="group"]').attributes('aria-label')).toBe('Zakres postów')
      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne 128')
      expect(option(wrapper, 'Inwestycyjne').attributes('aria-pressed')).toBe('false')
      expect(option(wrapper, 'Wszystkie').text()).toBe('Wszystkie 165')
      expect(option(wrapper, 'Wszystkie').attributes('aria-pressed')).toBe('true')
    })

    it('takes an unknown scope in the address as the investment posts', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(scoped([post('1')], COUNTS))
      const { wrapper } = await mountFeed('/posts?scope=xyz')
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(option(wrapper, 'Inwestycyjne').attributes('aria-pressed')).toBe('true')
    })

    it('changes the scope in the address from the first page, keeps the filter and gives the focus to the heading', async () => {
      vi.mocked(fetchPosts)
        .mockResolvedValueOnce(scoped([post('51')], COUNTS, 'investment', 1))
        .mockResolvedValueOnce(scoped([post('1')], COUNTS, 'all'))
      const { wrapper, router } = await mountFeed('/posts?q=xtb&page=1', document.body)

      await option(wrapper, 'Wszystkie').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ q: 'xtb', scope: 'all' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'xtb' }, 'all')
      expect(option(wrapper, 'Wszystkie').attributes('aria-pressed')).toBe('true')
      expect(document.activeElement).toBe(wrapper.find('h1').element)
      expect(window.scrollTo).not.toHaveBeenCalled()

      await option(wrapper, 'Inwestycyjne').trigger('click')
      await flushPromises()

      // The default scope has no key in the address.
      expect(router.currentRoute.value.query).toEqual({ q: 'xtb' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'xtb' }, 'investment')
    })

    it('loads the list again when only the scope of the address changes, by "back" and "forward" too', async () => {
      vi.mocked(fetchPosts).mockImplementation(async (_page, _size, _filter, scope) => scoped([post('1')], COUNTS, scope))
      const { wrapper, router } = await mountFeed('/posts', document.body)

      await router.push('/posts?scope=all')
      await flushPromises()
      expect(fetchPosts).toHaveBeenCalledTimes(2)
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
      expect(document.activeElement).toBe(wrapper.find('h1').element)

      router.back()
      await flushPromises()
      expect(fetchPosts).toHaveBeenCalledTimes(3)
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'investment')
      expect(option(wrapper, 'Inwestycyjne').attributes('aria-pressed')).toBe('true')

      router.forward()
      await flushPromises()
      expect(fetchPosts).toHaveBeenCalledTimes(4)
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
    })

    it('keeps its counts while another scope loads, and has none while a new filter loads', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(scoped([post('1')], COUNTS)).mockReturnValue(never())
      const { wrapper, router } = await mountFeed()

      await option(wrapper, 'Wszystkie').trigger('click')
      await flushPromises()

      expect(wrapper.find('.posts .loading-state').exists()).toBe(true)
      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne 128')
      expect(option(wrapper, 'Wszystkie').text()).toBe('Wszystkie 165')
      expect(option(wrapper, 'Wszystkie').attributes('aria-pressed')).toBe('true')
      expect(option(wrapper, 'Inwestycyjne').attributes('disabled')).toBeUndefined()

      await router.push('/posts?q=xtb&scope=all')
      await flushPromises()

      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne')
      expect(option(wrapper, 'Wszystkie').text()).toBe('Wszystkie')
      expect(option(wrapper, 'Inwestycyjne').attributes('disabled')).toBeDefined()
      expect(option(wrapper, 'Wszystkie').attributes('disabled')).toBeDefined()
    })

    it('keeps its counts while the list in another order loads, which counts the same posts', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(scoped([post('1')], COUNTS)).mockReturnValue(never())
      const { wrapper, router } = await mountFeed('/posts?q=xtb')

      await router.push('/posts?q=xtb&order=oldest')
      await flushPromises()

      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, { q: 'xtb', order: 'oldest' }, 'investment')
      expect(wrapper.find('.posts .loading-state').exists()).toBe(true)
      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne 128')
      expect(option(wrapper, 'Wszystkie').text()).toBe('Wszystkie 165')
      expect(option(wrapper, 'Wszystkie').attributes('disabled')).toBeUndefined()
    })

    it('keeps its counts while another page loads', async () => {
      vi.mocked(fetchPosts).mockResolvedValueOnce(scoped([post('1')], COUNTS)).mockReturnValue(never())
      const { wrapper } = await mountFeed()

      await button(wrapper, 'Starsze').trigger('click')
      await flushPromises()

      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne 128')
    })

    it('is disabled without counts on the first entry and after an error with no list', async () => {
      vi.mocked(fetchPosts).mockReturnValue(never())
      const { wrapper } = await mountFeed()
      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne')
      expect(option(wrapper, 'Inwestycyjne').attributes('disabled')).toBeDefined()
      expect(option(wrapper, 'Wszystkie').attributes('disabled')).toBeDefined()
      wrapper.unmount()

      vi.mocked(fetchPosts).mockRejectedValue(new TypeError('Failed to fetch'))
      const failed = await mountFeed()
      expect(option(failed.wrapper, 'Wszystkie').text()).toBe('Wszystkie')
      expect(option(failed.wrapper, 'Wszystkie').attributes('disabled')).toBeDefined()
    })

    it('stays in the address when paging, filtering, taking a marker off or clearing the filter, and in the row links', async () => {
      vi.mocked(fetchPosts).mockImplementation(async (page, _size, _filter, scope) =>
        scoped([post('1')], { investment: 120, all: 120 }, scope, page),
      )
      const { wrapper, router } = await mountFeed('/posts?q=orlen&direction=bullish&scope=all', document.body)
      expect(wrapper.find('ol > li a').attributes('href')).toBe('/posts/1?q=orlen&direction=bullish&scope=all')

      await button(wrapper, 'Starsze').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query).toEqual({ q: 'orlen', direction: 'bullish', scope: 'all', page: '1' })
      expect(fetchPosts).toHaveBeenLastCalledWith(1, 50, { q: 'orlen', direction: 'bullish' }, 'all')

      await wrapper.find('form button[aria-expanded]').trigger('click')
      await wrapper.find('form [role="group"] input[type="search"]').setValue('kghm')
      await button(wrapper, 'Filtruj').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query).toEqual({ q: 'kghm', direction: 'bullish', scope: 'all' })

      const chip = wrapper
        .find('ul[aria-label="Włączone filtry"]')
        .findAll('button')
        .find((candidate) => candidate.attributes('aria-label') === 'Usuń filtr: Stanowisko: wzrostowo')!
      await chip.trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query).toEqual({ q: 'kghm', scope: 'all' })

      await wrapper.find('ul[aria-label="Włączone filtry"]').findAll('button').at(-1)!.trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query).toEqual({ scope: 'all' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
      // The scope is no filter: no marker, no count in "Filtry".
      expect(wrapper.find('ul[aria-label="Włączone filtry"]').exists()).toBe(false)
      expect(wrapper.find('form button[aria-expanded]').text()).toBe('Filtry')
    })

    it('keeps the scope when the form clears the filter', async () => {
      vi.mocked(fetchPosts).mockImplementation(async (page, _size, _filter, scope) =>
        scoped([post('1')], { investment: 3, all: 3 }, scope, page),
      )
      const { wrapper, router } = await mountFeed('/posts?q=xtb&scope=all', document.body)

      await wrapper.findAll('form button').find((candidate) => candidate.text() === 'Wyczyść filtry')!.trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.fullPath).toBe('/posts?scope=all')
    })

    it('offers all the posts when no post is an investment one, and gives the focus to the heading once they are there', async () => {
      vi.mocked(fetchPosts)
        .mockResolvedValueOnce(scoped([], { investment: 0, all: 12 }))
        .mockResolvedValueOnce(scoped([post('1')], { investment: 0, all: 12 }, 'all'))
      const { wrapper, router } = await mountFeed('/posts', document.body)
      const empty = wrapper.find('.posts .state')
      expect(empty.find('h2').text()).toBe('Brak postów inwestycyjnych')
      expect(empty.find('.state-text').text()).toBe('Pozostałe posty są w zakresie „Wszystkie”.')
      expect(wrapper.text()).not.toContain('Brak ocenionych postów')
      expect(wrapper.find('[role="status"]').text()).toBe('')
      expect(option(wrapper, 'Inwestycyjne').text()).toBe('Inwestycyjne 0')

      await button(wrapper, 'Pokaż wszystkie').trigger('click')
      await flushPromises()

      expect(router.currentRoute.value.query).toEqual({ scope: 'all' })
      expect(fetchPosts).toHaveBeenLastCalledWith(0, 50, {}, 'all')
      expect(wrapper.find('ol > li').text()).toContain('Wpis 1 o XTB')
      expect(document.activeElement).toBe(wrapper.find('h1').element)
    })

    it('gives the focus to the heading, not the page, when all the posts fail to load after "Pokaż wszystkie"', async () => {
      vi.mocked(fetchPosts)
        .mockResolvedValueOnce(scoped([], { investment: 0, all: 12 }))
        .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      const { wrapper } = await mountFeed('/posts', document.body)

      await button(wrapper, 'Pokaż wszystkie').trigger('click')
      await flushPromises()

      expect(wrapper.find('.posts [role="alert"] h2').text()).toBe('Nie udało się wczytać postów')
      expect(window.scrollTo).not.toHaveBeenCalled()
      expect(document.activeElement).toBe(wrapper.find('h1').element)
    })

    it('says that there are no posts yet when neither scope has one', async () => {
      vi.mocked(fetchPosts).mockResolvedValue(scoped([], { investment: 0, all: 0 }))
      const { wrapper } = await mountFeed()
      expect(wrapper.find('.posts .state h2').text()).toBe('Brak ocenionych postów')
      expect(wrapper.text()).not.toContain('Pokaż wszystkie')
    })

    it('says how many posts the scope has, or how many match the filter, for a screen reader', async () => {
      vi.mocked(fetchPosts)
        .mockResolvedValueOnce(scoped([post('1')], COUNTS))
        .mockResolvedValueOnce(scoped([post('1')], COUNTS, 'all'))
        .mockResolvedValueOnce(scoped([post('1')], { investment: 3, all: 3 }, 'all'))
      const { wrapper, router } = await mountFeed()
      const status = wrapper.find('[role="status"]')
      expect(status.text()).toBe('Posty inwestycyjne: 128')
      expect(status.classes()).toContain('visually-hidden')

      await router.push('/posts?scope=all')
      await flushPromises()
      expect(status.text()).toBe('Wszystkie posty: 165')

      await router.push('/posts?q=xtb&scope=all')
      await flushPromises()
      expect(status.text()).toBe('Pasujące do filtra: 3')
    })
  })
})
