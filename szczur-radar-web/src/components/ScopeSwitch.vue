<script setup lang="ts">
// The scope of posts (ui-design.md, "Przełącznik zakresu"; FR-007): two options, „Inwestycyjne” and „Wszystkie”, each
// with its count of posts, switching the whole view. A group of toggle buttons named by `label`, the chosen one
// aria-pressed. Without counts (`null`, while the result loads) or when disabled, both options are disabled and show
// no number. It knows no screen: the caller gives the scope and the counts, and changes the scope on `update:modelValue`,
// sent only when the other option is chosen.
import type { PostScope, ScopeCounts } from '../api/posts'
import { label as labelOf } from '../labels'

const props = withDefaults(
  defineProps<{
    modelValue: PostScope
    /** How many posts each scope has; `null` while there are none to show. */
    counts: ScopeCounts | null
    /** The group's name. */
    label?: string
    disabled?: boolean
  }>(),
  { label: 'Zakres postów' },
)

const emit = defineEmits<{ 'update:modelValue': [scope: PostScope] }>()

/** The options in the order of the design: the default one first. */
const SCOPES: readonly PostScope[] = ['investment', 'all']

function choose(scope: PostScope) {
  if (scope !== props.modelValue) emit('update:modelValue', scope)
}
</script>

<template>
  <div class="scope-switch" role="group" :aria-label="label">
    <button
      v-for="scope in SCOPES"
      :key="scope"
      type="button"
      class="scope-option"
      :aria-pressed="scope === modelValue ? 'true' : 'false'"
      :disabled="disabled || counts === null"
      @click="choose(scope)"
    >
      {{ labelOf('postScope', scope) }}
      <span v-if="!disabled && counts !== null" class="scope-count">{{ counts[scope] }}</span>
    </button>
  </div>
</template>

<style scoped>
/* A pill holding both options; the chosen one is filled with --selected and ringed with the accent. */
.scope-switch {
  display: inline-flex;
  gap: var(--space-0);
  padding: var(--space-0);
  border: 1px solid var(--border);
  border-radius: var(--radius-full);
  background: var(--surface);
}

/* The global button with the pill's shape: lower, no edge of its own, and no fill under the pointer. */
.scope-option {
  gap: var(--space-2);
  min-height: var(--control-height-sm);
  height: var(--control-height-sm);
  padding: 0 var(--space-4);
  border: 0;
  border-radius: var(--radius-full);
  background: none;
  color: var(--text);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.scope-option:hover:not(:disabled) {
  color: var(--text-h);
}

.scope-option[aria-pressed='true'] {
  background: var(--selected);
  box-shadow: inset 0 0 0 1.5px var(--accent);
  color: var(--text-h);
  font-weight: var(--weight-semibold);
}

.scope-count {
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}

.scope-option[aria-pressed='true'] .scope-count {
  color: var(--accent);
}
</style>
