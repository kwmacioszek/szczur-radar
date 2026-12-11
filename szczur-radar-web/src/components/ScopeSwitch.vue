<script setup lang="ts">
// The scope of posts (ui-design.md, "Przełącznik zakresu"; FR-007): two options, „Inwestycyjne” and „Wszystkie”, each
// with its count of posts, switching the whole view. The pill itself is OptionGroup's: this only gives it the two
// scopes with their counts. Without counts (`null`, while the result loads) or when disabled, both options are disabled
// and show no number. It knows no screen: the caller gives the scope and the counts, and changes the scope on
// `update:modelValue`, sent only when the other option is chosen.
import { computed } from 'vue'
import type { PostScope, ScopeCounts } from '../api/posts'
import { label as labelOf } from '../labels'
import OptionGroup, { type GroupOption } from './OptionGroup.vue'

const props = withDefaults(
  defineProps<{
    modelValue: PostScope
    /** How many posts each scope has; `null` while there are none to show. */
    counts: ScopeCounts | null
    /** The group's name. */
    label?: string
    disabled?: boolean
  }>(),
  { label: 'Zakres postów' },
)

const emit = defineEmits<{ 'update:modelValue': [scope: PostScope] }>()

/** The options in the order of the design: the default one first. */
const SCOPES: readonly PostScope[] = ['investment', 'all']

const options = computed<GroupOption<PostScope>[]>(() =>
  SCOPES.map((scope) => ({
    value: scope,
    label: labelOf('postScope', scope),
    count: !props.disabled && props.counts !== null ? props.counts[scope] : null,
  })),
)
</script>

<template>
  <OptionGroup
    :model-value="modelValue"
    :options="options"
    :label="label"
    :disabled="disabled || counts === null"
    @update:model-value="emit('update:modelValue', $event)"
  />
</template>
