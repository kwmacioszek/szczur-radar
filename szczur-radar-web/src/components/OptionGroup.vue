<script setup lang="ts" generic="T extends string">
// A group of toggle buttons choosing one of a few values (the catalogue's „Okres”): the look of the scope switch
// (ScopeSwitch, ui-design.md „Przełącznik zakresu”) with its options from props and no counts. A group named by
// `label`, each option a button, the chosen one aria-pressed. Disabled, every option is. It knows no screen: the caller
// gives the value and the options, and changes the value on `update:modelValue`, sent only when another option is
// chosen.
export interface GroupOption<V extends string = string> {
  value: V
  label: string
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
    </button>
  </div>
</template>

<style scoped>
/* The scope switch's pill (ScopeSwitch.vue), on the same tokens: the chosen option filled with --selected and ringed with
   the accent. */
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
</style>
