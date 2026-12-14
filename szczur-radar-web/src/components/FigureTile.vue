<script setup lang="ts">
// One number of a day (ui-design.md, "Klocek liczby"; prototype components.html#c-klocek-liczby): its caption, the number
// set in the display face and a short explanation under it. One item of a description list: the caller gives the `dl`
// and lays the tiles out (the day's overview has five, side by side), so a screen reader reads the caption with its
// number. A share of the stances (`tone`) has the colour of its stance, bullish and bearish also their marks. Without a
// value (a day without stances) the number is an en dash with the caller's explanation („brak stanowisk”) and no tone;
// while its data load, the number is a skeleton and the tile is busy.
import { computed } from 'vue'
import { formatCount } from '../labels'
import AppIcon from './AppIcon.vue'
import type { IconName } from './iconNames'

/** The stance a share is of: its colour, and for bullish and bearish its mark. */
export type FigureTone = 'bullish' | 'bearish' | 'other'

const props = withDefaults(
  defineProps<{
    /** The caption: „Posty”, „Wzrostowe”. */
    label: string
    /** The number: a count (written as `formatCount` does) or a text the caller wrote („45%”); null is none. */
    value?: number | string | null
    /** The explanation under the number: „Wykop 96, Reddit 32”, „74 stanowiska”, „brak stanowisk”. */
    sub?: string
    /** A share of the stances: the colour (and mark) of its stance. */
    tone?: FigureTone
    /** The number is loading: a skeleton in its place. */
    loading?: boolean
  }>(),
  { value: null, sub: '', tone: undefined, loading: false },
)

/** The marks of the shares that have one (StanceText's): „Pozostałe” are many stances, so no one mark. */
const MARKS: Partial<Record<FigureTone, IconName>> = { bullish: 's-up', bearish: 's-down' }

const shown = computed(() => {
  if (props.value === null) return '–'
  return typeof props.value === 'number' ? formatCount(props.value) : props.value
})

/** The tone of a number on screen; none for the dash. */
const tone = computed(() => (props.loading || props.value === null ? undefined : props.tone))
const mark = computed(() => (tone.value ? MARKS[tone.value] : undefined))
</script>

<template>
  <div class="figure" :class="tone" :aria-busy="loading ? 'true' : undefined">
    <dt>{{ label }}</dt>
    <dd>
      <span v-if="loading" class="skeleton" />
      <template v-else>
        <span class="num"><AppIcon v-if="mark" class="num-mark" :name="mark" />{{ shown }}</span>
        <span v-if="sub" class="sub">{{ sub }}</span>
      </template>
    </dd>
  </div>
</template>

<style scoped>
/* A tile on the surface, as the design's „figure”: a line around it, the large radius. */
.figure {
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  background: var(--surface);
}

dt {
  color: var(--text-muted);
  font-size: var(--font-size-sm);
}

dd {
  display: grid;
  gap: var(--space-0);
  margin: 0;
}

/* The number in the display face, its mark before it. */
.num {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--text-h);
  font-family: var(--font-display);
  font-size: var(--font-size-display);
  font-weight: var(--weight-medium);
  font-variant-numeric: tabular-nums;
  line-height: var(--leading-tight);
  letter-spacing: var(--tracking-tight);
}

/* Larger than a stance's own mark (AppIcon's `.mark`), so the selector outweighs it. */
.num .num-mark {
  width: 1.125rem;
  height: 1.125rem;
}

.sub {
  color: var(--text-muted);
  font-size: var(--font-size-xs);
}

.bullish .num {
  color: var(--success);
}

.bearish .num {
  color: var(--destructive);
}

.other .num {
  color: var(--stance-neutral);
}

/* The skeleton of the number: as tall as one, as LoadingState draws its bars. */
.skeleton {
  display: block;
  width: 5rem;
  height: 2.75rem;
  margin-top: var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--line);
}

@media (max-width: 899px) {
  .num {
    font-size: var(--font-size-6xl);
  }
}

@media (prefers-reduced-motion: no-preference) {
  .skeleton {
    animation: figure-pulse 1.6s var(--ease-out) infinite alternate;
  }
}

/* Only the opacity moves, so the layout never does. */
@keyframes figure-pulse {
  from {
    opacity: 1;
  }

  to {
    opacity: 0.45;
  }
}
</style>
