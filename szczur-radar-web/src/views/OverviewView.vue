<script setup lang="ts">
// The day's overview, the start screen (ui-design.md „Przegląd dnia”, the prototype screens/overview.html): one Warsaw
// day at a glance, at the latest yesterday. Five numbers of the day (its posts with their sources, its targets with a
// stance and the shares of the stances: a snapshot of the day, no trend), its three most discussed targets with their
// newest posts (/api/overview) and the table of all its targets, page by page (the day's catalogue, /api/targets?day).
// The day, the scope and the page of the table live in the address (overviewQuery.ts), so a refresh, a link and
// back/forward keep them. As in the catalogue (TargetsView): an answer overtaken by a later request is dropped, what is
// on screen is read from the answer on screen, never from the address, and the heading takes the focus once a new day
// or scope of the view's own controls is there. The overview and its table are two requests that load and fail on
// their own. A target's name — of a card of the day or of a row — opens its card (`/day/<key>`, the child route,
// views/TargetPanel.vue) in a panel over the overview, with its keys kept: the overview stays mounted under it, the
// open row marked, and neither scrolls nor takes the focus while the panel is open; the card's steps go through the
// table, across the edge of its page too. When the card closes the focus goes back to the link that opened it.
import { type ComponentPublicInstance, computed, nextTick, onBeforeUnmount, onMounted, ref, useId, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { type DayOverview, fetchOverview } from '../api/overview'
import type { PostScope, ScopeCounts } from '../api/posts'
import { TARGETS_PAGE_SIZE, type TargetItem, type TargetPage, type TargetStatement, fetchTargets } from '../api/targets'
import AppButton from '../components/AppButton.vue'
import DataTable from '../components/DataTable.vue'
import DayTargetCard from '../components/DayTargetCard.vue'
import EmptyState from '../components/EmptyState.vue'
import ErrorState from '../components/ErrorState.vue'
import FigureTile from '../components/FigureTile.vue'
import LoadingState from '../components/LoadingState.vue'
import PageHeader from '../components/PageHeader.vue'
import PagerNav from '../components/PagerNav.vue'
import ProportionBar from '../components/ProportionBar.vue'
import ScopeSwitch from '../components/ScopeSwitch.vue'
import AppIcon from '../components/AppIcon.vue'
import { shiftDay } from '../days'
import { filterToQuery, isDay, scopeToQuery } from '../feedFilter'
import { formatCount, formatDay, formatShare, formatWeekdayDate, label, plural } from '../labels'
import {
  type OverviewQuery,
  overviewFromQuery,
  overviewToQuery,
  overviewYesterday,
  refreshOverviewYesterday,
} from '../overviewQuery'
import { useListSteps } from '../panelSteps'
import { isOverviewScreen } from '../router/screens'

const route = useRoute()
const router = useRouter()
const header = useTemplateRef<InstanceType<typeof PageHeader>>('header')
const overviewErrorState = useTemplateRef<InstanceType<typeof ErrorState>>('overview-error')
const tableErrorState = useTemplateRef<InstanceType<typeof ErrorState>>('table-error')
const tableHeading = useTemplateRef<HTMLElement>('table-heading')
const dayField = useTemplateRef<HTMLInputElement>('day-field')

/**
 * The latest day the overview shows: yesterday in Warsaw, when the view opened or its tab last became visible. One value
 * with a target's card over it (overviewQuery.ts), so the card counts the table's day also after midnight.
 */
refreshOverviewYesterday()
const yesterday = overviewYesterday

/** The overview in the address; a day that is none, or after yesterday, is yesterday. */
const query = computed(() => overviewFromQuery(route.query, yesterday.value))

/** The day and scope one answer of /api/overview is of. */
interface DayScope {
  day: string
  scope: PostScope
}

/**
 * How a load replaces what is on screen:
 * - `fresh`: the first entry, another day, or nothing on screen to keep: a skeleton;
 * - `keep`: another scope with a result on screen: it stays, the area is busy (the targets are the same in both scopes);
 * - `page`: another page of the table with the table on screen: it stays, the pager's button towards the page is busy;
 * - `retry`: "Spróbuj ponownie": the error stays, its button busy, until the answer.
 */
type LoadKind = 'fresh' | 'keep' | 'page' | 'retry'

/**
 * Where the focus goes once a load ends:
 * - `heading`: another day or scope, or an empty state's own button gone: the page's heading;
 * - `table`: another page of the table: the table's heading, which brings it into view;
 * - `retry`: the heading (the table's, for its own retry) after a success, "Spróbuj ponownie" again after a failure;
 * - `none`: the first entry, a day typed into the field (the focus stays there, the status line says the count), and
 *   the half of a change the other load takes care of.
 */
type After = 'heading' | 'table' | 'retry' | 'none'

// --- the overview of the day ------------------------------------------------------------------
const overview = ref<{ query: DayScope; result: DayOverview } | null>(null)
const overviewLoading = ref<LoadKind | null>(null)
const overviewFailed = ref(false)
let latestOverview = 0

/** The error stays during its own retry; any other load replaces it. */
const showOverviewError = computed(
  () => overviewFailed.value && (overviewLoading.value === null || overviewLoading.value === 'retry'),
)
/** The skeleton of the numbers and the cards: a load whose answer replaces what is on screen. */
const overviewSkeleton = computed(
  () => !showOverviewError.value && (overviewLoading.value === 'fresh' || overview.value === null),
)
/** The overview on screen, once it is there and is no error or skeleton. */
const shownOverview = computed(() =>
  showOverviewError.value || overviewSkeleton.value || !overview.value ? null : overview.value.result,
)

/**
 * The counts of the scope switch: the answer's on screen while it is of the day in the address. They do not depend on
 * the scope, so they stay while another scope loads; the first entry, another day loading and an error have none.
 */
const scopeCounts = computed<ScopeCounts | null>(() =>
  !overviewFailed.value && overview.value && overview.value.query.day === query.value.day
    ? overview.value.result.scopeCounts
    : null,
)

/** The day has no post of either scope. */
const emptyDay = computed(() => shownOverview.value !== null && shownOverview.value.scopeCounts.all === 0)
/** The investment posts of the day are none, while the day has other posts. */
const emptyScope = computed(
  () =>
    shownOverview.value !== null &&
    !emptyDay.value &&
    shownOverview.value.scope === 'investment' &&
    shownOverview.value.scopeCounts.investment === 0,
)
/** An empty state stands in place of the numbers, the cards and the table. */
const emptyState = computed(() => emptyDay.value || emptyScope.value)

/** The posts of the overview's scope on screen. */
function scopePosts(result: DayOverview): number {
  return result.scopeCounts[result.scope]
}

/** The numbers of the day, in the five tiles; while it loads only their captions. */
const figures = computed(() => {
  const result = shownOverview.value
  const stances = result?.stances ?? 0
  const share = (count: number) => ({
    value: result && stances > 0 ? formatShare(count, stances) : null,
    sub: result && stances > 0 ? `${formatCount(count)} ${plural(count, 'stanowisko', 'stanowiska', 'stanowisk')}` : 'brak stanowisk',
  })
  return {
    posts: {
      value: result ? scopePosts(result) : null,
      sub: result
        ? result.sources.map((source) => `${label('source', source.source)} ${formatCount(source.posts)}`).join(', ')
        : '',
    },
    targets: {
      value: result ? result.targets : null,
      sub: result
        ? `${formatCount(stances)} ${plural(stances, 'stanowisko autora', 'stanowiska autorów', 'stanowisk autorów')}`
        : '',
    },
    bullish: share(result?.bullish ?? 0),
    bearish: share(result?.bearish ?? 0),
    other: share(result?.other ?? 0),
  }
})

/** The day's count of posts for a screen reader, announced by its status region; empty while it loads. */
const statusText = computed(() => {
  const result = shownOverview.value
  if (!result) return ''
  const posts = scopePosts(result)
  return `${formatDay(result.day)}: ${formatCount(posts)} ${plural(posts, 'post', 'posty', 'postów')}`
})

async function loadOverview(target: OverviewQuery, kind: LoadKind, after: After): Promise<void> {
  const id = ++latestOverview
  overviewLoading.value = kind
  if (kind !== 'retry') overviewFailed.value = false
  try {
    const result = await fetchOverview(target.day, target.scope)
    if (id !== latestOverview) return
    overview.value = { query: { day: target.day, scope: target.scope }, result }
    overviewFailed.value = false
    overviewLoading.value = null
    await nextTick()
    if (id !== latestOverview || panelOpen()) return
    if (after === 'heading' || after === 'retry') header.value?.focus()
  } catch {
    if (id !== latestOverview) return
    overviewFailed.value = true
    overviewLoading.value = null
    await nextTick()
    if (id !== latestOverview || panelOpen()) return
    if (after === 'heading') header.value?.focus()
    else if (after === 'retry') overviewErrorState.value?.focus()
  }
}

// --- the table of the day's targets ------------------------------------------------------------
const table = ref<{ query: OverviewQuery; result: TargetPage } | null>(null)
const tableLoading = ref<{ page: number; kind: LoadKind } | null>(null)
const tableFailed = ref(false)
let latestTable = 0

const pages = computed(() => (table.value ? Math.max(1, Math.ceil(table.value.result.total / TARGETS_PAGE_SIZE)) : 1))

const showTableError = computed(
  () => tableFailed.value && (tableLoading.value === null || tableLoading.value.kind === 'retry'),
)
const showTableSkeleton = computed(
  () => !showTableError.value && (tableLoading.value?.kind === 'fresh' || table.value === null),
)
/** The rows with their pager are on screen, so a page change can leave them there. */
const listOnScreen = computed(() => !tableFailed.value && table.value !== null && table.value.result.items.length > 0)
/** Some answer of the table is on screen (its rows or its empty state), so another scope can leave it there. */
const tableOnScreen = computed(() => !tableFailed.value && table.value !== null)

/** The pager's button towards the page being loaded, while the table stays. */
const pagerBusy = computed<'previous' | 'next' | null>(() => {
  if (tableLoading.value?.kind !== 'page' || !table.value) return null
  return tableLoading.value.page > table.value.query.page ? 'next' : 'previous'
})

const caption = computed(() => {
  const day = table.value?.query.day ?? query.value.day
  return `Cele dnia z liczbą postów i udziałem stanowisk, ${formatDay(day)}`
})

async function loadTable(target: OverviewQuery, kind: LoadKind, after: After): Promise<void> {
  const id = ++latestTable
  tableLoading.value = { page: target.page, kind }
  if (kind !== 'retry') tableFailed.value = false
  try {
    const result = await fetchTargets({ day: target.day }, target.scope, '', 'posts', target.page, TARGETS_PAGE_SIZE)
    if (id !== latestTable) return
    table.value = { query: target, result }
    tableFailed.value = false
    tableLoading.value = null
    // The card's new rows first, so the target a step comes to is one of them.
    await nextTick()
    if (id !== latestTable || completeCrossing() || panelOpen()) return
    if (after === 'table' || after === 'retry') tableHeading.value?.focus()
  } catch {
    if (id !== latestTable || (await failCrossing())) return
    tableFailed.value = true
    tableLoading.value = null
    await nextTick()
    if (id !== latestTable || panelOpen()) return
    if (after === 'table') tableHeading.value?.focus()
    else if (after === 'retry') tableErrorState.value?.focus()
  }
}

// --- a target's card over the overview ---------------------------------------------------------
/** A target's card of the day over the overview, with the overview's keys: closing it leaves the overview as it was. */
function cardOf(key: string) {
  return { name: 'overview-target', params: { name: key }, query: route.query }
}

/**
 * A post of a card of the day: over the list of the posts of that target (`target`, its key exactly, the posts the card
 * counts) from that day, in the overview's scope.
 */
function postOf(key: string) {
  return (statement: TargetStatement) => ({
    name: 'post',
    params: { id: statement.postId },
    query: { ...filterToQuery({ target: key, from: query.value.day, to: query.value.day }), ...scopeToQuery(query.value.scope) },
  })
}

/** The rows of the table's page on screen, for the card over the overview (its child route); none while none are. */
const panelItems = computed<TargetItem[]>(() => (listOnScreen.value && table.value ? table.value.result.items : []))

/** The key of the target whose card is open over the overview, if any: its row is the selected one. */
const openKey = computed(() =>
  route.name === 'overview-target' && typeof route.params.name === 'string' ? route.params.name : null,
)

/** A card is open over the overview: a load that ends under it neither scrolls nor takes the focus. */
function panelOpen(): boolean {
  return openKey.value !== null
}

/** The day and scope of a table: the list it is a page of. */
function sameDayList(a: OverviewQuery, b: OverviewQuery): boolean {
  return a.day === b.day && a.scope === b.scope
}

/**
 * The card's steps (src/panelSteps.ts): the open target's place in the day's table, from the page on screen, and the
 * step to the previous or the next target, across the page's edge too.
 */
const { position, stepping, stepError, step, completeCrossing, failCrossing, restoring } = useListSteps({
  shown: () =>
    table.value ? { page: table.value.query.page, items: table.value.result.items, total: table.value.result.total } : null,
  ready: () => listOnScreen.value && tableLoading.value?.kind !== 'fresh',
  pageSize: TARGETS_PAGE_SIZE,
  pages: () => pages.value,
  openId: () => openKey.value,
  idOf: (item: TargetItem) => item.key,
  itemRoute: (name, itemQuery) => ({ name: 'overview-target', params: { name }, query: itemQuery }),
  list: () => query.value,
  sameList: sameDayList,
  page: () => query.value.page,
  dropLoad: () => {
    tableLoading.value = null
  },
})

/** Where a card was opened from: the name of a card of the day (`top`) or of a row of the table (`table`). */
let opener: { key: string; origin: 'top' | 'table' } | null = null

/** The names of the cards of the day and of the rows on screen, by their target's key: the focus comes back to one. */
const topCards = new Map<string, InstanceType<typeof DayTargetCard>>()
const rows = new Map<string, HTMLElement>()

function setTopCard(key: string, card: Element | ComponentPublicInstance | null): void {
  if (card && 'focus' in card && '$el' in card) topCards.set(key, card as InstanceType<typeof DayTargetCard>)
  else topCards.delete(key)
}

function setRow(key: string, link: Element | ComponentPublicInstance | null): void {
  const element = link && '$el' in link ? (link.$el as HTMLElement) : null
  if (element) rows.set(key, element)
  else rows.delete(key)
}

/** A card of the day's name was clicked: it opens the card. */
function onTopOpen(key: string): void {
  opener = { key, origin: 'top' }
}

/** A click on a row's name: it opens the card. */
function onRowClick(key: string): void {
  opener = { key, origin: 'table' }
}

/** Set while the view goes: the panel over it goes with it, and nothing is left to take the focus. */
let leaving = false

/**
 * The card of a target is gone (closed, or "back"): the focus goes back to the link that opened it — the name of its
 * card of the day or of its row — while that link is the closed target's and on screen; otherwise (a step went to
 * another target, an entry from the address or by "back") to the target's name in its row, or to the page's heading
 * when the target is not on the table's page. Once the panel has left the page, so the overview is no longer inert.
 */
function onPanelClosed(key: string): void {
  const sender = opener
  opener = null
  void nextTick(() => {
    if (leaving) return
    if (sender?.key === key) {
      if (sender.origin === 'top') {
        const card = topCards.get(key)
        if (card && (card.$el as Element | undefined)?.isConnected) {
          card.focus()
          return
        }
      } else {
        const row = rows.get(key)
        if (row?.isConnected) {
          row.focus()
          return
        }
      }
    }
    const row = rows.get(key)
    if (row?.isConnected) row.focus()
    else header.value?.focus()
  })
}

// --- the day -----------------------------------------------------------------------------------
/** The error of the field "Dzień" after a change it did not apply. */
const PARTIAL_ERROR = 'Wpisz pełną datę.'
const LATER_ERROR = 'Wybierz dzień nie późniejszy niż wczoraj.'
const dayError = ref<string | null>(null)
const dayErrorId = `${useId()}-day-error`
/** The field's text: what was typed stays in it with its error; it follows the address when the day changes. */
const dayText = ref(query.value.day)

const hasPrevious = computed(() => isDay(shiftDay(query.value.day, -1)))
const hasNext = computed(() => query.value.day < yesterday.value)

watch(
  () => query.value.day,
  (day) => {
    dayText.value = day
    dayError.value = null
  },
)

/** Where the focus goes once the next change of the address the view makes itself is there. */
let pendingAfter: After | null = null

function push(change: Partial<OverviewQuery>, after: After): void {
  const next = { ...query.value, ...change }
  // Another day or scope is another table, from its first page.
  if (next.day !== query.value.day || next.scope !== query.value.scope) next.page = change.page ?? 0
  pendingAfter = after
  void router.push({ name: 'overview', query: overviewToQuery(next, yesterday.value) })
}

function changeDay(day: string, after: After = 'heading'): void {
  push({ day }, after)
}

function onDayInput(event: Event): void {
  dayText.value = (event.target as HTMLInputElement).value
}

/**
 * A day changed in the field: applied when it is a whole day not after yesterday. A date typed only in part (the
 * browser holds it as '' with `badInput`) or a day after yesterday is an error under the field, nothing applied, and the
 * focus stays in the field; so it does after a day applied, and the status line says the day's count.
 */
function onDayChange(event: Event): void {
  const field = event.target as HTMLInputElement
  const value = field.value
  dayText.value = value
  if (field.validity.badInput || value === '') dayError.value = PARTIAL_ERROR
  else if (!isDay(value) || value > yesterday.value) dayError.value = LATER_ERROR
  else {
    dayError.value = null
    if (value !== query.value.day) changeDay(value, 'none')
    return
  }
  dayField.value?.focus()
}

function changeScope(scope: PostScope): void {
  push({ scope }, 'heading')
}

function goTo(page: number): void {
  push({ page }, 'table')
}

/** The empty day's own button: the latest earlier day with posts. */
function showEarlierDay(day: string): void {
  changeDay(day)
}

/** The empty scope's own button: every post of the day. */
function showAll(): void {
  changeScope('all')
}

function retryOverview(): void {
  void loadOverview(query.value, 'retry', 'retry')
}

function retryTable(): void {
  void loadTable(query.value, 'retry', 'retry')
}

/**
 * Back in the tab: yesterday may be another day now (the tab lived through midnight). An overview of the default day
 * then shows the new one, and a card over it follows, without moving the focus: the user changed nothing.
 */
function refreshWhenVisible(): void {
  if (document.visibilityState !== 'visible') return
  const shown = query.value.day
  refreshOverviewYesterday()
  if (query.value.day !== shown) pendingAfter = 'none'
}

onMounted(() => document.addEventListener('visibilitychange', refreshWhenVisible))

onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', refreshWhenVisible)
  leaving = true
  latestOverview++
  latestTable++
})

