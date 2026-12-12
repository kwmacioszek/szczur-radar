<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { FEED_PAGE_SIZE, type PostFilter, type PostPage, type PostScope, type ScopeCounts, fetchPosts } from '../api/posts'
import AppButton from '../components/AppButton.vue'
import EmptyState from '../components/EmptyState.vue'
import ErrorState from '../components/ErrorState.vue'
import FeedFilter from '../components/FeedFilter.vue'
import FilterChips from '../components/FilterChips.vue'
import LoadingState from '../components/LoadingState.vue'
import PageHeader from '../components/PageHeader.vue'
import PagerNav from '../components/PagerNav.vue'
import type { PostPosition, StepDirection } from '../components/PostPanelBar.vue'
import PostRow from '../components/PostRow.vue'
import ScopeSwitch from '../components/ScopeSwitch.vue'
import {
  type FilterKey,
  activeFilterKeys,
  filterFromQuery,
  filterToQuery,
  isFilterActive,
  pageFromQuery,
  sameFilter,
  scopeFromQuery,
  scopeToQuery,
  withoutFilterKey,
} from '../feedFilter'
import { groupByDay } from '../postDays'

const route = useRoute()
const router = useRouter()
const header = useTemplateRef<InstanceType<typeof PageHeader>>('header')
const errorState = useTemplateRef<InstanceType<typeof ErrorState>>('error-state')
const feedFilter = useTemplateRef<InstanceType<typeof FeedFilter>>('feed-filter')
const chips = useTemplateRef<InstanceType<typeof FilterChips>>('chips')

/**
 * The page on screen: the requested page number, filter and scope with their answer. The result line, the
 * list and the pager are all read from it, never from the address, so they always belong to the same
 * answer.
 */
const shown = ref<{ page: number; filter: PostFilter; scope: PostScope; result: PostPage } | null>(null)

/**
 * How a load replaces what is on screen:
 * - `fresh`: the first entry, a filter or scope change, or a page change with no list on screen: a skeleton;
 * - `page`: a page change at the same filter with the list on screen: the list stays, the pager's button towards the
 *   target page is busy;
 * - `retry`: "Spróbuj ponownie": the error stays, its button busy, until the answer.
 */
type LoadKind = 'fresh' | 'page' | 'retry'

/** The load in progress (its page from 0 and its kind); null when none is. */
const loading = ref<{ page: number; kind: LoadKind } | null>(null)
/** The last load that ended failed; its error stays on screen during a retry. */
const failed = ref(false)
/** The number of the latest load; the answer or error of any earlier one is dropped. */
let latestLoad = 0

/** The page in the address (`?page=`, from 0), so a refresh keeps it. */
const page = computed(() => pageFromQuery(route.query))
/**
 * The filter in the address (`?search=&q=&kind=&direction=&from=&to=`); unknown values, more words of the search than
 * the API takes and a reversed range are dropped.
 */
const filter = computed(() => filterFromQuery(route.query))
/** The scope in the address (`?scope=all`); no key is the default, the investment posts. */
const scope = computed(() => scopeFromQuery(route.query))
const pages = computed(() => (shown.value ? Math.max(1, Math.ceil(shown.value.result.total / FEED_PAGE_SIZE)) : 1))
/** The answer on screen has no post for its filter. */
const noMatch = computed(
  () => shown.value !== null && shown.value.result.total === 0 && isFilterActive(shown.value.filter),
)
/**
 * The investment scope is empty while the other one has posts, without a filter: the way to them is "Pokaż wszystkie".
 * With a filter the filter's own empty result stands instead (its condition is a target, which no post left out of the
 * scope has).
 */
const noInvestment = computed(
  () =>
    shown.value !== null &&
    !isFilterActive(shown.value.filter) &&
    shown.value.scope === 'investment' &&
    shown.value.result.scopeCounts.investment === 0 &&
    shown.value.result.scopeCounts.all > 0,
)
/**
 * The counts of the scope switch: those of the answer on screen while it belongs to the filter in the address. They do
 * not depend on the scope or the page, so they stay while another scope or page loads; the first entry, a new filter
 * loading and an error with no answer for the filter have none, and the switch is disabled.
 */
