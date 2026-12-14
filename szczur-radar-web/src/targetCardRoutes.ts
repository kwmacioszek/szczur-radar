// The routes a target's card opens on (views/TargetPanel.vue), a closed set: the list it stands over — the catalogue of
// targets or the day's overview — and its own route, that list's child. The props each card route gives it
// (router/index.ts) are checked against `TargetCardRouteProps` with `satisfies`, so a misspelt route name fails vue-tsc
// instead of a later `router.replace`.
import type { LocationQuery } from 'vue-router'
import type { TargetRange } from './api/targets'

/** The list a target's card stands over, where closing it goes. */
export type TargetListRoute = 'targets' | 'overview'

/** A target's card's own route, a child of its list's route with the key as its `name`. */
export type TargetCardRoute = 'target' | 'overview-target'

/** What a card's route gives the card: its list's route, its own and how the address says the list's days. */
export interface TargetCardRouteProps {
  listRoute: TargetListRoute
  cardRoute: TargetCardRoute
  rangeFromQuery: (query: LocationQuery) => TargetRange
}
