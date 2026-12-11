<script setup lang="ts">
// The catalogue of targets (S-57, ui-design.md „Cele”, the prototype screens/targets.html): every target named in the
// posts of a period, with its count of posts and the share of the stances on it. The period, the scope, the name
// searched for, the order and the page live in the address (targetsQuery.ts), so a refresh, a link and back/forward
// keep them. As on the list of posts (FeedView): an answer overtaken by a later request is dropped, the table, its
// counts and its pager are read from the answer on screen (`shown`), never from the address, and the heading takes
// the focus once a new list of the view's own controls is there. A target's name opens its card (S-58) in a panel over
// the catalogue (`/targets/<key>`, the child route, views/TargetPanel.vue), with the catalogue's keys kept: the
// catalogue stays mounted under it, its open row marked, and neither scrolls nor takes the focus while the panel is
// open; the focus comes back to the row's name when the panel closes. The panel's steps go through the catalogue's
// order, across the edge of its page too, as a post's panel goes through the list of posts (FeedView).
import { type ComponentPublicInstance, computed, nextTick, onBeforeUnmount, ref, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { PostScope, ScopeCounts } from '../api/posts'
import { TARGETS_PAGE_SIZE, type TargetOrder, type TargetPage, type TargetPeriod, fetchTargets } from '../api/targets'
import AppButton from '../components/AppButton.vue'
import DataTable from '../components/DataTable.vue'
import EmptyState from '../components/EmptyState.vue'
import ErrorState from '../components/ErrorState.vue'
import LoadingState from '../components/LoadingState.vue'
import OptionGroup, { type GroupOption } from '../components/OptionGroup.vue'
import PageHeader from '../components/PageHeader.vue'
import PagerNav from '../components/PagerNav.vue'
import type { PostPosition, StepDirection } from '../components/PostPanelBar.vue'
import ProportionBar from '../components/ProportionBar.vue'
import ScopeSwitch from '../components/ScopeSwitch.vue'
import { MAX_QUERY_LENGTH, normalizeQuery } from '../feedFilter'
import { PERIOD_NAME, PERIOD_SINCE, formatCount, formatDate, label, plural } from '../labels'
import { isTargetsScreen } from '../router/screens'
import {
  TARGET_ORDERS,
  TARGET_PERIODS,
  type TargetsQuery,
  sameTargetsList,
  targetsFromQuery,
  targetsToQuery,
  withTargets,
} from '../targetsQuery'

const route = useRoute()
const router = useRouter()
const header = useTemplateRef<InstanceType<typeof PageHeader>>('header')
const errorState = useTemplateRef<InstanceType<typeof ErrorState>>('error-state')

/** How long the name may rest before it goes into the address (and the catalogue is asked again). */
const TYPING_PAUSE_MS = 300

/** The longest period: the empty catalogue of a shorter one leads to it. */
const LONGEST_PERIOD: TargetPeriod = '30d'

const PERIOD_OPTIONS: readonly GroupOption<TargetPeriod>[] = TARGET_PERIODS.map((value) => ({
  value,
  label: label('targetPeriod', value),
}))

/** The catalogue in the address; unknown values are the defaults. */
const query = computed(() => targetsFromQuery(route.query))

/** The page on screen: what was asked for, with its answer. */
const shown = ref<{ query: TargetsQuery; result: TargetPage } | null>(null)

/**
 * How a load replaces what is on screen:
 * - `fresh`: the first entry, another period or order, or nothing on screen to keep: a skeleton;
 * - `keep`: another scope or name with a result on screen: it stays (the rows are the same in both scopes, and a name
 *   typed letter by letter does not blink), the area is busy;
 * - `page`: a page change with the table on screen: it stays, the pager's button towards the page is busy;
 * - `retry`: "Spróbuj ponownie": the error stays, its button busy, until the answer.
 */
type LoadKind = 'fresh' | 'keep' | 'page' | 'retry'

/**
 * Where the view goes once the load ends:
 * - `top`: a page change: to the top and the focus to the heading (never at the click, which would hide the busy
 *   button);
 * - `heading`: another period, scope or order, or an empty result's own button gone: the focus to the heading;
 * - `retry`: the heading after a success, "Spróbuj ponownie" again after another failure;
 * - `none`: the first entry and the name typed: the focus stays in the field, the status line says the count.
 */
type After = 'top' | 'heading' | 'retry' | 'none'

/** The load in progress, its page and kind; null when none is. */
const loading = ref<{ page: number; kind: LoadKind } | null>(null)
/** The last load ended failed; its error stays on screen during a retry. */
const failed = ref(false)
/** The number of the latest load; the answer or error of any earlier one is dropped. */
let latestLoad = 0

const pages = computed(() => (shown.value ? Math.max(1, Math.ceil(shown.value.result.total / TARGETS_PAGE_SIZE)) : 1))

/** The answer on screen counts the targets of the period and name in the address (not of another list loading). */
const shownCountsCurrent = computed(
  () =>
    shown.value !== null &&
    shown.value.query.period === query.value.period &&
    (shown.value.query.q ?? '') === (query.value.q ?? ''),
)

/**
 * The counts of the scope switch: the answer's on screen while it is of the period and name in the address. They do
 * not depend on the scope, the order or the page, so they stay while another one loads; the first entry, another period
 * or name loading, and an error with no answer for them have none, and the switch is disabled.
 */
const scopeCounts = computed<ScopeCounts | null>(() =>
  shownCountsCurrent.value && shown.value ? shown.value.result.scopeCounts : null,
)

/** „11 celów w postach z ostatnich 30 dni”, from the answer on screen while it counts the address's period and name. */
const subtitle = computed(() => {
  if (failed.value || !shownCountsCurrent.value || !shown.value) return undefined
  const { total, period } = shown.value.result
  return `${formatCount(total)} ${plural(total, 'cel', 'cele', 'celów')} w postach z ${PERIOD_SINCE[period]}`
})

/** The period's days as the design writes a range: „13.10–19.10.2026”, or one day „19.10.2026”. */
function periodDays(from: string, to: string): string {
  const [first, last] = [formatDate(from), formatDate(to)]
  if (first === last) return last
  return from.slice(0, 4) === to.slice(0, 4) ? `${first.replace(/\.\d{4}$/, '')}–${last}` : `${first}–${last}`
}

const caption = computed(() => {
  if (!shown.value) return 'Cele z liczbą postów i udziałem stanowisk'
  const { period, from, to } = shown.value.result
  return `Cele z liczbą postów i udziałem stanowisk, ${PERIOD_NAME[period]} (${periodDays(from, to)})`
})

/** The rows with their pager are on screen, so a page change can leave them there. */
const listOnScreen = computed(() => !failed.value && shown.value !== null && shown.value.result.items.length > 0)
/** Some answer is on screen (the table or an empty state), so another scope or name can leave it there. */
const resultOnScreen = computed(() => !failed.value && shown.value !== null)

/** The error stays during its own retry; any other load replaces it. */
const showError = computed(() => failed.value && (loading.value === null || loading.value.kind === 'retry'))
/** The skeleton: a load whose answer replaces what is on screen. */
const showSkeleton = computed(() => loading.value !== null && loading.value.kind === 'fresh')

/** The answer on screen has no target for its name. */
const noMatch = computed(
  () => shown.value !== null && shown.value.result.total === 0 && shown.value.query.q !== undefined,
)

/** The pager's button towards the page being loaded, while the table stays. */
const pagerBusy = computed<'previous' | 'next' | null>(() => {
  if (loading.value?.kind !== 'page' || !shown.value) return null
  return loading.value.page > shown.value.query.page ? 'next' : 'previous'
})

/** The count for a screen reader, announced by its status region; empty while a new list loads and after an error. */
const resultText = computed(() => {
  if (failed.value || !shown.value || showSkeleton.value) return ''
  const { total } = shown.value.result
  if (shown.value.query.q === undefined) return total > 0 ? `Cele: ${total}` : ''
  return total > 0 ? `Pasujące cele: ${total}` : 'Żaden cel nie pasuje do nazwy.'
})

/** What the button of the order says: the order on screen in the address. */
const orderText = computed(() => `Kolejność: ${label('targetOrder', query.value.order)}`)

/** A target's card over the catalogue, with the catalogue's keys: closing it leaves the catalogue as it was. */
function cardOf(key: string) {
  return { name: 'target', params: { name: key }, query: route.query }
}

// --- a target's card over the catalogue ---------------------------------------------------------
/** The rows of the page on screen, for the card over the catalogue (its child route); none while none are shown. */
const panelItems = computed(() => (listOnScreen.value && shown.value ? shown.value.result.items : []))

/** The key of the target whose card is open over the catalogue, if any: its row is the selected one. */
const openKey = computed(() =>
  route.name === 'target' && typeof route.params.name === 'string' ? route.params.name : null,
)

/**
 * A card is open over the catalogue: a page that ends loading under it (another scope from the card's switch, a step's
 * page) neither scrolls nor takes the focus, which the panel holds over the inert catalogue.
 */
function panelOpen(): boolean {
  return openKey.value !== null
}

/**
 * The open target's place in the whole catalogue, from the page on screen; null when it is not on that page (a link to
 * a target off it), with no table on screen, and while another list loads (its rows would not be the catalogue's).
 */
const position = computed<PostPosition | null>(() => {
  if (!listOnScreen.value || !shown.value || loading.value?.kind === 'fresh' || openKey.value === null) return null
  const { query: shownQuery, result } = shown.value
  const index = result.items.findIndex((item) => item.key === openKey.value)
  if (index < 0) return null
  return {
    number: shownQuery.page * TARGETS_PAGE_SIZE + index + 1,
    total: result.total,
    hasPrevious: index > 0 || shownQuery.page > 0,
    hasNext: index < result.items.length - 1 || shownQuery.page < pages.value - 1,
  }
})

/**
 * A step of the card across the edge of the page on screen: the address already has the target with the neighbouring
 * page (`page`), which loads as any page change does (the table stays); once it is on screen the address moves to its
 * first target (`next`) or its last one (`previous`). Any other navigation meanwhile drops it.
 */
let crossing: { direction: StepDirection; key: string; page: number; list: TargetsQuery } | null = null
/** The step whose page is loading: both steps are off, the pressed one busy. */
const stepping = ref<StepDirection | null>(null)
/** A step whose page failed, with the address it put back; it goes as soon as the address changes. */
const stepFailure = ref<{ direction: StepDirection; path: string } | null>(null)
const stepError = computed(() =>
  stepFailure.value !== null && stepFailure.value.path === route.fullPath ? stepFailure.value.direction : null,
)

/** The address still is the one the crossing step went to: its target, its page and its list. */
function crossingCurrent(step: NonNullable<typeof crossing>): boolean {
  return openKey.value === step.key && query.value.page === step.page && sameTargetsList(query.value, step.list)
}

/** The catalogue's query (its keys, and any other) with the given page. */
function queryWithPage(target: number) {
  return { ...route.query, page: target > 0 ? String(target) : undefined }
}

/**
 * The previous or the next target of the catalogue. On the page on screen the address moves to it at once, from that
 * page (not from the address: a page may be loading under the panel); past the page's edge the neighbouring page loads
 * first. Ignored while a step is under way or at an end of the catalogue. `replace`: "back" and "Zamknij cel" still
 * close the panel.
 */
function step(direction: StepDirection): void {
  const at = position.value
  if (stepping.value !== null || !at || !shown.value) return
  if (direction === 'previous' ? !at.hasPrevious : !at.hasNext) return
  stepFailure.value = null
  const { query: shownQuery, result } = shown.value
  const index = result.items.findIndex((item) => item.key === openKey.value)
  const neighbour = result.items[direction === 'next' ? index + 1 : index - 1]
  if (neighbour) {
    void router.replace({ name: 'target', params: { name: neighbour.key }, query: queryWithPage(shownQuery.page) })
    return
  }
  const target = direction === 'next' ? shownQuery.page + 1 : shownQuery.page - 1
  crossing = { direction, key: openKey.value!, page: target, list: query.value }
  stepping.value = direction
  void router.replace({ name: 'target', params: { name: crossing.key }, query: queryWithPage(target) })
}

/**
 * The crossing step's page is on screen: the address moves to the target next to the one the step started from. The
 * catalogue may have changed since the page on screen was read (the nightly run, or a period ending at another
 * yesterday), so that target may be on the new page too; when it is not, the step goes to the page's first target
 * (`next`) or its last one (`previous`). When there is none to go to the panel stays on its target. `stepping` ends only
 * after the address has moved, so the panel tells a step that stayed from one that moved. False when there was none.
 */
function completeCrossing(): boolean {
  const step = crossing
  if (step === null || !crossingCurrent(step) || shown.value?.query.page !== step.page) return false
  crossing = null
  const items = shown.value.result.items
  const from = items.findIndex((item) => item.key === step.key)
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
  void router.replace({ name: 'target', params: { name: target.key }, query: route.query }).finally(() => {
    stepping.value = null
  })
  return true
}

/** Set while a failed step puts the page on screen back into the address: there is nothing to load. */
let restoringStep = false

/**
 * The crossing step's page failed: the table and the card stay, the address goes back to the page on screen, and the
 * panel says so. False when there was no such step.
 */
async function failCrossing(): Promise<boolean> {
  const step = crossing
  if (step === null || !crossingCurrent(step) || !shown.value) return false
  crossing = null
  loading.value = null
  const back = router.resolve({ name: 'target', params: { name: step.key }, query: queryWithPage(shown.value.query.page) })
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

// Another navigation during a crossing step (closing, "back", another target) drops it; a step's error goes with its
// address.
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

/** The names of the rows on screen by their target's key, for the focus to come back to one when its card closes. */
const rows = new Map<string, HTMLElement>()

function setRow(key: string, link: Element | ComponentPublicInstance | null): void {
  const element = link && '$el' in link ? (link.$el as HTMLElement) : null
  if (element) rows.set(key, element)
  else rows.delete(key)
}

/** Set while the view goes: the panel over it goes with it, and nothing is left to take the focus. */
let leaving = false

/**
 * The card of a target is gone (closed, or "back"): the focus goes back to that target's name in its row, or to the
 * heading when the target is not on this page. Once the panel has left the page, so the catalogue is no longer inert.
 */
function onPanelClosed(key: string): void {
  void nextTick(() => {
    if (leaving) return
    const row = rows.get(key)
    if (row) row.focus()
    else header.value?.focus()
  })
}

async function load(target: TargetsQuery, kind: LoadKind, after: After): Promise<void> {
  const id = ++latestLoad
  loading.value = { page: target.page, kind }
  // A retry keeps its error until the answer; any other load replaces it.
  if (kind !== 'retry') failed.value = false
  try {
    const result = await fetchTargets(target.period, target.scope, target.q ?? '', target.order, target.page)
    if (id !== latestLoad) return
    shown.value = { query: target, result }
    failed.value = false
    loading.value = null
    // The card's new rows first, so the target the step comes to is one of them.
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
      // The control or button that started this load may be gone with the result it stood in.
      header.value?.focus()
    } else if (after === 'retry') {
      errorState.value?.focus()
    }
  }
}

// --- the name typed --------------------------------------------------------------------------
/** The field's text: it goes into the address once typing rests, and follows the address when that changes. */
const text = ref(query.value.q ?? '')
/** The pause after the last key, before the name goes into the address; undefined when none is pending. */
let typing: ReturnType<typeof setTimeout> | undefined

function cancelTyping(): void {
  clearTimeout(typing)
  typing = undefined
}

function onInput(event: Event): void {
  text.value = (event.target as HTMLInputElement).value
  cancelTyping()
  typing = setTimeout(applyName, TYPING_PAUSE_MS)
}

/**
 * The name typed goes into the address, from the first page. `replace`: one history entry per name, not one per
 * pause; a name the API would read the same (white space at its ends) is no change.
 */
function applyName(): void {
  typing = undefined
  if (normalizeQuery(text.value) === query.value.q) return
  void router.replace({ query: targetsToQuery(withTargets(query.value, { q: text.value })) })
}

// Back/forward or a button changed the name in the address: the field follows, unless a name typed is still pending.
watch(
  () => query.value.q,
  (q) => {
    if (typing === undefined && normalizeQuery(text.value) !== q) text.value = q ?? ''
  },
)

// --- the view's own navigation -----------------------------------------------------------------
function push(change: Partial<TargetsQuery>): void {
  void router.push({ query: targetsToQuery(withTargets(query.value, change)) })
}

function changePeriod(period: TargetPeriod): void {
  push({ period })
}

function changeScope(scope: PostScope): void {
  push({ scope })
}

function toggleOrder(): void {
  const next: TargetOrder = TARGET_ORDERS.find((order) => order !== query.value.order) ?? query.value.order
  push({ order: next })
}

function goTo(target: number): void {
  push({ page: target })
}

/** The same catalogue again; the error stays with its busy button until the answer. */
function retry(): void {
  void load(query.value, 'retry', 'retry')
}

/** Set by an empty result's own button: it disappears while loading, so the heading takes the focus. */
let focusAfterClear = false

/** The empty result's „Wyczyść wyszukiwanie”: the name goes, the field too. */
function clearName(): void {
  cancelTyping()
  text.value = ''
  focusAfterClear = true
  push({ q: undefined })
}

/** The empty period's own button: the longest period. */
function showLongest(): void {
  changePeriod(LONGEST_PERIOD)
}

onBeforeUnmount(() => {
  leaving = true
  latestLoad++
  cancelTyping()
})

// The first entry neither scrolls nor takes the focus. A page change (pager, back/forward) goes to the top and focuses
// the heading once the page is there. Another period, scope or order is a new list from its first page: the heading
// takes the focus once it is there. A name typed leaves the focus in the field; the status line says the count.
watch(
  query,
  (next, previous) => {
    // Leaving the view for another page of the shell: its address is not the catalogue's (nor a card's over it).
    if (!isTargetsScreen(route)) return
    if (previous === undefined) {
      void load(next, 'fresh', 'none')
      return
    }
    const sameList = sameTargetsList(next, previous)
    if (sameList && next.page === previous.page) return
    // Back to the page on screen while another one loads ("Następne", then back), or after a step's page failed: that
    // load is dropped and nothing is fetched; the view goes to the top and the heading, unless a card is open over it.
    if (
      sameList &&
      (loading.value?.kind === 'page' || restoringStep) &&
      shown.value !== null &&
      sameTargetsList(shown.value.query, next) &&
      shown.value.query.page === next.page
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
    const nameOnly =
      !sameList &&
      next.period === previous.period &&
      next.scope === previous.scope &&
      next.order === previous.order
    const scopeOnly =
      !sameList &&
      next.period === previous.period &&
      (next.q ?? '') === (previous.q ?? '') &&
      next.order === previous.order
    let kind: LoadKind = 'fresh'
    if (sameList && listOnScreen.value) kind = 'page'
    else if ((nameOnly || scopeOnly) && resultOnScreen.value) kind = 'keep'
    const after: After = sameList ? 'top' : focusAfterClear || !nameOnly ? 'heading' : 'none'
    focusAfterClear = false
    void load(next, kind, after)
  },
  { immediate: true },
)
</script>

<template>
  <section aria-labelledby="targets-title">
    <PageHeader ref="header" class="head" title="Cele" heading-id="targets-title" :subtitle="subtitle">
      <!-- The scope and the period change the whole catalogue, so they stand by the title (PageHeader's tools). -->
      <template #tools>
        <ScopeSwitch :model-value="query.scope" :counts="scopeCounts" @update:model-value="changeScope" />
        <OptionGroup
          :model-value="query.period"
          :options="PERIOD_OPTIONS"
          label="Okres"
          @update:model-value="changePeriod"
        />
      </template>
    </PageHeader>
    <div class="toolbar">
      <!-- The field has the global look of style.css; the view only sets where it sits. -->
      <input
        class="search"
        type="search"
        aria-label="Szukaj celu"
        placeholder="Szukaj celu po nazwie"
        :maxlength="MAX_QUERY_LENGTH"
        :value="text"
        @input="onInput"
      />
      <!-- It switches between the two orders, it opens no menu: no aria-expanded. -->
      <AppButton icon="i-arrow-down-up" @click="toggleOrder">{{ orderText }}</AppButton>
    </div>
    <!-- In the document from the start, so a screen reader announces each new count. -->
    <p class="visually-hidden" role="status">{{ resultText }}</p>
    <div class="targets" :aria-busy="loading !== null ? 'true' : undefined">
      <ErrorState
        v-if="showError"
        ref="error-state"
        title-tag="h2"
        title="Nie udało się wczytać celów"
        :retrying="loading !== null"
        @retry="retry"
      >
        Serwer nie odpowiedział.
      </ErrorState>
      <LoadingState v-else-if="showSkeleton" shape="rows" />
      <EmptyState v-else-if="noMatch" title-tag="h2" icon="i-search" title="Brak celów o tej nazwie">
        Zmień nazwę albo wyczyść wyszukiwanie, żeby zobaczyć wszystkie cele.
        <template #action>
          <AppButton @click="clearName">Wyczyść wyszukiwanie</AppButton>
        </template>
      </EmptyState>
      <EmptyState
        v-else-if="shown && shown.result.total === 0"
        title-tag="h2"
        icon="i-inbox"
        title="Brak celów w tym okresie"
      >
        Żaden oceniony post z {{ PERIOD_SINCE[shown.result.period] }} nie wskazuje celu.
        <template v-if="shown.result.period !== LONGEST_PERIOD" #action>
          <AppButton @click="showLongest">Pokaż {{ label('targetPeriod', LONGEST_PERIOD) }}</AppButton>
        </template>
      </EmptyState>
      <!-- An old link past the last page: the API answers with no items and the real total. -->
      <EmptyState
        v-else-if="shown && shown.result.items.length === 0"
        title-tag="h2"
        icon="i-inbox"
        :title="`Nie ma strony ${shown.query.page + 1}`"
      >
        Cele kończą się na stronie {{ pages }}.
        <template #action>
          <AppButton @click="goTo(pages - 1)">Przejdź do strony {{ pages }}</AppButton>
        </template>
      </EmptyState>
      <template v-else-if="shown">
        <DataTable :caption="caption">
          <thead>
            <tr>
              <th scope="col">Cel</th>
              <th scope="col" class="num">Posty</th>
              <th scope="col" class="num">Wzrostowe</th>
              <th scope="col" class="num">Spadkowe</th>
              <th scope="col" class="num">Pozostałe</th>
              <th scope="col" class="share">Udział</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in shown.result.items" :key="item.key" :class="{ 'is-selected': item.key === openKey }">
              <th scope="row" class="name">
                <RouterLink
                  :ref="(link) => setRow(item.key, link)"
                  :to="cardOf(item.key)"
                  :aria-current="item.key === openKey ? 'true' : undefined"
                  >{{ item.name }}</RouterLink
                >
                {{ ' ' }}
                <span class="kind">{{ label('targetKind', item.kind) }}</span>
              </th>
              <td class="num">{{ formatCount(item.posts) }}</td>
              <td class="num" :class="item.bullish > 0 ? 'strong' : 'zero'">{{ formatCount(item.bullish) }}</td>
              <td class="num" :class="item.bearish > 0 ? 'strong' : 'zero'">{{ formatCount(item.bearish) }}</td>
              <td class="num" :class="{ zero: item.other === 0 }">{{ formatCount(item.other) }}</td>
              <td class="share">
                <ProportionBar :bullish="item.bullish" :bearish="item.bearish" :other="item.other" :target="item.name" />
              </td>
            </tr>
          </tbody>
        </DataTable>
        <p class="note">Pozostałe to stanowiska neutralne, mieszane, niejasne i posty bez stanowiska wobec celu.</p>
        <PagerNav
          class="pager"
          labels="order"
          :page="shown.query.page"
          :pages="pages"
          :busy="pagerBusy"
          @previous="goTo(shown.query.page - 1)"
          @next="goTo(shown.query.page + 1)"
        />
      </template>
    </div>
    <!-- A target's card opened from the catalogue, in a panel over it (views/TargetPanel.vue), with the rows of the page
         on screen. -->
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
/* The page's width is the wide column's (router meta). The field and the order stand in one row under the title. */
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-top: var(--space-5);
}

/* Where the field sits: the rest of the row, never wider than the column. */
.search {
  flex: 1 1 16rem;
  min-width: 0;
}

/* The catalogue stands apart from the row above it (the status line over it is only for a screen reader). */
.targets {
  margin-top: var(--space-6);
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
  width: 34%;
}

.note {
  margin: var(--space-3) 0 0;
  color: var(--text-muted);
  font-size: var(--font-size-sm);
}

.pager {
  margin-top: var(--space-5);
}

/* Below 900 px the numbers stand beside the name and the share's bar is left out, as in the design. */
@media (max-width: 899px) {
  .share {
    display: none;
  }
}
</style>