const scopeCounts = computed<ScopeCounts | null>(() =>
  shown.value !== null && sameFilter(shown.value.filter, filter.value) ? shown.value.result.scopeCounts : null,
)
/** The rows with their pager are on screen, so a page change at the same filter can leave them there. */
const listOnScreen = computed(() => !failed.value && shown.value !== null && shown.value.result.items.length > 0)

/** The page on screen in the frames of its days. */
const days = computed(() => (shown.value ? groupByDay(shown.value.result.items, Date.now()) : []))

/** The rows of the page on screen, for the panel of a post over the list (its child route); none while none are shown. */
const panelItems = computed(() => (listOnScreen.value && shown.value ? shown.value.result.items : []))

/** The id of the post open in the panel over the list, if any: its row is the selected one. */
const openPostId = computed(() => (route.name === 'post' && typeof route.params.id === 'string' ? route.params.id : null))

/**
 * A post is open over the list: a page that ends loading under it (a row clicked while "Starsze" loads) neither scrolls
 * nor takes the focus, which the panel holds over the inert list.
 */
function panelOpen(): boolean {
  return openPostId.value !== null
}

/**
 * The open post's place in the whole list with its filter, from the page on screen; null when it is not on that page
 * (a link to a post off it), with no list on screen, and while a new filter loads (its rows would not be the list's).
 */
const position = computed<PostPosition | null>(() => {
  if (!listOnScreen.value || !shown.value || loading.value?.kind === 'fresh' || openPostId.value === null) return null
  const { page: shownPage, result } = shown.value
  const index = result.items.findIndex((item) => item.id === openPostId.value)
  if (index < 0) return null
  return {
    number: shownPage * FEED_PAGE_SIZE + index + 1,
    total: result.total,
    hasPrevious: index > 0 || shownPage > 0,
    hasNext: index < result.items.length - 1 || shownPage < pages.value - 1,
  }
})

/**
 * A step of the panel across the edge of the page on screen: the address already has the post with the neighbouring
 * page (`page`), which loads as any page change does (the list stays); once it is on screen the address moves to its
 * first post (`next`) or its last one (`previous`). Any other navigation meanwhile drops it.
 */
let crossing: { direction: StepDirection; id: string; page: number; filter: PostFilter; scope: PostScope } | null = null
/** The step whose page is loading: both steps are off, the pressed one busy. */
const stepping = ref<StepDirection | null>(null)
/** A step whose page failed, with the address it put back; it goes as soon as the address changes. */
const stepFailure = ref<{ direction: StepDirection; path: string } | null>(null)
const stepError = computed(() =>
  stepFailure.value !== null && stepFailure.value.path === route.fullPath ? stepFailure.value.direction : null,
)

/** The address still is the one the crossing step went to: its post, its page, its filter and its scope. */
function crossingCurrent(step: NonNullable<typeof crossing>): boolean {
  return (
    openPostId.value === step.id &&
    page.value === step.page &&
    sameFilter(filter.value, step.filter) &&
    scope.value === step.scope
  )
}

/** The list's query (its filter, and any other key) with the given page of the list. */
function queryWithPage(target: number) {
  return { ...route.query, page: target > 0 ? String(target) : undefined }
}

/**
 * The previous or the next post of the list. On the page on screen the address moves to it at once, from that page (not
 * from the address: a page may be loading under the panel); past the page's edge the neighbouring page loads first.
 * Ignored while a step is under way or at an end of the list. `replace`: "back" and "Zamknij post" still close the panel.
 */
function step(direction: StepDirection): void {
  const at = position.value
  if (stepping.value !== null || !at || !shown.value) return
  if (direction === 'previous' ? !at.hasPrevious : !at.hasNext) return
  stepFailure.value = null
  const { page: shownPage, result } = shown.value
  const index = result.items.findIndex((item) => item.id === openPostId.value)
  const neighbour = result.items[direction === 'next' ? index + 1 : index - 1]
  if (neighbour) {
    void router.replace({ name: 'post', params: { id: neighbour.id }, query: queryWithPage(shownPage) })
    return
  }
  const target = direction === 'next' ? shownPage + 1 : shownPage - 1
  crossing = { direction, id: openPostId.value!, page: target, filter: filter.value, scope: scope.value }
  stepping.value = direction
  void router.replace({ name: 'post', params: { id: crossing.id }, query: queryWithPage(target) })
}

