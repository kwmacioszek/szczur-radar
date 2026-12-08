<script setup lang="ts">
// The feed filter (FR-011a): text in a target's quote, the target's kind and the author's stance on that same target,
// and the range of days of publication (FR-035, "Od" and "Do", each optional), under the button "Filtry" (ui-design.md,
// "Filtry"). `filter` is the applied one (from the address); the button says how many of its keys are set ("Filtry: 2",
// the range counted once). The fields are a draft until "Filtruj" or Enter; they follow `filter` whenever it changes
// (back/forward, clearing) and are set to it again each time the panel opens. A day it cannot use is
// never applied: a year past 9999, which the browser's date field takes, and a date typed only in part are errors on
// their own field, a reversed range one on "Do"; "Filtruj" then leaves the panel open with the focus on the first field
// in error, until a day changes or the panel closes. The form is `novalidate`: the panel says it, not the browser.
// A disclosure, not a dialog: the panel stands in the document right after its button, Tab goes on into it. "Filtruj"
// and "Wyczyść filtry" close it; Escape, "Zamknij filtry" and a click outside the form close it without applying the
// draft. The focus goes back to the button (after a click outside only when it would be left nowhere, as in
// NotificationMenu.vue).
import { computed, nextTick, onBeforeUnmount, ref, useId, useTemplateRef, watch } from 'vue'
import { DIRECTIONS, type Direction, type PostFilter, TARGET_KINDS, type TargetKind } from '../api/posts'
import {
  DAY_MAX_YEAR,
  MAX_QUERY_LENGTH,
  activeFilterKeys,
  dateRangeError,
  isDay,
  normalizeQuery,
  sameFilter,
} from '../feedFilter'
import { label } from '../labels'
import AppButton from './AppButton.vue'
import FormField from './FormField.vue'

const props = defineProps<{ filter: PostFilter }>()

const emit = defineEmits<{
  /** The filter to apply: the text trimmed, without empty keys. */
  apply: [filter: PostFilter]
  clear: []
}>()

/** The panel is open. The view leaves it to the component; the catalogue opens it. */
const open = defineModel<boolean>('open', { default: false })

const root = useTemplateRef<HTMLFormElement>('root')
const toggle = useTemplateRef<InstanceType<typeof AppButton>>('toggle')
const fromField = useTemplateRef<HTMLInputElement>('from-field')
const toField = useTemplateRef<HTMLInputElement>('to-field')
const id = useId()
const panelId = `${id}-panel`
const titleId = `${id}-title`

/** "Filtry", or with the number of the applied filter's keys: "Filtry: 2". */
const toggleText = computed(() => {
  const count = activeFilterKeys(props.filter).length
  return count > 0 ? `Filtry: ${count}` : 'Filtry'
})

const text = ref('')
/** '' = any. */
const kind = ref<TargetKind | ''>('')
const direction = ref<Direction | ''>('')
/** Days `yyyy-MM-dd`; '' = no bound, or a day the browser's field holds only in part (its `validity.badInput`). */
const from = ref('')
const to = ref('')

/** The error of "Do" after "Filtruj" with a reversed range. */
const RANGE_ERROR = '„Do” nie może być wcześniej niż „Od”.'
/** The error of a field whose day the API refuses: the browser's field takes a year of five or more digits. */
const YEAR_ERROR = `Rok nie może być późniejszy niż ${DAY_MAX_YEAR}.`
/** The error of a field holding a date only in part (a day and month without the year): its value is ''. */
const PARTIAL_ERROR = 'Wpisz pełną datę.'
/** Each date field's error after "Filtruj"; null without one. */
const fromError = ref<string | null>(null)
const toError = ref<string | null>(null)

/** The error of a field's day: none when empty (no bound) or a day. */
function dayError(value: string, field: HTMLInputElement | null): string | null {
  if (field?.validity.badInput) return PARTIAL_ERROR
  return value === '' || isDay(value) ? null : YEAR_ERROR
}

/** The fields show the applied filter. */
function resetDraft(filter: PostFilter): void {
  text.value = filter.q ?? ''
  kind.value = filter.kind ?? ''
  direction.value = filter.direction ?? ''
  from.value = filter.from ?? ''
  to.value = filter.to ?? ''
}

// An error belongs to the pair it was found in: another day of either field takes both off.
watch([from, to], () => {
  fromError.value = null
  toError.value = null
})

watch(
  () => props.filter,
  (next, previous) => {
    if (previous && sameFilter(next, previous)) return
    resetDraft(next)
  },
  { immediate: true },
)

function focusToggle(): void {
  ;(toggle.value?.$el as HTMLElement | undefined)?.focus()
}

/** Closes the panel and puts the focus back on its button. */
function close(): void {
  open.value = false
  focusToggle()
}

async function submit(): Promise<void> {
  // A day's own error first; only a pair of two days can be reversed.
  fromError.value = dayError(from.value, fromField.value)
  toError.value =
    dayError(to.value, toField.value) ??
    (dateRangeError(from.value || undefined, to.value || undefined) === 'reversed' ? RANGE_ERROR : null)
  if (fromError.value || toError.value) {
    // Once the field is described by its error and marked invalid, so the focus announces both.
    await nextTick()
    ;(fromError.value ? fromField : toField).value?.focus()
    return
  }
  const q = normalizeQuery(text.value)
  text.value = q ?? ''
  const filter: PostFilter = {}
  if (q) filter.q = q
  if (kind.value) filter.kind = kind.value
  if (direction.value) filter.direction = direction.value
  if (isDay(from.value)) filter.from = from.value
  if (isDay(to.value)) filter.to = to.value
  close()
  emit('apply', filter)
}

