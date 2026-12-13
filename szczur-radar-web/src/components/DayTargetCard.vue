<script setup lang="ts">
// One of the most discussed targets of a day (ui-design.md, "Karta celu dnia"; prototype components.html#c-karta-tematu):
// its name as a heading of the third level, a link to its card (`to`), its count of posts, the share of the stances on
// it in the large bar with its numbers, and its newest posts — each the post's hour, its title and every different
// stance of its author on the target, the whole entry one link to the post (`postTo`). Its data come from props, so the
// catalogue (/kitchen-sink) draws it from a sample; the day's overview fills it from /api/overview and lays three side
// by side. A click on the name says `open` (the overview remembers where a card was opened from), and `focus()` puts the
// focus on the name's link, where it goes back when the card it opened closes.
import { type ComponentPublicInstance, useTemplateRef } from 'vue'
import { type RouteLocationRaw, RouterLink } from 'vue-router'
import type { DayTarget } from '../api/overview'
import type { TargetStatement } from '../api/targets'
import { formatCount, formatTime, plural, postTitle } from '../labels'
import ProportionBar from './ProportionBar.vue'
import StanceText from './StanceText.vue'

defineProps<{
  /** The target with its newest posts, as /api/overview gives it in `top`. */
  target: DayTarget
  /** Where the name leads: the target's card. */
  to: RouteLocationRaw
  /** Where a post's entry leads. */
  postTo: (statement: TargetStatement) => RouteLocationRaw
}>()
const emit = defineEmits<{
  /** The name's link was clicked: it opens the target's card. */
  open: []
}>()

const nameLink = useTemplateRef<ComponentPublicInstance>('name-link')

/** The focus on the name's link. */
function focus(): void {
  const link = nameLink.value?.$el as HTMLElement | undefined
  link?.focus()
}

defineExpose({ focus })
</script>

<template>
  <article class="day-target">
    <div class="head">
      <h3 class="name">
        <RouterLink ref="name-link" :to="to" @click="emit('open')">{{ target.name }}</RouterLink>
      </h3>
      <span class="count">{{ formatCount(target.posts) }} {{ plural(target.posts, 'post', 'posty', 'postów') }}</span>
    </div>
    <ProportionBar
      class="shares"
      size="lg"
      :bullish="target.bullish"
      :bearish="target.bearish"
      :other="target.other"
      :target="target.name"
    />
    <ul v-if="target.statements.length > 0" class="posts">
      <li v-for="statement in target.statements" :key="statement.postId">
        <RouterLink class="post" :to="postTo(statement)">
          <time :datetime="statement.publishedAt">{{ formatTime(statement.publishedAt) }}</time>
          <span class="title">{{ postTitle(statement) }}</span>
          <span class="stances">
            <StanceText
              v-for="stance in statement.stances"
              :key="`${stance.direction}-${stance.hedged}`"
              :stance="stance"
            />
          </span>
        </RouterLink>
      </li>
    </ul>
  </article>
</template>

<style scoped>
/* A card on the surface, as the design's „topic”: a line around it, the large radius. */
.day-target {
  min-width: 0;
  padding: var(--space-5) var(--space-5) var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  background: var(--surface);
}

/* The name and the count of posts on one baseline; the count wraps under a long name. */
.head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
}

.name {
  min-width: 0;
  margin: 0;
  font-family: var(--font-display);
  font-size: var(--font-size-5xl);
  font-weight: var(--weight-medium);
  line-height: var(--leading-tight);
  letter-spacing: var(--tracking-tight);
  overflow-wrap: anywhere;
}

/* The name reads as a heading, its underline in the colour of a control's edge, as a table's row name. */
.name a {
  color: var(--text-h);
  text-decoration-color: var(--border);
  text-underline-offset: 0.16em;
}

.count {
  color: var(--text-muted);
  font-size: var(--font-size-sm);
  white-space: nowrap;
}

/* The bar and its numbers, set off from the posts by a line. */
.shares {
  margin: var(--space-4) 0 var(--space-3);
  padding-bottom: var(--space-4);
  border-bottom: 1px solid var(--line);
}

.posts {
  margin: 0;
  padding: 0;
  list-style: none;
}

/* One post: the hour in its own column, the title and the stances under each other beside it. */
.post {
  display: grid;
  grid-template-columns: 2.75rem minmax(0, 1fr);
  align-items: baseline;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-2) 0;
  text-decoration: none;
}

.post time {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.title {
  color: var(--text-h);
  font-family: var(--font-display);
  font-size: var(--font-size-xl);
  line-height: var(--leading-snug);
  overflow-wrap: anywhere;
}

.post:hover .title {
  text-decoration: underline;
}

.stances {
  display: flex;
  flex-wrap: wrap;
  grid-column: 2;
  gap: var(--space-1) var(--space-2);
}
</style>