/**
 * The crossing step's page is on screen: the address moves to the post next to the one the step started from. Posts may
 * have come or gone since the page on screen was read (the nightly run adds a day of the newest), so that post may be on
 * the new page too; when it is not, the step goes to the page's first post (`next`) or its last one (`previous`). When
 * there is none to go to the panel stays on its post. `stepping` ends only after the address has moved, so the panel
 * tells a step that stayed (`stepping` back to null with the same post) from one that moved. False when there was none.
 */
function completeCrossing(): boolean {
  const step = crossing
  if (step === null || !crossingCurrent(step) || shown.value?.page !== step.page) return false
  crossing = null
  const items = shown.value.result.items
  const from = items.findIndex((item) => item.id === step.id)
  const target =
    from >= 0
      ? items[step.direction === 'next' ? from + 1 : from - 1]
      : step.direction === 'next'
        ? items[0]
        : items.at(-1)
  if (!target) {
    stepping.value = null
    return true
  }
  void router.replace({ name: 'post', params: { id: target.id }, query: route.query }).finally(() => {
    stepping.value = null
  })
  return true
}

/** Set while a failed step puts the page on screen back into the address: there is nothing to load. */
let restoringStep = false

/**
 * The crossing step's page failed: the list and the post stay, the address goes back to the page on screen, and the
 * panel says so. False when there was no such step.
 */
async function failCrossing(): Promise<boolean> {
  const step = crossing
  if (step === null || !crossingCurrent(step) || !shown.value) return false
  crossing = null
  loading.value = null
  const back = router.resolve({ name: 'post', params: { id: step.id }, query: queryWithPage(shown.value.page) })
  stepFailure.value = { direction: step.direction, path: back.fullPath }
  restoringStep = true
  try {
    await router.replace(back)
  } finally {
    restoringStep = false
    // With the address back, so the panel sees the step's end together with its error.
    stepping.value = null
  }
  return true
}

// Another navigation during a crossing step (closing, "back", another post) drops it; a step's error goes with its address.
watch(
  () => route.fullPath,
  (path) => {
    if (crossing !== null && !crossingCurrent(crossing)) {
      crossing = null
      stepping.value = null
    }
    if (stepFailure.value !== null && stepFailure.value.path !== path) stepFailure.value = null
  },
)

// A post opened over the list (also by "back" or "forward") closes the filter's panel: it would stay over the scrim,
// and one Escape would close both.
watch(openPostId, (id) => {
  if (id !== null) feedFilter.value?.dismiss()
})

/** The rows on screen by their post's id, for the focus to come back to one when its panel closes. */
const rows = new Map<string, InstanceType<typeof PostRow>>()

function setRow(id: string, row: unknown): void {
  if (row) rows.set(id, row as InstanceType<typeof PostRow>)
  else rows.delete(id)
}

/** The error stays during its own retry; any other load replaces it. */
const showError = computed(() => failed.value && (loading.value === null || loading.value.kind === 'retry'))
/** The skeleton: a load whose answer replaces what is on screen. */
const showSkeleton = computed(() => loading.value !== null && loading.value.kind === 'fresh')

/** The pager's button towards the page being loaded, while the list stays. */
const pagerBusy = computed<'previous' | 'next' | null>(() => {
  if (loading.value?.kind !== 'page' || !shown.value) return null
  return loading.value.page > shown.value.page ? 'next' : 'previous'
})

/**
 * The count of the list for a screen reader, announced by its status region (on screen the switch's counts say it);
 * empty while a new list loads and after an error.
 */
const resultText = computed(() => {
  if (failed.value || !shown.value || (loading.value !== null && loading.value.kind !== 'page')) return ''
  const { total } = shown.value.result
  if (!isFilterActive(shown.value.filter)) {
    if (total === 0) return ''
    return shown.value.scope === 'investment' ? `Posty inwestycyjne: ${total}` : `Wszystkie posty: ${total}`
  }
  return total > 0 ? `Pasujące do filtra: ${total}` : 'Żaden post nie pasuje do filtra.'
})

