<script setup lang="ts">
// What a target's card shows under its bar (ui-design.md, "Panel boczny"; prototype target.html, without the thesis
// and quote of a statement, S-58): the target's name, the share of the stances on it in the large bar with its numbers,
// the scope of its posts, then its newest statements — each post's source and channel, its day and hour, every
// different stance of its author on the target and its title leading to the post — and „Pokazano N z M” with the way to
// all its posts. Both links keep the target as the list's filter (`q`), the card's days (`from`, `to`) and its scope.
// A card of one day (over the day's overview, S-59: `period` `null`) says its empty state and „Pokazano N z M” in the
// words of the day („z tego dnia”).
// That filter matches targets that contain the key (as the catalogue's link did in S-57), not the key itself, so the
// list may show more posts than the card counted (`pkn orlen` under `orlen`).
// Its data come from props, so the catalogue (/kitchen-sink) draws it from a sample; TargetPanel fills it from the API.
// The name is the `headingId` heading, focusable by script: the panel's name and where its focus goes. It stands also
// while the card loads or failed (`card` null): the slot then holds that state, under the name, so the dialog is
// always named by its target.
import { computed, useId } from 'vue'
import type { PostScope } from '../api/posts'
import type { TargetCard, TargetStatement } from '../api/targets'
import { filterToQuery, scopeToQuery } from '../feedFilter'
import { PERIOD_SINCE, formatCount, formatDateTime, postOrigin, postTitle } from '../labels'
import EmptyState from './EmptyState.vue'
import ProportionBar from './ProportionBar.vue'
import ScopeSwitch from './ScopeSwitch.vue'
import StanceText from './StanceText.vue'

const props = withDefaults(
  defineProps<{
    /** The target's name: the card's, or until it is there the catalogue's row or the key. */
    name: string
    /** The id of the name's heading, the name of the panel's dialog. */
    headingId?: string
    /** The card; null while it loads or after its error (the slot). */
    card: TargetCard | null
    /** The scope the switch marks: the address's, which may be ahead of the card's while it loads. */
    scope?: PostScope
  }>(),
  { headingId: undefined, scope: undefined },
)
const emit = defineEmits<{ 'update:scope': [scope: PostScope] }>()
defineSlots<{ default?(): unknown }>()

const id = useId()
const titleId = computed(() => props.headingId ?? `${id}-title`)
const statementsId = `${id}-statements`

/** The days of the card in words: „ostatnich 7 dni” for a period, „tego dnia” for one day. */
const since = computed(() => (props.card?.period ? PERIOD_SINCE[props.card.period] : 'tego dnia'))

/** „Pokazano 3 z 61”, of one day „Pokazano 3 z 12 z tego dnia”. */
const shownCount = computed(() => {
  if (!props.card) return ''
  const { statements, posts, period } = props.card
  return `Pokazano ${formatCount(statements.length)} z ${formatCount(posts)}${period ? '' : ' z tego dnia'}`
})

/** The list of the target's posts: its key as the filter by target ("contains"), the card's days and its scope. */
const listQuery = computed(() => {
  if (!props.card) return {}
  const { key, from, to, scope } = props.card
  return { ...filterToQuery({ q: key, from, to }), ...scopeToQuery(scope) }
})

function postOf(statement: TargetStatement) {
  return { name: 'post', params: { id: statement.postId }, query: listQuery.value }
}
</script>

