<script setup lang="ts">
// The bar of a post's panel (SidePanel's `bar` slot; prototype post.html): where the post comes from, its type in its
// source's words and its full date, then the post's place in the list ("4 z 128") with the buttons to the previous and
// the next post of the list and the one that closes the panel. Without a post (while it loads, after an error, for an
// unknown id) the bar has no metadata; without a place in the list (a post off the page on screen) it has no count and
// both steps are off. While a step loads the neighbouring page of the list, both steps are off and the pressed one is
// busy; a step that failed says so under them.
import { useTemplateRef } from 'vue'
import type { PostItem } from '../api/posts'
import { formatDateTime, postOrigin, postType } from '../labels'
import AppButton from './AppButton.vue'
import StatusMessage from './StatusMessage.vue'

/** A step through the list: to the newer post above (`previous`) or the older one below (`next`). */
export type StepDirection = 'previous' | 'next'

/** The post's place in the whole list with its filter, from 1, and whether a post stands before and after it. */
export interface PostPosition {
  number: number
  total: number
  hasPrevious: boolean
  hasNext: boolean
}

const props = withDefaults(
  defineProps<{
    post: PostItem | null
    /** Null when the post is not on the page of the list on screen. */
    position?: PostPosition | null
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

/** The focus on a step's button; false when it is off (the end of the list), so the caller puts it elsewhere. */
function focusStep(direction: StepDirection): boolean {
  const element = buttons[direction].value?.$el as HTMLButtonElement | undefined
  if (!element || element.disabled) return false
  element.focus()
  return true
}

defineExpose({ focusStep })
</script>

<template>
  <p v-if="post" class="meta">
    <!-- API and web deploy independently: an older API has no source or channel, so the origin is left out. -->
    <span v-if="post.source" class="origin">{{ postOrigin(post.source, post.channel) }}</span>
    <span class="type">{{ postType(post.source, post.itemType) }}</span>
    <time :datetime="post.publishedAt">{{ formatDateTime(post.publishedAt) }}</time>
  </p>
  <!-- Alone in the bar (no post yet), the buttons still stand at its right end. -->
  <div class="steps">
    <!-- "Post" for a screen reader walking the bar: the count alone would be numbers without a subject. -->
    <span v-if="position" class="position"
      ><span class="visually-hidden">Post </span>{{ position.number }} z {{ position.total }}</span
    >
    <AppButton
      ref="previous"
      icon="i-chevron-left"
      icon-only
      aria-label="Poprzedni post"
      :disabled="off('previous')"
      :busy="stepping === 'previous'"
      @click="emit('previous')"
    />
    <AppButton
      ref="next"
      icon="i-chevron-right"
      icon-only
      aria-label="Następny post"
      :disabled="off('next')"
      :busy="stepping === 'next'"
      @click="emit('next')"
    />
    <AppButton class="close" icon="i-x" icon-only aria-label="Zamknij post" @click="emit('close')" />
  </div>
  <StatusMessage v-if="stepError" class="step-error" tone="error">
    {{
      stepError === 'next'
        ? 'Nie udało się wczytać następnej strony listy.'
        : 'Nie udało się wczytać poprzedniej strony listy.'
    }}
  </StatusMessage>
</template>

<style scoped>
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

.origin {
  color: var(--text-h);
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.meta time {
  margin-left: var(--space-2);
  white-space: nowrap;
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