/** What stayed after the error: the filter in the form, when there is one. */
const errorText = computed(() =>
  isFilterActive(filter.value) ? 'Serwer nie odpowiedział. Twoje filtry zostały.' : 'Serwer nie odpowiedział.',
)

/**
 * After the load, where the view goes:
 * - `top`: a page change: once the page (or its error) is on screen, to the top and the focus to the heading; never at
 *   the click, which would hide the busy button under the list;
 * - `heading`: the focus to the heading after a successful load: a scope change, or the empty result's "Wyczyść
 *   filtry" or "Pokaż wszystkie" is gone;
 * - `retry`: the heading after a success, "Spróbuj ponownie" again after another failure (the busy button lost it);
 * - `none`: the first entry and a filter change: the focus stays in the form or the markers and the result line
 *   announces the count.
 */
type After = 'top' | 'heading' | 'retry' | 'none'

async function load(target: number, conditions: PostFilter, within: PostScope, kind: LoadKind, after: After): Promise<void> {
  const id = ++latestLoad
  loading.value = { page: target, kind }
  // A retry keeps its error until the answer; any other load replaces it.
  if (kind !== 'retry') failed.value = false
  try {
    const result = await fetchPosts(target, FEED_PAGE_SIZE, conditions, within)
    if (id !== latestLoad) return
    shown.value = { page: target, filter: conditions, scope: within, result }
    failed.value = false
    loading.value = null
    // The panel's new rows first, so the post the step comes to is one of them and opens without a request.
    await nextTick()
    if (id !== latestLoad || completeCrossing() || panelOpen()) return
    if (after === 'top') window.scrollTo({ top: 0 })
    if (after !== 'none') header.value?.focus()
  } catch {
    if (id !== latestLoad || (await failCrossing())) return
    failed.value = true
    loading.value = null
    await nextTick()
    if (id !== latestLoad || panelOpen()) return
    if (after === 'top') {
      window.scrollTo({ top: 0 })
      header.value?.focus()
    } else if (after === 'heading') {
      // The button that started this load is gone with the result it stood in.
      header.value?.focus()
    } else if (after === 'retry') {
      errorState.value?.focus()
    }
  }
}

/** Set while the view goes: the panel over it goes with it, and nothing is left to take the focus. */
let leaving = false

// A load that ends after the view is gone is dropped like an overtaken one.
onBeforeUnmount(() => {
  leaving = true
  latestLoad++
})

/**
 * The panel of a post is gone (closed, or "back"): the focus goes back to that post's row, or to the heading when the
 * post is not on this page. Once the panel has left the page, so the list is no longer inert.
 */
function onPanelClosed(id: string): void {
  void nextTick(() => {
    if (leaving) return
    const row = rows.get(id)
    if (row) row.focus()
    else header.value?.focus()
  })
}

/** The same page, filter and scope again; the error stays with its busy button until the answer. */
function retry(): void {
  void load(page.value, filter.value, scope.value, 'retry', 'retry')
}

/** The filter and scope keys stay in the address. */
function goTo(target: number): void {
  void router.push({ query: { ...route.query, page: target > 0 ? String(target) : undefined } })
}

/**
 * Set while the form's navigation is in flight: its return to the first page is a filter action, even
 * when the filter itself is unchanged, so it neither scrolls nor takes the focus.
 */
let fromForm = false

/** The address of the list with this filter in the scope on screen, from the first page. */
function listQuery(next: PostFilter, within: PostScope = scope.value): Record<string, string> {
  return { ...filterToQuery(next), ...scopeToQuery(within) }
}

/** A new filter starts at the first page: `page` leaves the address; the scope stays. */
async function applyFilter(next: PostFilter): Promise<void> {
  fromForm = true
  try {
    await router.push({ query: listQuery(next) })
  } finally {
    fromForm = false
  }
}

/** The filter goes, the scope stays: it is no filter. */
function clearFilter(): void {
  void router.push({ query: listQuery({}) })
}

/** The markers go with the filter: the focus goes to the button "Filtry". */
async function clearFromChips(): Promise<void> {
  await router.push({ query: listQuery({}) })
  feedFilter.value?.focusToggle()
}

