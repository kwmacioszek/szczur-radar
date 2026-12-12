<script setup lang="ts">
// The bar of a post's panel (SidePanel's `bar` slot; prototype post.html): where the post comes from, its type in its
// source's words and its full date, then the post's place in the list ("4 z 128") with the buttons to the previous and
// the next post of the list and the one that closes the panel. Without a post (while it loads, after an error, for an
// unknown id) the bar has no metadata; without a place in the list (a post off the page on screen) it has no count and
// both steps are off. While a step loads the neighbouring page of the list, both steps are off and the pressed one is
// busy; a step that failed says so under them. The steps are PanelSteps, as in a target's card's bar.
import { useTemplateRef } from 'vue'
import type { PostItem } from '../api/posts'
import { formatDateTime, postOrigin, postType } from '../labels'
import type { PanelPosition, StepDirection } from '../panelSteps'
import PanelSteps from './PanelSteps.vue'

withDefaults(
  defineProps<{
    post: PostItem | null
    /** Null when the post is not on the page of the list on screen. */
    position?: PanelPosition | null
    /** The step whose page of the list is loading. */
    stepping?: StepDirection | null
    /** The step whose page of the list failed to load. */
    stepError?: StepDirection | null
  }>(),
  { position: null, stepping: null, stepError: null },
)
const emit = defineEmits<{ close: []; previous: []; next: [] }>()

const steps = useTemplateRef<InstanceType<typeof PanelSteps>>('steps')

/** The focus on a step's button; false when it is off (the end of the list), so the caller puts it elsewhere. */
function focusStep(direction: StepDirection): boolean {
  return steps.value?.focusStep(direction) ?? false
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
  <PanelSteps
    ref="steps"
    subject="Post"
    previous-label="Poprzedni post"
    next-label="Następny post"
    close-label="Zamknij post"
    :errors="{
      previous: 'Nie udało się wczytać poprzedniej strony listy.',
      next: 'Nie udało się wczytać następnej strony listy.',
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
</style>
