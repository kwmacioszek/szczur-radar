<script setup lang="ts">
// The feed filter: the search in the title and body (FR-036) in the large field "Szukaj w postach" with its button
// "Szukaj", then text in a target's quote, the target's kind and the author's stance on that same target, the range
// of days of publication (FR-035, "Od" and "Do", each optional) and the order of the list (FR-008, "Kolejność": the
// newest or the oldest first, S-54), under the button "Filtry" (ui-design.md, "Filtry").
// `filter` is the applied one (from the address); the button says how many of its panel's keys are set ("Filtry: 2",
// the range counted once, the search never: it has its own field and its marker; the order never: it narrows nothing).
// The fields are a draft until applied; they follow `filter` whenever it changes (back/forward, clearing, a marker taken
// off), and the panel's fields are set to it again each time the panel opens (the search field is not: words typed in
// it stay).
// Applying is the form's submission: Enter in any field, "Szukaj" or "Filtruj". With the panel closed it applies the
// applied filter with the field's words, not the panel's draft (a draft left by Escape may be stale, and a bad day in a
// hidden field would block the search), and the focus stays where it is, on the field or on "Szukaj". With the panel
// open it applies the whole draft with the words (the default order as no key), closes the panel and gives the focus
// back to "Filtry"; a target's key from a card's link (`target`, no field of the panel) stays with the draft. More
// words than the API takes (MAX_SEARCH_WORDS) are an error under the field and apply nothing, with the focus on the
// field, until the field changes. A day it cannot use is never applied either: a year past 9999,
// which the browser's date field takes, and a date typed only in part are errors on their own field, a reversed range
// one on "Do"; "Filtruj" then leaves the panel open with the focus on the first field in error, until a day changes or
// the panel closes. The form is `novalidate`: the form says what is wrong, not the browser.
// A disclosure, not a dialog: the panel stands in the document right after its button, Tab goes on into it. "Filtruj"
// and "Wyczyść filtry" close it; Escape, "Zamknij filtry" and a click outside the form close it without applying the
// draft. The focus goes back to the button (after a click outside only when it would be left nowhere, as in
// NotificationMenu.vue).
import { computed, nextTick, onBeforeUnmount, ref, useId, useTemplateRef, watch } from 'vue'
import {
  DIRECTIONS,
  type Direction,
  POST_ORDERS,
  type PostFilter,
  type PostOrder,
  TARGET_KINDS,
  type TargetKind,
} from '../api/posts'
import {
  DAY_MAX_YEAR,
  MAX_QUERY_LENGTH,
  MAX_SEARCH_WORDS,
  dateRangeError,
  isDay,
  normalizeQuery,
  panelFilterKeys,
  sameFilter,
  searchWords,
  withoutFilterKey,
} from '../feedFilter'
import { label } from '../labels'
import AppButton from './AppButton.vue'
import FormField from './FormField.vue'
import SearchField from './SearchField.vue'

const props = defineProps<{ filter: PostFilter }>()

const emit = defineEmits<{
  /** The filter to apply: the text trimmed, without empty keys. */
  apply: [filter: PostFilter]
  clear: []
}>()

/** The panel is open. The view leaves it to the component; the catalogue opens it. */
const open = defineModel<boolean>('open', { default: false })

const root = useTemplateRef<HTMLFormElement>('root')
const searchField = useTemplateRef<InstanceType<typeof SearchField>>('search-field')
const toggle = useTemplateRef<InstanceType<typeof AppButton>>('toggle')
const fromField = useTemplateRef<HTMLInputElement>('from-field')
const toField = useTemplateRef<HTMLInputElement>('to-field')
const id = useId()
const panelId = `${id}-panel`
const titleId = `${id}-title`

/** "Filtry", or with the number of the applied filter's keys of the panel: "Filtry: 2". */
const toggleText = computed(() => {
  const count = panelFilterKeys(props.filter).length
  return count > 0 ? `Filtry: ${count}` : 'Filtry'
})

/** The words of the search, in the field over the panel. */
const search = ref('')
const text = ref('')
/** '' = any. */
const kind = ref<TargetKind | ''>('')
const direction = ref<Direction | ''>('')
/** Days `yyyy-MM-dd`; '' = no bound, or a day the browser's field holds only in part (its `validity.badInput`). */
const from = ref('')
const to = ref('')
/** The order of the list; no key in the filter is the default, the newest first. */
const order = ref<PostOrder>('newest')