function clear(): void {
  close()
  emit('clear')
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key !== 'Escape') return
  close()
}

function onDocumentClick(event: MouseEvent): void {
  if (root.value?.contains(event.target as Node)) return
  open.value = false
  // A click on another control keeps the focus there; one on the page itself would leave it nowhere.
  const active = document.activeElement
  if (active === null || active === document.body || root.value?.contains(active)) focusToggle()
}

/** Escape and a click outside are heard only while the panel is open. */
function listen(on: boolean): void {
  if (on) {
    document.addEventListener('keydown', onKeydown)
    document.addEventListener('click', onDocumentClick)
  } else {
    document.removeEventListener('keydown', onKeydown)
    document.removeEventListener('click', onDocumentClick)
  }
}

watch(
  open,
  (now, before) => {
    // Opening shows the applied filter, not a draft left by an earlier close.
    if (now && before === false) resetDraft(props.filter)
    // Closing takes the errors off with the draft they were about.
    if (!now) {
      fromError.value = null
      toError.value = null
    }
    listen(now)
  },
  { immediate: true },
)
onBeforeUnmount(() => listen(false))

/** Closes the panel without moving the focus: something else takes it (a post opened over the list, its panel modal). */
function dismiss(): void {
  open.value = false
}

defineExpose({ focusToggle, dismiss })
</script>

<template>
  <form ref="root" class="feed-filter" role="search" aria-label="Filtr postów" novalidate @submit.prevent="submit">
    <AppButton
      ref="toggle"
      class="toggle"
      size="lg"
      icon="i-list-filter"
      :aria-expanded="open ? 'true' : 'false'"
      :aria-controls="panelId"
      @click="open = !open"
    >
      {{ toggleText }}
    </AppButton>
    <div v-show="open" :id="panelId" class="panel" role="group" :aria-labelledby="titleId">
      <div class="panel-head">
        <p :id="titleId" class="panel-title">Filtry</p>
        <AppButton icon="i-x" icon-only aria-label="Zamknij filtry" @click="close" />
      </div>
      <div class="panel-body">
        <div class="fields">
          <FormField v-slot="{ fieldProps }" class="wide" label="Spółka lub temat">
            <input v-bind="fieldProps" v-model="text" type="search" :maxlength="MAX_QUERY_LENGTH" />
          </FormField>
          <FormField v-slot="{ fieldProps }" label="Rodzaj celu">
            <select v-bind="fieldProps" v-model="kind">
              <option value="">dowolny</option>
              <option v-for="value in TARGET_KINDS" :key="value" :value="value">{{ label('targetKind', value) }}</option>
            </select>
          </FormField>
          <FormField v-slot="{ fieldProps }" label="Stanowisko">
            <select v-bind="fieldProps" v-model="direction">
              <option value="">dowolne</option>
              <option v-for="value in DIRECTIONS" :key="value" :value="value">{{ label('direction', value) }}</option>
            </select>
          </FormField>
          <!-- The range of days in one row, "Od" then "Do"; the browser's own date field (ui-design.md, "Pola"). -->
          <FormField v-slot="{ fieldProps }" label="Od" :error="fromError">
            <input ref="from-field" v-bind="fieldProps" v-model="from" type="date" />
          </FormField>
          <FormField v-slot="{ fieldProps }" label="Do" :error="toError">
            <input ref="to-field" v-bind="fieldProps" v-model="to" type="date" />
          </FormField>
        </div>
        <div class="actions">
          <AppButton @click="clear">Wyczyść filtry</AppButton>
          <AppButton type="submit" variant="primary">Filtruj</AppButton>
        </div>
      </div>
    </div>
  </form>
</template>

<style scoped>
/* The button at the end of its row; the panel opens below it, over the list, aligned to its right edge. */
.feed-filter {
  position: relative;
  display: flex;
  justify-content: flex-end;
}

.panel {
  position: absolute;
  top: calc(100% + var(--space-2));
  right: 0;
  z-index: var(--z-overlay);
  box-sizing: border-box;
  width: min(24rem, 100%);
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: var(--surface);
  box-shadow: var(--shadow-overlay);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--line);
}

.panel-title {
  margin: 0;
  color: var(--text-h);
  font-weight: var(--weight-semibold);
}

.panel-body {
  padding: var(--space-4);
}

/* Two columns: the text field takes the whole row, then kind and stance, then "Od" and "Do". The fields keep the global
   look of style.css. */
.fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-3);
}

.wide {
  grid-column: 1 / -1;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-4);
}

/* Below 900 px the button stands at the start of its own row and the panel below it takes the column's width, each
   field a row of its own. */
@media (max-width: 899px) {
  .feed-filter {
    justify-content: flex-start;
  }

  .panel {
    left: 0;
    width: auto;
  }

  .fields {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
