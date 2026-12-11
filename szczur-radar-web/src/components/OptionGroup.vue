<script setup lang="ts" generic="T extends string">
// A group of toggle buttons choosing one of a few values (the catalogue's „Okres”, the scope switch's two scopes): the
// pill of ui-design.md „Przełącznik zakresu”, with its options from props. A group named by `label`, each option a
// button, the chosen one aria-pressed, an option with a `count` showing it after its label. Disabled, every option is.
// It knows no screen: the caller gives the value and the options, and changes the value on `update:modelValue`, sent
// only when another option is chosen.
export interface GroupOption<V extends string = string> {
  value: V
  label: string
  /** A number shown after the label; none when `undefined` or `null`. */
  count?: number | null
}

const props = defineProps<{
  modelValue: T
  /** The options in the order they stand. */
  options: readonly GroupOption<T>[]
  /** The group's name. */
  label: string
  disabled?: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [value: T] }>()

function choose(value: T) {
  if (value !== props.modelValue) emit('update:modelValue', value)
}
</script>

<template>
  <div class="option-group" role="group" :aria-label="label">
    <button
      v-for="option in options"
      :key="option.value"
      type="button"
      class="option"
      :aria-pressed="option.value === modelValue ? 'true' : 'false'"
      :disabled="disabled"
      @click="choose(option.value)"
    >
      {{ option.label }}
      <span v-if="option.count != null" class="option-count">{{ option.count }}</span>
    </button>
  </div>
</template>

<style scoped>
/* A pill holding the options; the chosen one is filled with --selected and ringed with the accent. */
.option-group {
  display: inline-flex;
  gap: var(--space-0);
  padding: var(--space-0);
  border: 1px solid var(--border);
  border-radius: var(--radius-full);
  background: var(--surface);
}

/* The global button with the pill's shape: lower, no edge of its own, and no fill under the pointer. */
.option {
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

.option:hover:not(:disabled) {
  color: var(--text-h);
}

.option[aria-pressed='true'] {
  background: var(--selected);
  box-shadow: inset 0 0 0 1.5px var(--accent);
  color: var(--text-h);
  font-weight: var(--weight-semibold);
}

/* The count after an option's label; the space between them is the global button's gap. */
.option-count {
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}

.option[aria-pressed='true'] .option-count {
  color: var(--accent);
}
</style>
