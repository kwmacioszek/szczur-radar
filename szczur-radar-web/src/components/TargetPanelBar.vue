<script setup lang="ts">
// The bar of a target's card (SidePanel's `bar` slot; prototype target.html): „Cel”, the target's kind and the days the
// card counts — the catalogue's period („ostatnie 7 dni”), or over the day's overview its day („12.10.2026”, S-59) —,
// then the target's place in the list ("7 z 11") with the buttons to the previous and the next target of the list and
// the one that closes the panel. Without a kind (a card no post of the period names,
// or a target off the catalogue's page still loading) the kind is left out; without a place in the catalogue (a target
// off the page on screen) it has no count and both steps are off. While a step loads the neighbouring page of the
// catalogue, both steps are off and the pressed one is busy; a step that failed says so under them. The steps are
// PanelSteps, as in a post's panel's bar (PostPanelBar).
import { useTemplateRef } from 'vue'
import type { TargetKind } from '../api/posts'
import type { TargetRange } from '../api/targets'
import { PERIOD_NAME, formatDay, label } from '../labels'
import type { PanelPosition, StepDirection } from '../panelSteps'
import PanelSteps from './PanelSteps.vue'

withDefaults(
  defineProps<{
    /** The target's kind; null when none is known. */
    kind: TargetKind | null
    /** The days the card counts: the catalogue's period, or the overview's day. */
    range: TargetRange
    /** Null when the target is not on the page of the catalogue on screen. */
    position?: PanelPosition | null
    /** The step whose page of the catalogue is loading. */
    stepping?: StepDirection | null
    /** The step whose page of the catalogue failed to load. */
    stepError?: StepDirection | null
  }>(),
  { position: null, stepping: null, stepError: null },
)
const emit = defineEmits<{ close: []; previous: []; next: [] }>()

const steps = useTemplateRef<InstanceType<typeof PanelSteps>>('steps')

/** The focus on a step's button; false when it is off (the end of the catalogue), so the caller puts it elsewhere. */
function focusStep(direction: StepDirection): boolean {
  return steps.value?.focusStep(direction) ?? false
}

defineExpose({ focusStep })
</script>

<template>
  <p class="meta">
    <span class="what">Cel</span>
    <span v-if="kind">{{ label('targetKind', kind) }}</span>
    <span>{{ 'period' in range ? PERIOD_NAME[range.period] : formatDay(range.day) }}</span>
  </p>
  <PanelSteps
    ref="steps"
    subject="Cel"
    previous-label="Poprzedni cel"
    next-label="Następny cel"
    close-label="Zamknij cel"
    :errors="{
      previous: 'Nie udało się wczytać poprzedniej strony katalogu.',
      next: 'Nie udało się wczytać następnej strony katalogu.',
    }"
    :position="position"
    :stepping="stepping"
    :step-error="stepError"
    @close="emit('close')"
    @previous="emit('previous')"
    @next="emit('next')"
  />
</template>

<style scoped>
/* As the bar of a post (PostPanelBar): the subject first in the heading's colour, then the muted details. */
.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0 var(--space-2);
  min-width: 0;
  margin: 0;
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.what {
  color: var(--text-h);
  font-weight: var(--weight-semibold);
}
</style>