/** The error of "Do" after "Filtruj" with a reversed range. */
const RANGE_ERROR = '„Do” nie może być wcześniej niż „Od”.'
/** The error of a field whose day the API refuses: the browser's field takes a year of five or more digits. */
const YEAR_ERROR = `Rok nie może być późniejszy niż ${DAY_MAX_YEAR}.`
/** The error of a field holding a date only in part (a day and month without the year): its value is ''. */
const PARTIAL_ERROR = 'Wpisz pełną datę.'
/** Each date field's error after "Filtruj"; null without one. */
const fromError = ref<string | null>(null)
const toError = ref<string | null>(null)
/** The error of the search field: more words than the API takes. */
const SEARCH_ERROR = `Wpisz najwyżej ${MAX_SEARCH_WORDS} słów.`
const searchError = ref<string | null>(null)

/** The error of a field's day: none when empty (no bound) or a day. */
function dayError(value: string, field: HTMLInputElement | null): string | null {
  if (field?.validity.badInput) return PARTIAL_ERROR
  return value === '' || isDay(value) ? null : YEAR_ERROR
}

/** The panel's fields show the applied filter. */
function resetDraft(filter: PostFilter): void {
  text.value = filter.q ?? ''
  kind.value = filter.kind ?? ''
  direction.value = filter.direction ?? ''
  from.value = filter.from ?? ''
  to.value = filter.to ?? ''
  order.value = filter.order ?? 'newest'
}

// An error belongs to the pair it was found in: another day of either field takes both off.
watch([from, to], () => {
  fromError.value = null
  toError.value = null
})

// The search's error is about the words it was found in: another text takes it off.
watch(search, () => {
  searchError.value = null
})

// Another applied filter: every field shows it, the search field too.
watch(
  () => props.filter,
  (next, previous) => {
    if (previous && sameFilter(next, previous)) return
    resetDraft(next)
    search.value = next.search ?? ''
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
  const words = normalizeQuery(search.value)
  searchError.value = searchWords(words ?? '').length > MAX_SEARCH_WORDS ? SEARCH_ERROR : null
  if (!open.value) {
    if (searchError.value) {
      await nextTick()
      searchField.value?.focus()
      return
    }
    // The applied filter with the field's words; the panel's draft stays out and the focus where it is.
    search.value = words ?? ''
    const filter = withoutFilterKey(props.filter, 'search')
    emit('apply', words ? { search: words, ...filter } : filter)
    return
  }
  // A day's own error first; only a pair of two days can be reversed.
  fromError.value = dayError(from.value, fromField.value)
  toError.value =
    dayError(to.value, toField.value) ??
    (dateRangeError(from.value || undefined, to.value || undefined) === 'reversed' ? RANGE_ERROR : null)
  if (searchError.value || fromError.value || toError.value) {
    // Once the field is described by its error and marked invalid, so the focus announces both; the first field in
    // error takes it.
    await nextTick()
    if (searchError.value) searchField.value?.focus()
    else (fromError.value ? fromField : toField).value?.focus()
    return
  }
  search.value = words ?? ''
  const q = normalizeQuery(text.value)
  text.value = q ?? ''
  const filter: PostFilter = {}
  if (words) filter.search = words
  // A target's key has no field: it comes from a card's link, and only its marker or "Wyczyść filtry" takes it off.
  if (props.filter.target) filter.target = props.filter.target
  if (q) filter.q = q
  if (kind.value) filter.kind = kind.value
  if (direction.value) filter.direction = direction.value
  if (isDay(from.value)) filter.from = from.value
  if (isDay(to.value)) filter.to = to.value
  if (order.value === 'oldest') filter.order = 'oldest'
  close()
  emit('apply', filter)
}

/** The whole filter goes, the words in the search field too, also those not applied yet. */
function clear(): void {
  search.value = ''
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
    <SearchField
      ref="search-field"
      v-model="search"
      class="search"
      label="Szukaj w postach"
      placeholder="Szukaj w tytule i treści"
      :maxlength="MAX_QUERY_LENGTH"
      :error="searchError"
    />
    <AppButton type="submit" size="lg">Szukaj</AppButton>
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
          <!-- The order of the list, the last field across the row, as in the prototype (ui-design.md, "Filtry"). -->
          <FormField v-slot="{ fieldProps }" class="wide" label="Kolejność">
            <select v-bind="fieldProps" v-model="order">
              <option v-for="value in POST_ORDERS" :key="value" :value="value">{{ label('postOrder', value) }}</option>
            </select>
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
/* The search field takes the row, "Szukaj" and "Filtry" stand after it; the panel opens below them, over the list,
   aligned to the form's right edge. */
.feed-filter {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
}

.search {
  flex: 1;
  min-width: 0;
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

/* Two columns: the text field takes the whole row, then kind and stance, then "Od" and "Do", then the order across the
   row. The fields keep the global look of style.css. */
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

/* Below 900 px the search field takes a whole row and the buttons stand under it, at its start; the panel below them
   takes the column's width, each field a row of its own. */
@media (max-width: 899px) {
  .feed-filter {
    flex-wrap: wrap;
  }

  .search {
    flex: 1 0 100%;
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