<template>
  <div class="target-card">
    <article class="reading">
      <h2 :id="titleId" class="reading-title" tabindex="-1">{{ name }}</h2>
      <div v-if="card" class="summary">
        <ProportionBar
          size="lg"
          :bullish="card.bullish"
          :bearish="card.bearish"
          :other="card.other"
          :target="card.name"
        />
        <ScopeSwitch
          class="scope"
          :model-value="scope ?? card.scope"
          :counts="card.scopeCounts"
          label="Zakres postów o celu"
          @update:model-value="emit('update:scope', $event)"
        />
      </div>
    </article>
    <div v-if="!card" class="state">
      <slot />
    </div>
    <section v-else class="statements" :aria-labelledby="statementsId">
      <div class="statements-head">
        <h3 :id="statementsId" class="statements-title">Wypowiedzi</h3>
        <span class="statements-meta">od najnowszych</span>
      </div>
      <EmptyState
        v-if="card.statements.length === 0"
        icon="i-inbox"
        :title="card.period ? 'Brak wypowiedzi o tym celu w tym okresie' : 'Brak wypowiedzi o tym celu z tego dnia'"
      >
        Żaden oceniony post z {{ since }} nie wskazuje tego celu.
      </EmptyState>
      <template v-else>
        <ul class="said">
          <li v-for="statement in card.statements" :key="statement.postId" class="statement">
            <div class="said-head">
              <p class="said-meta">
                <span class="origin">{{ postOrigin(statement.source, statement.channel) }}</span>
                <time :datetime="statement.publishedAt">{{ formatDateTime(statement.publishedAt) }}</time>
              </p>
              <span class="stances">
                <StanceText
                  v-for="stance in statement.stances"
                  :key="`${stance.direction}-${stance.hedged}`"
                  :stance="stance"
                />
              </span>
            </div>
            <RouterLink class="said-title" :to="postOf(statement)">{{ postTitle(statement) }}</RouterLink>
          </li>
        </ul>
        <div class="statements-foot">
          <span>{{ shownCount }}</span>
          <RouterLink :to="{ name: 'posts', query: listQuery }">Wszystkie posty o {{ card.name }}</RouterLink>
        </div>
      </template>
    </section>
  </div>
</template>

<style scoped>
p {
  margin: 0;
}

/* The target's name, set as the design's reading title. A long name wraps instead of widening the panel. */
.reading-title {
  margin: 0;
  color: var(--text-h);
  font-family: var(--font-display);
  font-size: var(--font-size-6xl);
  font-weight: var(--weight-medium);
  line-height: var(--leading-tight);
  letter-spacing: var(--tracking-tight);
  overflow-wrap: anywhere;
}

/* The name takes the focus by script only (it is not a control, Tab never reaches it): no ring, as the post's title. */
.reading-title:focus {
  outline: none;
}

/* The bar, its numbers and the scope under the name, as the design's „target-summary”. */
.summary {
  display: grid;
  gap: var(--space-2);
  margin-top: var(--space-5);
}

.scope {
  justify-self: start;
}

/* The loading or error state under the name. */
.state {
  margin-top: var(--space-6);
}

.statements {
  display: grid;
  gap: var(--space-3);
  margin-top: var(--space-7);
}

.statements-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-1) var(--space-4);
}

.statements-title {
  margin: 0;
  font-size: var(--font-size-4xl);
}

.statements-meta {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.said {
  display: grid;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.statement {
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-lg);
  background: var(--surface-2);
}

.said-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
}

.said-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0 var(--space-2);
  min-width: 0;
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.origin {
  color: var(--text-h);
  font-weight: var(--weight-semibold);
  overflow-wrap: anywhere;
}

.said-meta time {
  white-space: nowrap;
}

/* An author's different stances on the target, side by side; they wrap on a narrow screen. */
.stances {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-2);
}

/* The post's title as the design's title of what is read; a long word wraps instead of widening the panel. */
.said-title {
  display: block;
  margin-top: var(--space-1);
  color: var(--text-h);
  font-family: var(--font-display);
  font-size: var(--font-size-xl);
  font-weight: var(--weight-medium);
  line-height: var(--leading-snug);
  text-decoration-color: var(--border);
  text-underline-offset: 0.16em;
  overflow-wrap: anywhere;
}

.statements-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3) var(--space-5);
  margin-top: var(--space-2);
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

@media (max-width: 899px) {
  .reading-title {
    font-size: var(--font-size-5xl);
  }
}
</style>
