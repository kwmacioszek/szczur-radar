<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { FEED_PAGE_SIZE, type Page, type PostFilter, type PostItem, fetchPosts } from '../api/posts'
import AppButton from '../components/AppButton.vue'
import EmptyState from '../components/EmptyState.vue'
import ErrorState from '../components/ErrorState.vue'
import FeedFilter from '../components/FeedFilter.vue'
import FilterChips from '../components/FilterChips.vue'
import LoadingState from '../components/LoadingState.vue'
import PageHeader from '../components/PageHeader.vue'
import PagerNav from '../components/PagerNav.vue'
import PostRow from '../components/PostRow.vue'
import {
  type FilterKey,
  activeFilterKeys,
  filterFromQuery,
  filterToQuery,
  isFilterActive,
  pageFromQuery,
  sameFilter,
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
 * The page on screen: the requested page number and filter with their answer. The result line, the
 * list and the pager are all read from it, never from the address, so they always belong to the same
 * answer.
 */
const shown = ref<{ page: number; filter: PostFilter; result: Page<PostItem> } | null>(null)

/**
 * How a load replaces what is on screen:
 * - `fresh`: the first entry, a filter change, or a page change with no list on screen: a skeleton;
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
/** The filter in the address (`?q=&kind=&direction=`); unknown values are dropped. */
const filter = computed(() => filterFromQuery(route.query))
const pages = computed(() => (shown.value ? Math.max(1, Math.ceil(shown.value.result.total / FEED_PAGE_SIZE)) : 1))
/** The answer on screen has no post for its filter. */
const noMatch = computed(
  () => shown.value !== null && shown.value.result.total === 0 && isFilterActive(shown.value.filter),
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

/** The line over the list, announced by its status region; empty while a new list loads and after an error. */
const resultText = computed(() => {
  if (failed.value || !shown.value || (loading.value !== null && loading.value.kind !== 'page')) return ''
  const { total } = shown.value.result
  if (!isFilterActive(shown.value.filter)) return total > 0 ? `Ocenione posty: ${total}` : ''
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
 * - `heading`: the focus to the heading after a successful load (the empty result's "Wyczyść filtry" is gone);
 * - `retry`: the heading after a success, "Spróbuj ponownie" again after another failure (the busy button lost it);
 * - `none`: the first entry and a filter change: the focus stays in the form or the markers and the result line
 *   announces the count.
 */
type After = 'top' | 'heading' | 'retry' | 'none'

async function load(target: number, conditions: PostFilter, kind: LoadKind, after: After): Promise<void> {
  const id = ++latestLoad
  loading.value = { page: target, kind }
  // A retry keeps its error until the answer; any other load replaces it.
  if (kind !== 'retry') failed.value = false
  try {
    const result = await fetchPosts(target, FEED_PAGE_SIZE, conditions)
    if (id !== latestLoad) return
    shown.value = { page: target, filter: conditions, result }
    failed.value = false
    loading.value = null
    await nextTick()
    if (id !== latestLoad || panelOpen()) return
    if (after === 'top') window.scrollTo({ top: 0 })
    if (after !== 'none') header.value?.focus()
  } catch {
    if (id !== latestLoad) return
    failed.value = true
    loading.value = null
    await nextTick()
    if (id !== latestLoad || panelOpen()) return
    if (after === 'top') {
      window.scrollTo({ top: 0 })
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

/** The same page and filter again; the error stays with its busy button until the answer. */
function retry(): void {
  void load(page.value, filter.value, 'retry', 'retry')
}

/** The filter keys stay in the address. */
function goTo(target: number): void {
  void router.push({ query: { ...route.query, page: target > 0 ? String(target) : undefined } })
}

/**
 * Set while the form's navigation is in flight: its return to the first page is a filter action, even
 * when the filter itself is unchanged, so it neither scrolls nor takes the focus.
 */
let fromForm = false

/** A new filter starts at the first page: `page` leaves the address. */
async function applyFilter(next: PostFilter): Promise<void> {
  fromForm = true
  try {
    await router.push({ query: filterToQuery(next) })
  } finally {
    fromForm = false
  }
}

function clearFilter(): void {
  void router.push({ query: {} })
}

/** The markers go with the filter: the focus goes to the button "Filtry". */
async function clearFromChips(): Promise<void> {
  await router.push({ query: {} })
  feedFilter.value?.focusToggle()
}

/**
 * One marker's key leaves the address, from the first page. The focus stays in the row of markers: on the marker that
 * followed the removed one, or on the button "Filtry" after the last one.
 */
async function removeFilterKey(key: FilterKey): Promise<void> {
  const keys = activeFilterKeys(filter.value)
  const next = keys[keys.indexOf(key) + 1]
  await router.push({ query: filterToQuery(withoutFilterKey(filter.value, key)) })
  await nextTick()
  if (next === undefined || !chips.value?.focus(next)) feedFilter.value?.focusToggle()
}

/** Set by the empty result's own button: it disappears while loading, like the retry button. */
let focusAfterClear = false

function clearFromEmptyResult(): void {
  focusAfterClear = true
  clearFilter()
}

// The first entry neither scrolls nor takes the focus (e.g. from the header link). A page change
// (pager, back/forward) goes to the top and focuses the heading once the page is loaded. A filter
// change does neither: the focus stays in the form or the markers and the result line announces the count.
watch(
  [page, filter],
  ([nextPage, nextFilter], [previousPage, previousFilter]) => {
    // The first call has no previous values.
    const first = previousPage === undefined || previousFilter === undefined
    const filterChanged = !first && !sameFilter(nextFilter, previousFilter)
    const pageChanged = !first && nextPage !== previousPage
    // Another query key changed (or none: the filter is recomputed for every change of the address).
    if (!first && !filterChanged && !pageChanged) return
    const pageOnly = pageChanged && !filterChanged && !fromForm
    // Back to the page on screen while another one loads ("Starsze", then back): that load is dropped and nothing
    // is fetched; the view goes to the top and the heading, as after any page change.
    if (pageOnly && loading.value?.kind === 'page' && shown.value?.page === nextPage && sameFilter(shown.value.filter, nextFilter)) {
      latestLoad++
      loading.value = null
      void nextTick(() => {
        window.scrollTo({ top: 0 })
        header.value?.focus()
      })
      return
    }
    const after: After = pageOnly ? 'top' : focusAfterClear ? 'heading' : 'none'
    focusAfterClear = false
    void load(nextPage, nextFilter, pageOnly && listOnScreen.value ? 'page' : 'fresh', after)
  },
  { immediate: true },
)
</script>

<template>
  <div class="feed">
    <section aria-labelledby="feed-title">
      <PageHeader ref="header" class="head" title="Posty" heading-id="feed-title" />
      <FeedFilter ref="feed-filter" :filter="filter" @apply="applyFilter" @clear="clearFilter" />
      <FilterChips ref="chips" class="chips" :filter="filter" @remove="removeFilterKey" @clear="clearFromChips" />
      <!-- In the document from the start, so a screen reader announces each new count. -->
      <p class="result" role="status">{{ resultText }}</p>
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
    <RouterView :items="panelItems" @closed="onPanelClosed" />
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

.result {
  margin: var(--space-4) 0;
  color: var(--text-h);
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
