<script setup lang="ts">
// The bell and its list of notifications, in every state, from props: NotificationBell feeds it from the API, the
// kitchen sink from fixed data. A disclosure (a button that shows a panel after it), not an ARIA menu: Tab goes from
// the button through the panel's links and buttons. Escape and a click outside close it; Escape, and a click that
// would leave the focus nowhere, put the focus back on the button.
// The panel is placed below the nearest positioned ancestor and aligned to its right edge (AppBar's header), so it
// fits at 375 px wherever the bell lands in the wrapped header.
import { onBeforeUnmount, useId, useTemplateRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import type { AdminNotification } from '../api/notifications'
import { formatDateTime, formatRelative, label, plural } from '../labels'
import { runStatusLabel, runTone } from '../runs'
import AppButton from './AppButton.vue'
import AppIcon from './AppIcon.vue'
import StatusBadge from './StatusBadge.vue'
import StatusMessage from './StatusMessage.vue'

const props = withDefaults(
  defineProps<{
    /** `loading` until the first list (and on a retry after an error). */
    state: 'loading' | 'error' | 'loaded'
    /** Unread notifications of the admin, also beyond `items`; null until known. */
    unread: number | null
    /** The newest notifications, newest first. */
    items: AdminNotification[]
    /** The time the relative times count from (ms since the epoch). */
    now?: number
    /** "Oznacz wszystkie jako przeczytane" is under way. */
    markingAll?: boolean
    /** The last "Oznacz wszystkie jako przeczytane" failed. */
    markAllFailed?: boolean
    /** The id of the notification being dismissed; its "Usuń" is busy. */
    dismissing?: string | null
    /** The last "Usuń" failed. */
    dismissFailed?: boolean
  }>(),
  { now: () => Date.now(), markingAll: false, markAllFailed: false, dismissing: null, dismissFailed: false },
)

const emit = defineEmits<{
  /** A notification was chosen (plain click or Enter on its link); the caller opens its run. */
  select: [notification: AdminNotification]
  retry: []
  markAll: []
  /** "Usuń" of a read notification. */
  dismiss: [notification: AdminNotification]
}>()

const open = defineModel<boolean>('open', { default: false })

const router = useRouter()
const root = useTemplateRef<HTMLElement>('root')
const toggle = useTemplateRef<InstanceType<typeof AppButton>>('toggle')
const panel = useTemplateRef<HTMLElement>('panel')
const list = useTemplateRef<HTMLUListElement>('list')
const id = useId()
const panelId = `${id}-panel`
const titleId = `${id}-title`

function unreadText(count: number): string {
  return `${count} ${plural(count, 'nieprzeczytane', 'nieprzeczytane', 'nieprzeczytanych')}`
}

function focusToggle(): void {
  ;(toggle.value?.$el as HTMLElement | undefined)?.focus()
}

/** The panel is open and the focus is in it, or nowhere: a button that was disabled or taken away has lost it. */
function holdsFocus(): boolean {
  const active = document.activeElement
  return open.value && (active === null || active === document.body || !!panel.value?.contains(active))
}

/** Focuses the first control matching `selector` in the notification's row; the bell without such a row or control. */
function focusInRow(notificationId: string | undefined, selector: string): void {
  const index = props.items.findIndex((item) => item.id === notificationId)
  const control = list.value?.children[index]?.querySelector<HTMLElement>(selector)
  if (control) control.focus()
  else focusToggle()
}

/** Focuses the notification's link, else its "Usuń"; the bell when it has neither or is not on the list. */
function focusItem(notificationId: string | undefined): void {
  focusInRow(notificationId, 'a, button')
}

/**
 * Focuses "Usuń" of the notification; the bell when it is no longer on the list. The focus alone does not scroll to a
 * button that the message of the failure covers.
 */
function focusDismiss(notificationId: string): void {
  focusInRow(notificationId, 'button')
  document.activeElement?.scrollIntoView({ block: 'nearest' })
}

/** The run's kind and the exact time: two notifications of one hour still have different names. */
function dismissName(item: AdminNotification): string {
  const when = formatDateTime(item.createdAt)
  return `Usuń powiadomienie: ${item.run ? `${label('runKind', item.run.kind)}, ${when}` : when}`
}

function runHref(runId: string): string {
  return router.resolve({ name: 'admin-run', params: { id: runId } }).href
}

/** A new tab or window (modifier keys, middle button) follows the link without marking the notification. */
function choose(event: MouseEvent, notification: AdminNotification): void {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) return
  event.preventDefault()
  emit('select', notification)
}

/** The retry button disappears while loading, so the focus goes to the bell first. */
function retry(): void {
  focusToggle()
  emit('retry')
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key !== 'Escape') return
  open.value = false
  focusToggle()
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

watch(open, listen, { immediate: true })
onBeforeUnmount(() => listen(false))

defineExpose({ focusToggle, holdsFocus, focusItem, focusDismiss })
</script>