/** Another scope, with the same filter, from the first page; the focus goes to the heading once it is loaded. */
function changeScope(next: PostScope): void {
  void router.push({ query: listQuery(filter.value, next) })
}

/**
 * One marker's key leaves the address, from the first page. The focus stays in the row of markers: on the marker that
 * followed the removed one, or on the button "Filtry" after the last one.
 */
async function removeFilterKey(key: FilterKey): Promise<void> {
  const keys = activeFilterKeys(filter.value)
  const next = keys[keys.indexOf(key) + 1]
  await router.push({ query: listQuery(withoutFilterKey(filter.value, key)) })
  await nextTick()
  if (next === undefined || !chips.value?.focus(next)) feedFilter.value?.focusToggle()
}

/** Set by the empty result's own button: it disappears while loading, like the retry button. */
let focusAfterClear = false

function clearFromEmptyResult(): void {
  focusAfterClear = true
  clearFilter()
}

/** The empty investment scope's own button; its scope change gives the focus to the heading. */
function showAll(): void {
  changeScope('all')
}

// The first entry neither scrolls nor takes the focus (e.g. from the header link). A page change
// (pager, back/forward) goes to the top and focuses the heading once the page is loaded. A filter
// change does neither: the focus stays in the form or the markers and the result line announces the count.
// A scope change (the switch, back/forward) is a new list, from the first page: the heading takes the focus once it is
// loaded, and the switch keeps its counts meanwhile.
watch(
  [page, filter, scope],
  ([nextPage, nextFilter, nextScope], [previousPage, previousFilter, previousScope]) => {
    // The first call has no previous values.
    const first = previousPage === undefined || previousFilter === undefined || previousScope === undefined
    const filterChanged = !first && !sameFilter(nextFilter, previousFilter)
    const pageChanged = !first && nextPage !== previousPage
    const scopeChanged = !first && nextScope !== previousScope
    // Another query key changed (or none: the filter is recomputed for every change of the address).
    if (!first && !filterChanged && !pageChanged && !scopeChanged) return
    const pageOnly = pageChanged && !filterChanged && !scopeChanged && !fromForm
    // Back to the page on screen while another one loads ("Starsze", then back), or after a step's page failed: that
    // load is dropped and nothing is fetched; the view goes to the top and the heading, as after any page change, unless
    // a post is open over it.
    if (
      pageOnly &&
      (loading.value?.kind === 'page' || restoringStep) &&
      shown.value?.page === nextPage &&
      sameFilter(shown.value.filter, nextFilter) &&
      shown.value.scope === nextScope
    ) {
      latestLoad++
      loading.value = null
      void nextTick(() => {
        if (panelOpen()) return
        window.scrollTo({ top: 0 })
        header.value?.focus()
      })
      return
    }
    const scopeOnly = scopeChanged && !filterChanged
    const after: After = pageOnly ? 'top' : focusAfterClear || scopeOnly ? 'heading' : 'none'
    focusAfterClear = false
    void load(nextPage, nextFilter, nextScope, pageOnly && listOnScreen.value ? 'page' : 'fresh', after)
  },
  { immediate: true },
)
</script>

