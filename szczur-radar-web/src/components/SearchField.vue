<script setup lang="ts">
// The large search field over a list (ui-design.md, "Pola" and "Filtry"): the search icon at its start, as tall as a
// large button (--control-height-lg), so the field and the buttons next to it line up. It has no visible label: its
// name is `label`, given as `aria-label` (the placeholder does not replace it). An error stands under the field with
// its icon, and the field is described by it and marked invalid, as in FormField.vue: the error lives in a polite live
// region that is always rendered, so it is announced also when the focus already stands on the field (Enter in it).
// The field keeps the global look of style.css; only its size and the room for the icon are its own.
import { computed, useId, useTemplateRef } from 'vue'
import AppIcon from './AppIcon.vue'

const props = defineProps<{
  /** The field's accessible name. */
  label: string
  placeholder?: string
  maxlength?: number
  error?: string | null
}>()

const model = defineModel<string>({ default: '' })

const input = useTemplateRef<HTMLInputElement>('input')
const errorId = `${useId()}-error`

const invalid = computed(() => Boolean(props.error))

/** Puts the focus on the field (a view after an error, or after its own action). */
function focus(): void {
  input.value?.focus()
}

defineExpose({ focus })
</script>

<template>
  <div class="search-field">
    <span class="input-wrap">
      <AppIcon name="i-search" />
      <input
        ref="input"
        v-model="model"
        type="search"
        :aria-label="label"
        :placeholder="placeholder"
        :maxlength="maxlength"
        :aria-describedby="invalid ? errorId : undefined"
        :aria-invalid="invalid ? 'true' : undefined"
      />
    </span>
    <div aria-live="polite">
      <p v-if="error" :id="errorId" class="error">
        <AppIcon name="i-circle-alert" />
        {{ error }}
      </p>
    </div>
  </div>
</template>

<style scoped>
.search-field {
  display: grid;
  min-width: 0;
  align-content: start;
}

/* The icon inside the field, at its start; the text begins after it. */
.input-wrap {
  position: relative;
  display: block;
}

.input-wrap .app-icon {
  --icon-size: 1.1875rem;

  position: absolute;
  top: 50%;
  left: var(--space-4);
  color: var(--text-muted);
  transform: translateY(-50%);
  pointer-events: none;
}

.input-wrap input {
  width: 100%;
  height: var(--control-height-lg);
  padding-left: var(--space-8);
  border-radius: var(--radius-lg);
  font-size: var(--font-size-lg);
}

.error {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin: var(--space-1) 0 0;
  color: var(--destructive);
  font-size: var(--font-size-xs);
  font-weight: var(--weight-medium);
}

.error .app-icon {
  --icon-size: 0.9375rem;
}
</style>
