<script setup lang="ts">
// The share of the stances on one target (ui-design.md, "Pasek proporcji"): bullish, bearish and the other ones (neutral,
// mixed, unclear and none), each a segment as wide as its count, in the colour of its stance. The bar is an image
// (`role="img"`) described by the numbers, in the same forms as the text beside it ("33 wzrostowe, 17 spadkowych,
// 11 pozostałych"); the caller shows the numbers as text too. A segment of 0 is not drawn. A target without stances has
// an empty bar and the words „Brak stanowisk”. Shared by the catalogue of targets, a target's card and the day's
// overview, which say under their table or heading what „pozostałe” are.
import { computed } from 'vue'
import { plural } from '../labels'

const props = defineProps<{
  bullish: number
  bearish: number
  other: number
  /** The target's name, for the description. */
  target: string
}>()

/** The shares in the design's order: bullish, bearish, the other ones. */
const SHARES = ['bullish', 'bearish', 'other'] as const

const empty = computed(() => props.bullish + props.bearish + props.other === 0)

/** The drawn segments, without those of 0. */
const segments = computed(() =>
  SHARES.map((share) => ({ share, count: props[share] })).filter((segment) => segment.count > 0),
)

/** The bar's description: each count with its Polish form ("1 wzrostowe", "2 spadkowe", "5 pozostałych"). */
const description = computed(() => {
  if (empty.value) return `Brak stanowisk wobec ${props.target}`
  const counts = [
    `${props.bullish} ${plural(props.bullish, 'wzrostowe', 'wzrostowe', 'wzrostowych')}`,
    `${props.bearish} ${plural(props.bearish, 'spadkowe', 'spadkowe', 'spadkowych')}`,
    `${props.other} ${plural(props.other, 'pozostałe', 'pozostałe', 'pozostałych')}`,
  ]
  return `Stanowiska wobec ${props.target}: ${counts.join(', ')}`
})
</script>

<template>
  <div class="proportion">
    <div class="bar" :class="{ empty }" role="img" :aria-label="description">
      <span
        v-for="segment in segments"
        :key="segment.share"
        class="segment"
        :class="segment.share"
        :style="{ flexGrow: segment.count }"
      />
    </div>
    <p v-if="empty" class="empty-text">Brak stanowisk</p>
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
</style>