// The first entry neither scrolls nor takes the focus. Another day or scope reads both the overview and the table, and
// the heading takes the focus once the overview is there (a day typed leaves it in the field). Another page reads only
// the table, and its heading takes the focus once the page is there.
watch(
  query,
  (next, previous) => {
    // Leaving the view for another page of the shell: its address is not the overview's (nor a card's over it).
    if (!isOverviewScreen(route)) return
    if (previous === undefined) {
      void loadOverview(next, 'fresh', 'none')
      void loadTable(next, 'fresh', 'none')
      return
    }
    const sameList = sameDayList(next, previous)
    if (sameList && next.page === previous.page) return
    const after = pendingAfter
    pendingAfter = null
    if (!sameList) {
      const scopeOnly = next.day === previous.day
      void loadOverview(next, scopeOnly && shownOverview.value !== null ? 'keep' : 'fresh', after ?? 'heading')
      void loadTable(next, scopeOnly && tableOnScreen.value ? 'keep' : 'fresh', 'none')
      return
    }
    // Back to the page on screen while another one loads, or after a step's page failed: that load is dropped and
    // nothing is fetched; the table's heading takes the focus, unless a card is open over the overview.
    if (
      (tableLoading.value?.kind === 'page' || restoring()) &&
      table.value !== null &&
      sameDayList(table.value.query, next) &&
      table.value.query.page === next.page
    ) {
      latestTable++
      tableLoading.value = null
      void nextTick(() => {
        if (!panelOpen()) tableHeading.value?.focus()
      })
      return
    }
    void loadTable(next, listOnScreen.value ? 'page' : 'fresh', after ?? 'table')
  },
  { immediate: true },
)
</script>

