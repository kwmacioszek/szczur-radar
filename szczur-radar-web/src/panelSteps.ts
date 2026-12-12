// The one choreography of a panel over a list (a post over the list of posts, a target's card over the catalogue): the
// list's view (`useListSteps`) knows the open item's place and moves the address for a step, also across the edge of
// its page; the panel (`usePanelSteps`) puts the focus after a step and announces where it came; closing
// (`usePanelClose`) goes back in history to the same list, or replaces the address with it. Each view and panel gives
// its own routes, keys and words; the rules live here once.
import { type ComputedRef, type Ref, computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { type LocationQuery, type RouteLocationRaw, type RouteRecordNameGeneric, useRoute, useRouter } from 'vue-router'

/** A step through the list: to the item above (`previous`) or the one below (`next`). */
export type StepDirection = 'previous' | 'next'

/** The item's place in the whole list, from 1, and whether an item stands before and after it. */
export interface PanelPosition {
  number: number
  total: number
  hasPrevious: boolean
  hasNext: boolean
}

/** The page of the list on screen. */
export interface ShownPage<Item> {
  page: number
  items: Item[]
  total: number
}

export interface ListStepsOptions<Item, List> {
  /** The page on screen; null while none is. */
  shown: () => ShownPage<Item> | null
  /** The page on screen is this list's: false with no list on screen and while another list loads. */
  ready: () => boolean
  pageSize: number
  pages: () => number
  /** The id of the item open in the panel, from the address; null with no panel. */
  openId: () => string | null
  idOf: (item: Item) => string
  /** The panel's address for an item, with the list's query. */
  itemRoute: (id: string, query: LocationQuery) => RouteLocationRaw
  /** The list in the address (its filter, scope, …, without the page) and the page in the address. */
  list: () => List
  sameList: (a: List, b: List) => boolean
  page: () => number
  /** A crossing step's page failed: the view forgets that load. */
  dropLoad: () => void
}

export interface ListSteps {
  position: ComputedRef<PanelPosition | null>
  /** The step whose page is loading: both steps are off, the pressed one busy. */
  stepping: Ref<StepDirection | null>
  /** The step whose page failed, while the address is the one it put back. */
  stepError: ComputedRef<StepDirection | null>
  step(direction: StepDirection): void
  /** After a page is on screen: ends a crossing step that waited for it; false when there was none. */
  completeCrossing(): boolean
  /** After a page failed: ends a crossing step that waited for it, the address back; false when there was none. */
  failCrossing(): Promise<boolean>
  /** A failed step is putting the page on screen back into the address: there is nothing to load. */
  restoring(): boolean
}

/**
 * The steps of a panel over a list, on the list's side. On the page on screen the address moves to the neighbour at
 * once, from that page (not from the address: a page may be loading under the panel); past the page's edge the address
 * gets the neighbouring page with the same item, which loads as any page change does (the list stays), and once it is
 * on screen the address moves to the item next to the one the step started from — or, when the list changed meanwhile
 * (the nightly run) and that item is not there, to the page's first item (`next`) or its last one (`previous`); with
 * none to go to the panel stays. `stepping` ends only after the address has moved, so the panel tells a step that
 * stayed from one that moved. Any other navigation during a crossing drops it. Every move is a `replace`: "back" and
 * the panel's close still close it.
 */
export function useListSteps<Item, List>(options: ListStepsOptions<Item, List>): ListSteps {
  const route = useRoute()
  const router = useRouter()

  let crossing: { direction: StepDirection; id: string; page: number; list: List } | null = null
  const stepping = ref<StepDirection | null>(null)
  const stepFailure = ref<{ direction: StepDirection; path: string } | null>(null)
  const stepError = computed(() =>
    stepFailure.value !== null && stepFailure.value.path === route.fullPath ? stepFailure.value.direction : null,
  )
  let restoringStep = false

  const position = computed<PanelPosition | null>(() => {
    // Whether the page is this list's first: after a failed load the page is in no state to read.
    if (!options.ready()) return null
    const shown = options.shown()
    const open = options.openId()
    if (!shown || open === null) return null
    const index = shown.items.findIndex((item) => options.idOf(item) === open)
    if (index < 0) return null
    return {
      number: shown.page * options.pageSize + index + 1,
      total: shown.total,
      hasPrevious: index > 0 || shown.page > 0,
      hasNext: index < shown.items.length - 1 || shown.page < options.pages() - 1,
    }
  })

  /** The address still is the one the crossing step went to: its item, its page and its list. */
  function crossingCurrent(step: NonNullable<typeof crossing>): boolean {
    return (
      options.openId() === step.id && options.page() === step.page && options.sameList(options.list(), step.list)
    )
  }

  /** The list's query (its keys, and any other) with the given page. */
  function queryWithPage(target: number): LocationQuery {
    return { ...route.query, page: target > 0 ? String(target) : undefined } as LocationQuery
  }

  function step(direction: StepDirection): void {
    const at = position.value
    const shown = options.shown()
    const open = options.openId()
    if (stepping.value !== null || !at || !shown || open === null) return
    if (direction === 'previous' ? !at.hasPrevious : !at.hasNext) return
    stepFailure.value = null
    const index = shown.items.findIndex((item) => options.idOf(item) === open)
    const neighbour = shown.items[direction === 'next' ? index + 1 : index - 1]
    if (neighbour) {
      void router.replace(options.itemRoute(options.idOf(neighbour), queryWithPage(shown.page)))
      return
    }
    const target = direction === 'next' ? shown.page + 1 : shown.page - 1
    crossing = { direction, id: open, page: target, list: options.list() }
    stepping.value = direction
    void router.replace(options.itemRoute(open, queryWithPage(target)))
  }

  function completeCrossing(): boolean {
    const step = crossing
    // The page only once a crossing waits for it: the view's page may be in no state to read otherwise.
    if (step === null || !crossingCurrent(step)) return false
    const shown = options.shown()
    if (shown?.page !== step.page) return false
    crossing = null
    const from = shown.items.findIndex((item) => options.idOf(item) === step.id)
    const target =
      from >= 0
        ? shown.items[step.direction === 'next' ? from + 1 : from - 1]
        : step.direction === 'next'
          ? shown.items[0]
          : shown.items.at(-1)
    if (!target) {
      stepping.value = null
      return true
    }
    void router.replace(options.itemRoute(options.idOf(target), route.query)).finally(() => {
      stepping.value = null
    })
    return true
  }

  async function failCrossing(): Promise<boolean> {
    const step = crossing
    if (step === null || !crossingCurrent(step)) return false
    const shown = options.shown()
    if (!shown) return false
    crossing = null
    options.dropLoad()
    const back = router.resolve(options.itemRoute(step.id, queryWithPage(shown.page)))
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

  // Another navigation during a crossing step (closing, "back", another item) drops it; a step's error goes with its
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

  return { position, stepping, stepError, step, completeCrossing, failCrossing, restoring: () => restoringStep }
}

export interface PanelStepsOptions {
  /** The panel's props from its list's view. */
  position: () => PanelPosition | null
  stepping: () => StepDirection | null
  stepError: () => StepDirection | null
  /** The bar's focus on a step's button; false when it is off. */
  focusStep: (direction: StepDirection) => boolean
  /** The focus on the panel's heading. */
  focusPanel: () => void
  /** What the status region says once a step has come to the item shown at `position`. */
  announce: (position: PanelPosition) => string
  /** The item shown still is the one in the address (a crossing step that found nothing to go to stayed on it). */
  stayed: () => boolean
  /** Asks the list's view for a step. */
  emitStep: (direction: StepDirection) => void
}

export interface PanelSteps {
  /** What the status region says: empty until a step, then the place and name of the item it came to. */
  announcement: Ref<string>
  /** The bar's step: the view changes the address, and the item it comes to opens as a step's. */
  step(direction: StepDirection): void
  /** Another item opens: the step it came from, if any, which `opened` takes once it is on screen. */
  opening(): StepDirection | null
  /**
   * The item `opening` returned for is on screen: an opening that is no step puts the focus on the panel's heading; a
   * step's item keeps it on the pressed button, or on the heading when that button is now off, and is announced —
   * after the step's end when it is still under way (a crossing).
   */
  opened(stepped: StepDirection | null): void
}

/**
 * The steps of a panel over a list, on the panel's side. The end of a step that crossed the page's edge (the view ends
 * it once the address has moved): the item it came to takes its focus now that the buttons are on again; a step that
 * found no item to go to stays on the item shown, and the pressed button gets its focus back, as after a failed step
 * (its error is already there). A step whose page failed: the panel stays, and the focus goes back to the pressed
 * button (it was busy, so off, and lost the focus) once the step has ended.
 */
export function usePanelSteps(options: PanelStepsOptions): PanelSteps {
  /** The step asked for by the bar whose item has not come yet: the next opening comes from it. */
  let pendingStep: StepDirection | null = null
  /** A step's item that opened while its step was still under way (its buttons off): the focus waits for its end. */
  let arrivedStep: StepDirection | null = null
  const announcement = ref('')

  function settle(direction: StepDirection): void {
    if (!options.focusStep(direction)) options.focusPanel()
    const position = options.position()
    if (position) announcement.value = options.announce(position)
  }

  watch(options.stepping, (now) => {
    if (now !== null) return
    const failed = options.stepError()
    if (failed !== null) {
      pendingStep = null
      void nextTick(() => options.focusStep(failed))
    } else if (arrivedStep !== null) {
      const direction = arrivedStep
      arrivedStep = null
      void nextTick(() => settle(direction))
    } else if (pendingStep !== null && options.stayed()) {
      const direction = pendingStep
      pendingStep = null
      void nextTick(() => settle(direction))
    }
  })

  watch(options.stepError, (direction) => {
    if (direction === null) return
    pendingStep = null
    if (options.stepping() === null) void nextTick(() => options.focusStep(direction))
  })

  return {
    announcement,
    step(direction) {
      pendingStep = direction
      options.emitStep(direction)
    },
    opening() {
      const stepped = pendingStep
      pendingStep = null
      arrivedStep = null
      announcement.value = ''
      return stepped
    },
    opened(stepped) {
      if (stepped === null) {
        options.focusPanel()
        return
      }
      if (options.stepping() !== null) arrivedStep = stepped
      else settle(stepped)
    },
  }
}

/**
 * Closing a panel over a list (its button, Escape, the scrim): back in history when the entry before is the same list,
 * so the list stays where it was, and otherwise the address replaced with the list's. A close under way makes another
 * request (a double click, Escape and the scrim) wait until its navigation has ended, or a second `back()` would leave
 * the list for the entry before it.
 */
export function usePanelClose(list: () => { name: RouteRecordNameGeneric; query: LocationQuery }): () => void {
  const router = useRouter()
  let closing = false
  const stopAfterEach = router.afterEach(() => {
    closing = false
  })
  onBeforeUnmount(stopAfterEach)

  return () => {
    if (closing) return
    closing = true
    const to = list()
    const target = router.resolve({ name: to.name, query: to.query })
    const back = router.options.history.state.back
    if (typeof back === 'string') {
      const previous = router.resolve(back)
      if (previous.name === to.name && previous.fullPath === target.fullPath) {
        router.back()
        return
      }
    }
    void router.replace(target)
  }
}
