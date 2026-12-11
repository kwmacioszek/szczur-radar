<script setup lang="ts">
// The bar of a target's card (SidePanel's `bar` slot; prototype target.html): „Cel”, the target's kind and the
// catalogue's period, then the target's place in the catalogue ("7 z 11") with the buttons to the previous and the
// next target of the catalogue and the one that closes the panel. Without a kind (a card no post of the period names,
// or a target off the catalogue's page still loading) the kind is left out; without a place in the catalogue (a target
// off the page on screen) it has no count and both steps are off. While a step loads the neighbouring page of the
// catalogue, both steps are off and the pressed one is busy; a step that failed says so under them. The steps' types
// and their focus are PostPanelBar's, the same panel's bar for a post.
import { useTemplateRef } from 'vue'
import type { TargetKind } from '../api/posts'
import type { TargetPeriod } from '../api/targets'
import { PERIOD_NAME, label } from '../labels'
import AppButton from './AppButton.vue'
import type { PostPosition, StepDirection } from './PostPanelBar.vue'
import StatusMessage from './StatusMessage.vue'

const props = withDefaults(
  defineProps<{
    /** The target's kind; null when none is known. */
    kind: TargetKind | null
    /** The catalogue's period, which the card counts. */
    period: TargetPeriod
    /** Null when the target is not on the page of the catalogue on screen. */
    position?: PostPosition | null
    /** The step whose page of the catalogue is loading. */
    stepping?: StepDirection | null
    /** The step whose page of the catalogue failed to load. */
    stepError?: StepDirection | null
  }>(),
  { position: null, stepping: null, stepError: null },
)
const emit = defineEmits<{ close: []; previous: []; next: [] }>()

const buttons = {
  previous: useTemplateRef<InstanceType<typeof AppButton>>('previous'),
  next: useTemplateRef<InstanceType<typeof AppButton>>('next'),
}

function off(direction: StepDirection): boolean {
  if (props.position === null || props.stepping !== null) return true
  return direction === 'previous' ? !props.position.hasPrevious : !props.position.hasNext
}

/** The focus on a step's button; false when it is off (the end of the catalogue), so the caller puts it elsewhere. */
function focusStep(direction: StepDirection): boolean {
  const element = buttons[direction].value?.$el as HTMLButtonElement | undefined
  if (!element || element.disabled) return false
  element.focus()
  return true
}

defineExpose({ focusStep })
</script>

<template>
  <p class="meta">
    <span class="what">Cel</span>
    <span v-if="kind">{{ label('targetKind', kind) }}</span>
    <span>{{ PERIOD_NAME[period] }}</span>
  </p>
  <div class="steps">
    <!-- "Cel" for a screen reader walking the bar: the count alone would be numbers without a subject. -->
    <span v-if="position" class="position"
      ><span class="visually-hidden">Cel </span>{{ position.number }} z {{ position.total }}</span
    >
    <AppButton
      ref="previous"
      icon="i-chevron-left"
      icon-only
      aria-label="Poprzedni cel"
      :disabled="off('previous')"
      :busy="stepping === 'previous'"
      @click="emit('previous')"
    />
    <AppButton
      ref="next"
      icon="i-chevron-right"
      icon-only
      aria-label="Następny cel"
      :disabled="off('next')"
      :busy="stepping === 'next'"
      @click="emit('next')"
    />
    <AppButton class="close" icon="i-x" icon-only aria-label="Zamknij cel" @click="emit('close')" />
  </div>
  <StatusMessage v-if="stepError" class="step-error" tone="error">
    {{
      stepError === 'next'
        ? 'Nie udało się wczytać następnej strony katalogu.'
        : 'Nie udało się wczytać poprzedniej strony katalogu.'
    }}
  </StatusMessage>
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

.steps {
  display: flex;
  align-items: center;
  gap: var(--space-0);
  margin-left: auto;
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.position {
  margin-right: var(--space-1);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.close {
  margin-left: var(--space-2);
}

/* Under the metadata and the buttons, across the whole bar. */
.step-error {
  flex-basis: 100%;
}
</style>