<template>
  <section aria-labelledby="overview-title">
    <PageHeader
      ref="header"
      title="Przegląd dnia"
      heading-id="overview-title"
      :subtitle="formatWeekdayDate(query.day)"
    >
      <!-- The scope and the day change the whole overview, so they stand by the title (PageHeader's tools). -->
      <template #tools>
        <ScopeSwitch :model-value="query.scope" :counts="scopeCounts" @update:model-value="changeScope" />
        <div class="day-pick">
          <div class="day-nav" role="group" aria-label="Wybór dnia">
            <AppButton
              icon="i-chevron-left"
              icon-only
              aria-label="Poprzedni dzień"
              :disabled="!hasPrevious"
              @click="changeDay(shiftDay(query.day, -1))"
            />
            <!-- The field has the global look of style.css; the view only sets its width. -->
            <input
              ref="day-field"
              class="day-field"
              type="date"
              aria-label="Dzień"
              :max="yesterday"
              :value="dayText"
              :aria-describedby="dayError ? dayErrorId : undefined"
              :aria-invalid="dayError ? 'true' : undefined"
              @input="onDayInput"
              @change="onDayChange"
            />
            <AppButton
              icon="i-chevron-right"
              icon-only
              aria-label="Następny dzień"
              :disabled="!hasNext"
              @click="changeDay(shiftDay(query.day, 1))"
            />
          </div>
          <!-- Always in the document, so an error appearing while the focus is in the field is announced. -->
          <div aria-live="polite">
            <p v-if="dayError" :id="dayErrorId" class="day-error">
              <AppIcon name="i-circle-alert" />
              {{ dayError }}
            </p>
          </div>
        </div>
      </template>
    </PageHeader>
    <!-- In the document from the start, so a screen reader announces each new day's count. -->
    <p class="visually-hidden" role="status">{{ statusText }}</p>

    <div v-if="showOverviewError" class="state">
      <ErrorState
        ref="overview-error"
        title-tag="h2"
        title="Nie udało się wczytać przeglądu dnia"
        :retrying="overviewLoading === 'retry'"
        @retry="retryOverview"
      >
        Serwer nie odpowiedział.
      </ErrorState>
    </div>
    <div v-else-if="emptyDay && shownOverview" class="state">
      <EmptyState title-tag="h2" icon="i-inbox" title="Brak postów z tego dnia">
        Żaden oceniony post nie pochodzi z {{ formatDay(shownOverview.day) }}.
        <template v-if="shownOverview.earlierDay" #action>
          <AppButton @click="showEarlierDay(shownOverview.earlierDay)">Pokaż ostatni dzień z danymi</AppButton>
        </template>
      </EmptyState>
    </div>
    <div v-else-if="emptyScope" class="state">
      <EmptyState title-tag="h2" icon="i-inbox" title="Brak postów inwestycyjnych">
        Pozostałe posty z tego dnia są w zakresie „Wszystkie”.
        <template #action>
          <AppButton @click="showAll">Pokaż wszystkie</AppButton>
        </template>
      </EmptyState>
    </div>
    <template v-else>
      <dl class="figures" :aria-busy="overviewLoading !== null ? 'true' : undefined">
        <FigureTile
          label="Posty"
          :value="figures.posts.value"
          :sub="figures.posts.sub"
          :loading="overviewSkeleton"
        />
        <FigureTile
          label="Cele ze stanowiskiem"
          :value="figures.targets.value"
          :sub="figures.targets.sub"
          :loading="overviewSkeleton"
        />
        <FigureTile
          label="Wzrostowe"
          tone="bullish"
          :value="figures.bullish.value"
          :sub="figures.bullish.sub"
          :loading="overviewSkeleton"
        />
        <FigureTile
          label="Spadkowe"
          tone="bearish"
          :value="figures.bearish.value"
          :sub="figures.bearish.sub"
          :loading="overviewSkeleton"
        />
        <FigureTile
          label="Pozostałe"
          tone="other"
          :value="figures.other.value"
          :sub="figures.other.sub"
          :loading="overviewSkeleton"
        />
      </dl>
      <section
        class="section"
        aria-labelledby="top-title"
        :aria-busy="overviewLoading !== null ? 'true' : undefined"
      >
        <h2 id="top-title" class="section-title">Najczęściej omawiane</h2>
        <p class="note">
          Trzy cele z największą liczbą postów; przy równej liczbie decyduje nazwa. Pod każdym najnowsze posty.
        </p>
        <LoadingState v-if="overviewSkeleton" class="section-body" shape="lines" :count="3" />
        <div v-else-if="shownOverview && shownOverview.top.length > 0" class="topics">
          <DayTargetCard
            v-for="item in shownOverview.top"
            :key="item.key"
            :ref="(card) => setTopCard(item.key, card)"
            :target="item"
            :to="cardOf(item.key)"
            :post-to="postOf(item.key)"
            @open="onTopOpen(item.key)"
          />
        </div>
        <p v-else-if="shownOverview" class="section-body none">Żaden oceniony post z tego dnia nie wskazuje celu.</p>
      </section>
    </template>

    <section
      v-if="!emptyState"
      class="section"
      aria-labelledby="all-title"
      :aria-busy="tableLoading !== null ? 'true' : undefined"
    >
      <h2 id="all-title" ref="table-heading" class="section-title" tabindex="-1">Wszystkie cele dnia</h2>
      <p class="note">
        Stanowiska autorów wobec celu w postach z tego dnia. Nazwa celu to tekst z posta, więc odmiany są osobno.
      </p>
      <div class="section-body">
        <ErrorState
          v-if="showTableError"
          ref="table-error"
          title="Nie udało się wczytać celów dnia"
          :retrying="tableLoading !== null"
          @retry="retryTable"
        >
          Serwer nie odpowiedział.
        </ErrorState>
        <LoadingState v-else-if="showTableSkeleton" shape="rows" />
        <EmptyState v-else-if="table && table.result.total === 0" icon="i-inbox" title="Brak celów z tego dnia">
          Żaden oceniony post z tego dnia nie wskazuje celu.
        </EmptyState>
        <!-- An old link past the last page: the API answers with no items and the real total. -->
        <EmptyState
          v-else-if="table && table.result.items.length === 0"
          icon="i-inbox"
          :title="`Nie ma strony ${table.query.page + 1}`"
        >
          Cele dnia kończą się na stronie {{ pages }}.
          <template #action>
            <AppButton @click="goTo(pages - 1)">Przejdź do strony {{ pages }}</AppButton>
          </template>
        </EmptyState>
        <template v-else-if="table">
          <DataTable :caption="caption">
            <thead>
              <tr>
                <th scope="col">Cel</th>
                <th scope="col" class="num">Posty</th>
                <th scope="col" class="share">Udział</th>
                <th scope="col" class="num">Wzrostowe</th>
                <th scope="col" class="num">Spadkowe</th>
                <th scope="col" class="num">Pozostałe</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in table.result.items" :key="item.key" :class="{ 'is-selected': item.key === openKey }">
                <th scope="row" class="name">
                  <RouterLink
                    :ref="(link) => setRow(item.key, link)"
                    :to="cardOf(item.key)"
                    :aria-current="item.key === openKey ? 'true' : undefined"
                    @click="onRowClick(item.key)"
                    >{{ item.name }}</RouterLink
                  >
                  {{ ' ' }}
                  <span class="kind">{{ label('targetKind', item.kind) }}</span>
                </th>
                <td class="num">{{ formatCount(item.posts) }}</td>
                <td class="share">
                  <ProportionBar :bullish="item.bullish" :bearish="item.bearish" :other="item.other" :target="item.name" />
                </td>
                <td class="num" :class="item.bullish > 0 ? 'strong' : 'zero'">{{ formatCount(item.bullish) }}</td>
                <td class="num" :class="item.bearish > 0 ? 'strong' : 'zero'">{{ formatCount(item.bearish) }}</td>
                <td class="num" :class="{ zero: item.other === 0 }">{{ formatCount(item.other) }}</td>
              </tr>
            </tbody>
          </DataTable>
          <PagerNav
            class="pager"
            labels="order"
            :page="table.query.page"
            :pages="pages"
            :busy="pagerBusy"
            @previous="goTo(table.query.page - 1)"
            @next="goTo(table.query.page + 1)"
          />
        </template>
      </div>
    </section>
    <!-- A target's card opened from the overview, in a panel over it (views/TargetPanel.vue), with the rows of the
         table's page on screen. -->
    <RouterView
      :items="panelItems"
      :position="position"
      :stepping="stepping"
      :step-error="stepError"
      @closed="onPanelClosed"
      @step="step"
    />
  </section>
</template>

<style scoped>
/* The page's width is the wide column's (router meta). */

/* The day's buttons and field in one row, the field's error under them. */
.day-pick {
  display: grid;
  min-width: 0;
}

.day-nav {
  display: flex;
  align-items: center;
  gap: var(--space-1);
}

.day-field {
  width: 10.5rem;
  min-width: 0;
}

.day-error {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin: var(--space-1) 0 0;
  color: var(--destructive);
  font-size: var(--font-size-xs);
  font-weight: var(--weight-medium);
}

.day-error .app-icon {
  --icon-size: 0.9375rem;
}

/* The five numbers of the day side by side; below 900 px two by two, the posts across the row. */
.figures {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin: var(--space-6) 0 0;
}

.state {
  margin-top: var(--space-6);
}

.section {
  margin-top: var(--space-8);
}

.section-title {
  margin: 0;
  font-size: var(--font-size-4xl);
}

.note {
  margin: var(--space-1) 0 0;
  color: var(--text-muted);
  font-size: var(--font-size-sm);
}

.section-body {
  margin-top: var(--space-4);
}

.none {
  color: var(--text-muted);
}

/* The three most discussed targets side by side; below 900 px one under another. */
.topics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-4);
  margin-top: var(--space-4);
}

/* A target's name is set as the design's title of a topic, its kind beside it in the interface's type. */
.name {
  font-family: var(--font-display);
  font-size: var(--font-size-2xl);
  font-weight: var(--weight-medium);
}

.name a {
  color: var(--text-h);
  text-decoration-color: var(--border);
  text-underline-offset: 0.16em;
}

.kind {
  color: var(--text-muted);
  font-family: var(--font-ui);
  font-size: var(--font-size-xs);
  font-weight: var(--weight-regular);
}

/* A stance with posts stands out from the other counts (the bar beside it gives it its colour). */
td.num.strong {
  font-weight: var(--weight-semibold);
}

.share {
  width: 30%;
}

.pager {
  margin-top: var(--space-5);
}

@media (max-width: 899px) {
  .figures {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .figures > :first-child {
    grid-column: 1 / -1;
  }

  .topics {
    grid-template-columns: minmax(0, 1fr);
  }

  /* The numbers stand beside the name and the share's bar is left out, as in the design. */
  .share {
    display: none;
  }
}
</style>