<template>
  <div class="feed">
    <section aria-labelledby="feed-title">
      <PageHeader ref="header" class="head" title="Posty" heading-id="feed-title">
        <!-- The scope changes the whole view, so it stands by the title (PageHeader's tools). -->
        <template #tools>
          <ScopeSwitch :model-value="scope" :counts="scopeCounts" @update:model-value="changeScope" />
        </template>
      </PageHeader>
      <FeedFilter ref="feed-filter" :filter="filter" @apply="applyFilter" @clear="clearFilter" />
      <FilterChips ref="chips" class="chips" :filter="filter" @remove="removeFilterKey" @clear="clearFromChips" />
      <!-- In the document from the start, so a screen reader announces each new count; on screen the switch's counts
           say it (ui-design.md, "Przełącznik zakresu"). -->
      <p class="visually-hidden" role="status">{{ resultText }}</p>
      <!-- Only the list is busy while a page loads: the heading, the label, the form and the count do not change. -->
      <div class="posts" :aria-busy="loading !== null ? 'true' : undefined">
        <ErrorState
          v-if="showError"
          ref="error-state"
          title-tag="h2"
          title="Nie udało się wczytać postów"
          :retrying="loading !== null"
          @retry="retry"
        >
          {{ errorText }}
        </ErrorState>
        <LoadingState v-else-if="showSkeleton" shape="rows" />
        <!-- The result line says that nothing matches; the way out stays next to it. -->
        <section v-else-if="noMatch" aria-labelledby="no-match-title">
          <EmptyState title-tag="h2" title-id="no-match-title" icon="i-search" title="Brak postów dla tych filtrów">
            Zmień filtr albo wyczyść go, żeby zobaczyć wszystkie posty.
            <template #action>
              <AppButton @click="clearFromEmptyResult">Wyczyść filtry</AppButton>
            </template>
          </EmptyState>
        </section>
        <!-- No investment post, without a filter, while the other scope has posts: the way to them. -->
        <EmptyState v-else-if="noInvestment" title-tag="h2" icon="i-inbox" title="Brak postów inwestycyjnych">
          Pozostałe posty są w zakresie „Wszystkie”.
          <template #action>
            <AppButton @click="showAll">Pokaż wszystkie</AppButton>
          </template>
        </EmptyState>
        <EmptyState
          v-else-if="shown && shown.result.total === 0"
          title-tag="h2"
          icon="i-inbox"
          title="Brak ocenionych postów"
        >
          Pojawią się po najbliższej aktualizacji danych.
        </EmptyState>
        <!-- An old link past the last page: the API answers with no items and the real total. -->
        <EmptyState
          v-else-if="shown && shown.result.items.length === 0"
          title-tag="h2"
          icon="i-inbox"
          :title="`Nie ma strony ${shown.page + 1}`"
        >
          Posty kończą się na stronie {{ pages }}.
          <template #action>
            <AppButton @click="goTo(pages - 1)">Przejdź do strony {{ pages }}</AppButton>
          </template>
        </EmptyState>
        <template v-else-if="shown">
          <section v-for="day in days" :key="day.key" class="day" :aria-labelledby="`day-${day.key}`">
            <h2 :id="`day-${day.key}`" class="day-title">{{ day.title }}</h2>
            <ol class="rows">
              <!-- The row keeps the list's query, so opening the post neither reloads nor moves the list under it. -->
              <PostRow
                v-for="post in day.items"
                :key="post.id"
                :ref="(row) => setRow(post.id, row)"
                :post="post"
                :to="{ name: 'post', params: { id: post.id }, query: route.query }"
                :selected="post.id === openPostId"
              />
            </ol>
          </section>
          <PagerNav
            class="list-pager"
            :page="shown.page"
            :pages="pages"
            :busy="pagerBusy"
            @previous="goTo(shown.page - 1)"
            @next="goTo(shown.page + 1)"
          />
        </template>
      </div>
    </section>
    <!-- A post opened from the list, in a panel over it (views/PostPanel.vue), with the rows of the page on screen. -->
    <RouterView
      :items="panelItems"
      :position="position"
      :stepping="stepping"
      :step-error="stepError"
      @closed="onPanelClosed"
      @step="step"
    />
  </div>
</template>

<style scoped>
/* The page's width is the shell's column's; the title stands apart from the filter below it, the markers sit close
   under it. */
.head {
  margin-bottom: var(--space-4);
}

.chips {
  margin-top: var(--space-3);
}

/* The list stands apart from the filter above it (the result line over it is only for a screen reader). */
.posts {
  margin-top: var(--space-6);
}

/* A day: its heading with a line to the end of the column, then its rows in one frame. */
.day + .day {
  margin-top: var(--space-6);
}

.day-title {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  margin: 0;
  color: var(--text-muted);
  font-family: var(--font-ui);
  font-size: var(--font-size-sm);
  font-weight: var(--weight-semibold);
  letter-spacing: normal;
}

.day-title::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--line);
}

/* The rows draw the lines between them; the frame clips the selected row's background to its corners. */
.rows {
  margin: var(--space-3) 0 0;
  padding: 0;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  background: var(--surface);
  list-style: none;
}

/* The pager stands apart under the last day. */
.list-pager {
  margin-top: var(--space-5);
}
</style>
