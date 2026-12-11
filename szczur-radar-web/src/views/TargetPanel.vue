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
import { type TargetCard, type TargetItem, fetchTargetCard } from '../api/targets'
import ErrorState from '../components/ErrorState.vue'
import LoadingState from '../components/LoadingState.vue'
import type { PostPosition, StepDirection } from '../components/PostPanelBar.vue'
import SidePanel from '../components/SidePanel.vue'
import TargetCardContent from '../components/TargetCardContent.vue'
import TargetPanelBar from '../components/TargetPanelBar.vue'
import { scopeToQuery } from '../feedFilter'
import { targetsFromQuery } from '../targetsQuery'

const props = withDefaults(
  defineProps<{
    /** The rows of the catalogue's page on screen; empty while it loads or after its error. */
    items?: TargetItem[]
    /** The target's place in the catalogue on screen; null when it is not on that page (or with no catalogue). */
    position?: PostPosition | null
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

/** `loading`: no card to show yet; `failed`: the last request failed; `loaded`: the card is on screen. */
type LoadState = 'loading' | 'failed' | 'loaded'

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

/** The step asked for by the bar whose target has not come yet: the next opening comes from it. */
let pendingStep: StepDirection | null = null
/** A step's target that opened while its step was still under way (its buttons off): the focus waits for its end. */
let arrivedStep: StepDirection | null = null
/** What the status region says: empty until a step, then the place and name of the target it came to. */
const announcement = ref('')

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
  const stepped = pendingStep
  pendingStep = null
  arrivedStep = null
  announcement.value = ''
  card.value = null
  void load(keyToOpen)
  void nextTick(() => {
    if (openedKey.value !== keyToOpen) return
    if (stepped === null) {
      panel.value?.focus()
      return
    }
    if (props.stepping !== null) arrivedStep = stepped
    else settleStep(stepped)
  })
}

/** A step has ended on the target shown: the focus on the pressed button (the name once it is off), and the announcement. */
function settleStep(direction: StepDirection): void {
  if (!bar.value?.focusStep(direction)) panel.value?.focus()
  if (props.position) announcement.value = `Cel ${props.position.number} z ${props.position.total}: ${name.value}`
}

/** The bar's step: TargetsView changes the address, and the target it comes to opens as a step's. */
function step(direction: StepDirection): void {
  pendingStep = direction
  emit('step', direction)
}

// The end of a step that crossed the page's edge (TargetsView ends it once the address has moved): the target it came
// to takes its focus now that the buttons are on again; a step that found no target to go to stays on the target shown,
// and the pressed button gets its focus back, as after a failed step (its error is already there).
watch(
  () => props.stepping,
  (now) => {
    if (now !== null) return
    const failed = props.stepError
    if (failed !== null) {
      pendingStep = null
      void nextTick(() => bar.value?.focusStep(failed))
    } else if (arrivedStep !== null) {
      const direction = arrivedStep
      arrivedStep = null
      void nextTick(() => settleStep(direction))
    } else if (pendingStep !== null && key.value === openedKey.value) {
      const direction = pendingStep
      pendingStep = null
      void nextTick(() => settleStep(direction))
    }
  },
)

// A step whose page failed: the panel stays on its target, and the focus goes back to the pressed button (it was busy,
// so off, and lost the focus) once the step has ended (above, when the error comes first).
watch(
  () => props.stepError,
  (direction) => {
    if (direction === null) return
    pendingStep = null
    if (props.stepping === null) void nextTick(() => bar.value?.focusStep(direction))
  },
)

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
    retrying.value = false
    refreshing.value = false
    if (!retry) return
    await nextTick()
    if (current === latestLoad) panel.value?.focus()
  } catch {
    if (current !== latestLoad) return
    card.value = null
    state.value = 'failed'
    retrying.value = false
    refreshing.value = false
    if (!keep && !retry) return
    await nextTick()
    if (current !== latestLoad) return
    if (retry) errorState.value?.focus()
    else panel.value?.focus()
  }
}

function retry(): void {
  if (openedKey.value !== null) void load(openedKey.value, { retry: true })
}

/** Another scope of the posts on the target: into the address, as the catalogue's own switch, the page kept. */
function changeScope(scope: PostScope): void {
  if (openedKey.value === null) return
  void router.push({
    name: 'target',
    params: { name: openedKey.value },
    query: { ...route.query, scope: undefined, ...scopeToQuery(scope) },
  })
}

/**
 * A close under way: another request (a double click, Escape and the scrim) waits until its navigation has ended, or a
 * second `back()` would leave the catalogue for the entry before it.
 */
let closing = false
const stopAfterEach = router.afterEach(() => {
  closing = false
})

/** Back to the catalogue the card was opened from, at the same place; to the catalogue with the same query otherwise. */
function close(): void {
  if (closing) return
  closing = true
  const catalogue = router.resolve({ name: 'targets', query: route.query })
  const back = router.options.history.state.back
  if (typeof back === 'string') {
    const previous = router.resolve(back)
    if (previous.name === 'targets' && previous.fullPath === catalogue.fullPath) {
      router.back()
      return
    }
  }
  void router.replace(catalogue)
}

// Another target opens its card; another period or scope of the same target reads it again, keeping it on screen.
watch(
  [key, () => address.value.period, () => address.value.scope],
  ([next]) => {
    if (next === null) return
    if (next !== openedKey.value) open(next)
    else void load(next, { keep: state.value === 'loaded' })
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  stopAfterEach()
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
        @previous="step('previous')"
        @next="step('next')"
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
          v-else
          ref="error-state"
          title="Nie udało się wczytać celu"
          :retrying="retrying"
          @retry="retry"
        >
          Serwer nie odpowiedział.
        </ErrorState>
      </TargetCardContent>
    </div>
  </SidePanel>
</template>
