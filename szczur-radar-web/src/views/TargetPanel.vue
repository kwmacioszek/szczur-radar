<script setup lang="ts">
// The route of a target's card (`/targets/:name`, S-58), the catalogue's child: the card in a SidePanel over the
// catalogue, which stays mounted under it (TargetsView renders this with the rows of its page). The card is read from
// the API for the key in the address and the catalogue's period and scope (`fetchTargetCard`); the answer of an earlier
// request is dropped. Until it is there, and after its error, the card's heading is the target's name from the row of
// the catalogue's page, or the key when the row is not on it, so the dialog is always named by its target. Another
// scope (the card's switch, which writes it into the address) reads the card again and keeps it on screen meanwhile.
// Closing (its button, Escape, the scrim) goes back in history when the entry before is the same catalogue, so the
// catalogue stays where it was, and otherwise replaces the address with the catalogue's; the browser's "back" closes it
// as well. As it goes it tells TargetsView which target it showed (`closed`), and TargetsView puts the focus back on
// that target's row.
// The bar steps to the previous and the next target of the catalogue (`step`): TargetsView knows the target's place in
// the catalogue (`position`), changes the address, loads the neighbouring page when the step crosses one (`stepping`)
// and says when that failed (`stepError`). After a step the focus stays on the pressed button (on the target's name once
// that button is off, at an end of the catalogue) and a status region, empty until the first step, says
// "Cel N z M: name". The same choreography as a post's panel over the list (PostPanel).
import { computed, nextTick, onBeforeUnmount, ref, useId, useTemplateRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { PostScope } from '../api/posts'
import { ApiError } from '../api/client'
import { type TargetCard, type TargetItem, fetchTargetCard } from '../api/targets'
import EmptyState from '../components/EmptyState.vue'
import ErrorState from '../components/ErrorState.vue'
import LoadingState from '../components/LoadingState.vue'
import SidePanel from '../components/SidePanel.vue'
import TargetCardContent from '../components/TargetCardContent.vue'
import TargetPanelBar from '../components/TargetPanelBar.vue'
import { scopeToQuery } from '../feedFilter'
import { type PanelPosition, type StepDirection, usePanelClose, usePanelSteps } from '../panelSteps'
import { targetsFromQuery } from '../targetsQuery'

const props = withDefaults(
  defineProps<{
    /** The rows of the catalogue's page on screen; empty while it loads or after its error. */
    items?: TargetItem[]
    /** The target's place in the catalogue on screen; null when it is not on that page (or with no catalogue). */
    position?: PanelPosition | null
    /** The step whose neighbouring page of the catalogue is loading. */
    stepping?: StepDirection | null
    /** The step whose neighbouring page of the catalogue failed to load; the panel stays on its target. */
    stepError?: StepDirection | null
  }>(),
  { items: () => [], position: null, stepping: null, stepError: null },
)
const emit = defineEmits<{
  /** The card of this target is gone (closed, or the address left it): the catalogue takes the focus back. */
  closed: [key: string]
  /** The bar asks for the previous or the next target of the catalogue. */
  step: [direction: StepDirection]
}>()

const route = useRoute()
const router = useRouter()
const panel = useTemplateRef<InstanceType<typeof SidePanel>>('panel')
const bar = useTemplateRef<InstanceType<typeof TargetPanelBar>>('bar')
const errorState = useTemplateRef<InstanceType<typeof ErrorState>>('error-state')

const headingId = `${useId()}-title`

/**
 * `loading`: no card to show yet; `failed`: the last request failed; `missing`: a 400, a key that is no target's (empty
 * or too long once normalized), which no retry changes (as a post's panel says of a post that is not there); `loaded`:
 * the card is on screen.
 */
type LoadState = 'loading' | 'failed' | 'missing' | 'loaded'

const state = ref<LoadState>('loading')
/** A retry of the card is in progress: its error stays, with the button busy, until the answer. */
const retrying = ref(false)
/** The card of another scope of the same target is loading: the one on screen stays until it comes. */
const refreshing = ref(false)
const card = ref<TargetCard | null>(null)
/** The number of the latest request; the answer or error of any earlier one is dropped. */
let latestLoad = 0
/** The key of the target this panel opened last: the address has already left it when the panel goes. */
const openedKey = ref<string | null>(null)


/** The key in the address; null while the router leaves this route. */
const key = computed(() => (route.name === 'target' && typeof route.params.name === 'string' ? route.params.name : null))
/** The catalogue's period and scope in the address: the card counts the same posts. */
const address = computed(() => targetsFromQuery(route.query))

/** The target's row on the catalogue's page on screen, if it is there. */
const row = computed(() => props.items.find((item) => item.key === openedKey.value) ?? null)
/** The card's name; until it is there the row's, or the key. */
const name = computed(() => card.value?.name ?? row.value?.name ?? openedKey.value ?? '')
/** The bar's kind: the card's (null when no post of the period names it), or the row's until it is there. */
const kind = computed(() => (card.value ? card.value.kind : (row.value?.kind ?? null)))
const period = computed(() => card.value?.period ?? address.value.period)

/**
 * Another target: its card is read, its name heads the panel at once. An opening that is no step puts the focus on the
 * name; a step's target keeps it on the pressed button, or puts it on the name when that button is now off, and is
 * announced.
 */
function open(keyToOpen: string): void {
  openedKey.value = keyToOpen
  const stepped = steps.opening()
  card.value = null
  void load(keyToOpen)
  void nextTick(() => {
    if (openedKey.value === keyToOpen) steps.opened(stepped)
  })
}

/** The bar's steps through the catalogue (src/panelSteps.ts): TargetsView moves the address, this panel the focus. */
const steps = usePanelSteps({
  position: () => props.position,
  stepping: () => props.stepping,
  stepError: () => props.stepError,
  focusStep: (direction) => bar.value?.focusStep(direction) ?? false,
  focusPanel: () => panel.value?.focus(),
  announce: (position) => `Cel ${position.number} z ${position.total}: ${name.value}`,
  stayed: () => key.value === openedKey.value,
  emitStep: (direction) => emit('step', direction),
})
const { announcement } = steps

/**
 * The card of the target in the catalogue's period and scope of the address.
 * - `keep`: another scope of the card on screen: it stays, busy, and the focus stays on the switch; an error replaces
 *   it, and the focus goes to the name;
 * - `retry`: from the error's own button, whose error stays until the answer. The busy button loses the focus, so after
 *   the answer it goes to the name, or back to "Spróbuj ponownie" after another failure.
 */
async function load(keyToLoad: string, { keep = false, retry = false } = {}): Promise<void> {
  const current = ++latestLoad
  const { period: periodToLoad, scope } = address.value
  retrying.value = retry
  refreshing.value = keep
  if (!keep && !retry) state.value = 'loading'
  try {
    const result = await fetchTargetCard(keyToLoad, periodToLoad, scope)
    if (current !== latestLoad) return
    card.value = result
    state.value = 'loaded'
    canonicalize(keyToLoad, result.key)
    retrying.value = false
    refreshing.value = false
    if (!retry) return
    await nextTick()
    if (current === latestLoad) panel.value?.focus()
  } catch (error) {
    if (current !== latestLoad) return
    const missing = error instanceof ApiError && error.status === 400
    card.value = null
    state.value = missing ? 'missing' : 'failed'
    retrying.value = false
    refreshing.value = false
    if (!keep && !retry) return
    await nextTick()
    if (current !== latestLoad) return
    if (retry && !missing) errorState.value?.focus()
    else panel.value?.focus()
  }
}

function retry(): void {
  if (openedKey.value !== null) void load(openedKey.value, { retry: true })
}

/**
 * Another scope of the posts on the target: into the address, as the catalogue's own switch, the page kept. With
 * `replace`, as a step: the card stays one entry of the history, so "back" still closes it and "Zamknij cel" never
 * leaves an entry of the card behind the catalogue.
 */
function changeScope(scope: PostScope): void {
  if (openedKey.value === null) return
  void router.replace({
    name: 'target',
    params: { name: openedKey.value },
    query: { ...route.query, scope: undefined, ...scopeToQuery(scope) },
  })
}

/** Back to the catalogue the card was opened from, at the same place; to the catalogue with the same query otherwise. */
const close = usePanelClose(() => ({ name: 'targets', query: route.query }))

/**
 * An address whose key is not normalized (`/targets/ORLEN`, `/targets/%23orlen`, typed or from outside) gets the card's
 * own key, the catalogue's (`replace`), so the catalogue finds its row, its place and its steps; the card stays.
 */
function canonicalize(loaded: string, cardKey: string): void {
  if (cardKey === loaded || key.value !== loaded) return
  openedKey.value = cardKey
  void router.replace({ name: 'target', params: { name: cardKey }, query: route.query })
}

// Another target opens its card; another period or scope of the same target reads it again, keeping it on screen. The
// address moving to the normalized key of the card on screen (`canonicalize`) is neither.
watch(
  [key, () => address.value.period, () => address.value.scope],
  ([next, period, scope], previous) => {
    if (next === null) return
    if (next === openedKey.value && previous?.[1] === period && previous?.[2] === scope && previous?.[0] !== next) return
    if (next !== openedKey.value) open(next)
    else void load(next, { keep: state.value === 'loaded' })
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  latestLoad++
  if (openedKey.value !== null) emit('closed', openedKey.value)
})
</script>

<template>
  <SidePanel ref="panel" :labelledby="headingId" @close="close">
    <template #bar>
      <TargetPanelBar
        ref="bar"
        :kind="kind"
        :period="period"
        :position="position"
        :stepping="stepping"
        :step-error="stepError"
        @close="close"
        @previous="steps.step('previous')"
        @next="steps.step('next')"
      />
    </template>
    <!-- In the dialog from its opening and empty, so only a step is announced (an opening names the dialog itself). -->
    <p class="visually-hidden" role="status">{{ announcement }}</p>
    <div class="target-panel" :aria-busy="state === 'loading' || retrying || refreshing ? 'true' : undefined">
      <TargetCardContent
        :name="name"
        :heading-id="headingId"
        :card="state === 'loaded' ? card : null"
        :scope="address.scope"
        @update:scope="changeScope"
      >
        <LoadingState v-if="state === 'loading'" shape="lines" :count="4" />
        <ErrorState
          v-else-if="state === 'failed'"
          ref="error-state"
          title="Nie udało się wczytać celu"
          :retrying="retrying"
          @retry="retry"
        >
          Serwer nie odpowiedział.
        </ErrorState>
        <EmptyState v-else icon="i-inbox" title="Nie ma takiego celu">
          Adres nie wskazuje celu: jego nazwa jest pusta albo za długa.
        </EmptyState>
      </TargetCardContent>
    </div>
  </SidePanel>
</template>