<template>
  <div ref="root" class="notification-menu">
    <AppButton
      ref="toggle"
      class="toggle"
      :aria-label="props.unread === null ? 'Powiadomienia' : `Powiadomienia, ${unreadText(props.unread)}`"
      :aria-expanded="open ? 'true' : 'false'"
      :aria-controls="panelId"
      @click="open = !open"
    >
      <AppIcon name="i-bell" />
      <span v-if="props.unread" class="count" aria-hidden="true">{{ props.unread }}</span>
    </AppButton>
    <div
      v-show="open"
      :id="panelId"
      ref="panel"
      class="panel"
      role="region"
      :aria-labelledby="titleId"
      :aria-busy="props.state === 'loading' ? 'true' : undefined"
    >
      <div class="panel-head">
        <p :id="titleId" class="panel-title">Powiadomienia</p>
        <AppButton
          v-if="props.state === 'loaded' && (props.unread ?? 0) > 0"
          class="mark-all"
          :busy="props.markingAll"
          busy-label="Oznaczanie…"
          @click="emit('markAll')"
        >
          Oznacz wszystkie jako przeczytane
        </AppButton>
      </div>
      <StatusMessage v-if="props.markAllFailed" tone="error" class="message">
        Nie udało się oznaczyć powiadomień jako przeczytanych.
      </StatusMessage>
      <StatusMessage v-if="props.dismissFailed" tone="error" class="message dismiss-error">
        Nie udało się usunąć powiadomienia.
      </StatusMessage>
      <p v-if="props.state === 'loading'" class="loading">Wczytywanie…</p>
      <template v-else-if="props.state === 'error'">
        <StatusMessage tone="error" class="message">Nie udało się wczytać powiadomień.</StatusMessage>
        <AppButton @click="retry">Spróbuj ponownie</AppButton>
      </template>
      <p v-else-if="props.items.length === 0" class="empty">Brak powiadomień.</p>
      <ul v-else ref="list" class="items">
        <li v-for="item in props.items" :key="item.id" :class="{ unread: !item.readAt }">
          <a v-if="item.run" class="item" :href="runHref(item.run.id)" @click="choose($event, item)">
            <span class="item-head">
              <strong v-if="!item.readAt" class="new">nowe</strong>
              <StatusBadge :tone="runTone(item.run)">{{ runStatusLabel(item.run) }}</StatusBadge>
            </span>
            <span class="item-meta">
              {{ label('runKind', item.run.kind) }} ·
              <time :datetime="item.createdAt">{{ formatRelative(item.createdAt, props.now) }}</time>
            </span>
          </a>
          <span v-else class="item">
            <span class="item-head">Przebieg niedostępny</span>
            <span class="item-meta">
              <time :datetime="item.createdAt">{{ formatRelative(item.createdAt, props.now) }}</time>
            </span>
          </span>
          <!-- Beside the link, never in it. While busy the work mark takes the place of the text: the row keeps its widths. -->
          <AppButton
            v-if="item.readAt"
            class="dismiss"
            :aria-label="dismissName(item)"
            :busy="props.dismissing === item.id"
            @click="emit('dismiss', item)"
          >
            <template v-if="props.dismissing !== item.id">Usuń</template>
          </AppButton>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}

/* Text on --accent is always --on-accent. */
.count {
  min-width: 1.25em;
  padding: 0 var(--space-1);
  border-radius: var(--radius-sm);
  background: var(--accent);
  color: var(--on-accent);
  font-size: var(--font-size-sm);
  font-weight: var(--weight-semibold);
  line-height: var(--leading-normal);
  text-align: center;
}

.panel {
  position: absolute;
  top: 100%;
  right: var(--space-4);
  z-index: var(--z-overlay);
  box-sizing: border-box;
  width: min(24rem, calc(100% - 2 * var(--space-4)));
  max-height: 70vh;
  overflow-y: auto;
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  box-shadow: var(--shadow-overlay);
}

/* The root font size is 16px at every width; above 1024px the limit is what 18px gave (design-tokens-and-components). */
@media (min-width: 1025px) {
  .panel {
    width: min(27rem, calc(100% - 2 * var(--space-4)));
  }
}

.panel-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.panel-title {
  margin: 0;
  color: var(--text-h);
  font-weight: var(--weight-semibold);
}

.loading,
.empty {
  margin: var(--space-2) 0;
}

/* Apart from the list's head and the retry button; the panel's selector outranks the message's own zero margin. */
.panel .message {
  margin-block: var(--space-3);
}

/* "Usuń" may stand far down a scrolled list: its message stays at the top of the panel, over the list. The margin the
   button is scrolled into view with (.dismiss) keeps it out from under the message. Over the panel's padding, so no
   strip of the list shows above it. */
.panel .dismiss-error {
  position: sticky;
  top: calc(-1 * var(--space-3));
  z-index: 1;
}

.items {
  margin: 0;
  padding: 0;
  list-style: none;
}

.items li {
  display: flex;
  align-items: center;
}

.items li + li {
  border-top: 1px solid var(--line);
}

.item {
  display: flex;
  flex: 1;
  min-width: 0;
  flex-direction: column;
  gap: var(--space-0);
  padding: var(--space-2) var(--space-1);
  border-radius: var(--radius-sm);
  color: var(--text-h);
  text-decoration: none;
  overflow-wrap: anywhere;
}

a.item:hover {
  background: var(--surface-2);
}

.item-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-2);
}

.new {
  color: var(--accent);
  font-size: var(--font-size-sm);
}

.item-meta {
  color: var(--text);
  font-size: var(--font-size-sm);
}

/* Quiet: up to ten of them stand under each other, so the edge shows only when pointed at. As tall as any button. */
.dismiss {
  flex: none;
  min-width: calc(var(--control-height) + var(--space-4));
  padding-inline: var(--space-2);
  border-color: transparent;
  color: var(--text);
  font-size: var(--font-size-sm);
  /* Two lines of the message of a failure at 320 px, with its margins. */
  scroll-margin-top: 6rem;
}

.dismiss:hover:not(:disabled) {
  border-color: var(--border);
  color: var(--text-h);
}
</style>
