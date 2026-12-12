<script setup lang="ts">
// The steps of a panel's bar over a list (PostPanelBar for a post, TargetPanelBar for a target's card): the item's place
// in the list ("4 z 128") with the buttons to the previous and the next item and the one that closes the panel, and,
// under them across the whole bar, the error of a step whose neighbouring page failed. Without a place (an item off the
// page on screen) there is no count and both steps are off; while a step loads its page both steps are off and the
// pressed one is busy. The words are the bar's (`subject`, the buttons' names, the errors), so a post and a target say
// their own. A fragment, as the bar it stands in: its elements are the bar's own children.
import { useTemplateRef } from 'vue'
import type { PanelPosition, StepDirection } from '../panelSteps'
import AppButton from './AppButton.vue'
import StatusMessage from './StatusMessage.vue'

const props = withDefaults(
  defineProps<{
    /** The subject before the count for a screen reader walking the bar: the count alone would be numbers. */
    subject: string
    previousLabel: string
    nextLabel: string
    closeLabel: string
    /** The errors of a failed step, by its direction. */
    errors: Record<StepDirection, string>
    /** Null when the item is not on the page of the list on screen. */
    position?: PanelPosition | null
    /** The step whose page of the list is loading. */
    stepping?: StepDirection | null
    /** The step whose page of the list failed to load. */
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

/** The focus on a step's button; false when it is off (an end of the list), so the caller puts it elsewhere. */
function focusStep(direction: StepDirection): boolean {
  const element = buttons[direction].value?.$el as HTMLButtonElement | undefined
  if (!element || element.disabled) return false
  element.focus()
  return true
}

defineExpose({ focusStep })
</script>

<template>
  <!-- Alone in the bar (no metadata yet), the buttons still stand at its right end. -->
  <div class="steps">
    <span v-if="position" class="position"
      ><span class="visually-hidden">{{ `${subject} ` }}</span>{{ position.number }} z {{ position.total }}</span
    >
    <AppButton
      ref="previous"
      icon="i-chevron-left"
      icon-only
      :aria-label="previousLabel"
      :disabled="off('previous')"
      :busy="stepping === 'previous'"
      @click="emit('previous')"
    />
    <AppButton
      ref="next"
      icon="i-chevron-right"
      icon-only
      :aria-label="nextLabel"
      :disabled="off('next')"
      :busy="stepping === 'next'"
      @click="emit('next')"
    />
    <AppButton class="close" icon="i-x" icon-only :aria-label="closeLabel" @click="emit('close')" />
  </div>
  <StatusMessage v-if="stepError" class="step-error" tone="error">{{ errors[stepError] }}</StatusMessage>
</template>

<style scoped>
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
