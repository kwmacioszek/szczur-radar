<script setup lang="ts">
// The share of the stances on one target (ui-design.md, "Pasek proporcji"): bullish, bearish and the other ones (neutral,
// mixed, unclear and none), each a segment as wide as its count, in the colour of its stance. The bar is an image
// (`role="img"`) described by the numbers, in the same forms as the text beside it ("33 wzrostowe, 17 spadkowych,
// 11 pozostałych"); the caller shows the numbers as text too. A segment of 0 is not drawn. A target without stances has
// an empty bar and the words „Brak stanowisk”. Shared by the catalogue of targets, a target's card and the day's
// overview, which say under their table or heading what „pozostałe” are.
// `size="lg"` (a target's card, S-58; the prototype's `bar-lg`): a thicker bar with its numbers under it as text, the
// legend ("33 wzrostowe", "17 spadkowych", "11 pozostałych"), each in the colour of its stance, a count of 0 muted. The
// default is the thin bar of a table's row, whose numbers stand in its cells.
import { computed } from 'vue'
import { plural } from '../labels'

const props = withDefaults(
  defineProps<{
    bullish: number
    bearish: number
    other: number
    /** The target's name, for the description. */
    target: string
    /** `md` the thin bar of a row; `lg` the thick one with its legend. */
    size?: 'md' | 'lg'
  }>(),
  { size: 'md' },
)

/** The shares in the design's order: bullish, bearish, the other ones. */
const SHARES = ['bullish', 'bearish', 'other'] as const

/** Each share's Polish forms for 1, 2–4 and 5+ ("1 wzrostowe", "2 spadkowe", "5 pozostałych"). */
const FORMS: Record<(typeof SHARES)[number], readonly [string, string, string]> = {
  bullish: ['wzrostowe', 'wzrostowe', 'wzrostowych'],
  bearish: ['spadkowe', 'spadkowe', 'spadkowych'],
  other: ['pozostałe', 'pozostałe', 'pozostałych'],
}

const empty = computed(() => props.bullish + props.bearish + props.other === 0)

/** Each share with its count and its words; the description and the legend say the same. */
const counts = computed(() =>
  SHARES.map((share) => {
    const count = props[share]
    return { share, count, text: `${count} ${plural(count, ...FORMS[share])}` }
  }),
)

/** The drawn segments, without those of 0. */
const segments = computed(() => counts.value.filter((segment) => segment.count > 0))

/** The bar's description: each count with its Polish form. */
const description = computed(() => {
  if (empty.value) return `Brak stanowisk wobec ${props.target}`
  return `Stanowiska wobec ${props.target}: ${counts.value.map((count) => count.text).join(', ')}`
})
</script>

<template>
  <div class="proportion">
    <div class="bar" :class="{ empty, lg: size === 'lg' }" role="img" :aria-label="description">
      <span
        v-for="segment in segments"
        :key="segment.share"
        class="segment"
        :class="segment.share"
        :style="{ flexGrow: segment.count }"
      />
    </div>
    <p v-if="empty" class="empty-text">Brak stanowisk</p>
    <p v-else-if="size === 'lg'" class="legend">
      <span v-for="count in counts" :key="count.share" :class="count.count > 0 ? `share-${count.share}` : 'share-other'">{{
        count.text
      }}</span>
    </p>
  </div>
</template>

<style scoped>
/* A thin rounded bar; the gaps between the segments show the background under it. */
.bar {
  display: flex;
  gap: var(--space-0);
  height: var(--bar-height);
  min-width: 6rem;
  overflow: hidden;
  border-radius: var(--radius-full);
}

.bar.lg {
  height: var(--bar-height-lg);
}

/* A segment of 1 among hundreds stays visible. */
.segment {
  min-width: 3px;
}

.bullish {
  background: var(--success);
}

.bearish {
  background: var(--destructive);
}

.other {
  background: var(--border);
}

/* No stance: the whole bar in the decorative line's colour. */
.bar.empty {
  background: var(--line);
}

.empty-text {
  margin: var(--space-1) 0 0;
  color: var(--stance-neutral);
  font-size: var(--font-size-xs);
}

/* The numbers under the thick bar, in the colours of their segments; the stance's word says it without the colour. */
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-4);
  margin: var(--space-2) 0 0;
  font-size: var(--font-size-xs);
}

.share-bullish {
  color: var(--success);
  font-weight: var(--weight-semibold);
}

.share-bearish {
  color: var(--destructive);
  font-weight: var(--weight-semibold);
}

.share-other {
  color: var(--stance-neutral);
}
</style>
